package com.example.examplemod.city;

import com.example.examplemod.sound.ModSounds;
import com.example.examplemod.sound.WorldSoundHelper;

import com.example.examplemod.block.CityPylonBlock;
import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.mine.MineControllerBlockEntity;
import com.example.examplemod.network.CityDevelopmentPayload;
import com.example.examplemod.network.CityPylonStatePayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class CityProjectNetworkHandlers {

    private static final double MAX_INTERACTION_DISTANCE_SQUARED = 64.0;

    private CityProjectNetworkHandlers() {
    }

    public static void decommission(ServerPlayer player, BlockPos pylonPos, UUID projectId) {
        CityContext context = findCity(player, pylonPos);
        if (context == null || !context.city().isAdmin(player.getUUID())) {
            return;
        }
        CityProject project = context.manager().removeProject(context.city(), projectId);
        if (project == null) {
            return;
        }

        ServerLevel projectLevel = player.getServer().getLevel(
                ResourceKey.create(Registries.DIMENSION, project.dimensionId())
        );
        if (projectLevel != null && projectLevel.hasChunkAt(project.controllerPos())
                && projectLevel.getBlockEntity(project.controllerPos())
                instanceof MineControllerBlockEntity controller) {
            controller.decommission(project.projectId());
        }
        player.sendSystemMessage(Component.translatable(
                "message.createcityexpansioncore.project.decommissioned"
        ));
        sync(player, context.city());
    }

    public static void development(
            ServerPlayer player,
            BlockPos pylonPos,
            CityDevelopmentPayload.Action action
    ) {
        CityContext context = findCity(player, pylonPos);
        if (context == null || !context.city().hasMember(player.getUUID())) {
            return;
        }
        // Older clients may refresh, but cannot spend inventory or promote through legacy actions.
        sync(player, context.city());
    }

    private static CityContext findCity(ServerPlayer player, BlockPos pylonPos) {
        if (!(player.containerMenu instanceof CityPylonMenu menu)
                || !menu.getPylonPos().equals(pylonPos)
                || player.distanceToSqr(
                pylonPos.getX() + 0.5, pylonPos.getY() + 0.5, pylonPos.getZ() + 0.5
        ) > MAX_INTERACTION_DISTANCE_SQUARED
                || !(player.serverLevel().getBlockState(pylonPos).getBlock() instanceof CityPylonBlock)) {
            return null;
        }
        CityManager manager = CityManager.get(player.getServer().overworld());
        City city = manager.getCityByPylon(
                player.serverLevel().dimension().location(), pylonPos
        );
        return city == null ? null : new CityContext(manager, city);
    }

    private static void sync(ServerPlayer player, City city) {
        PacketDistributor.sendToPlayer(player, createState(player.getServer(), city, player));
    }

    /**
     * Снимок состояния города для открытого экрана.
     *
     * <p><b>Зритель обязателен и не может быть {@code null}.</b> Раньше существовал вариант без
     * зрителя, и он молча отправлял {@code canManageTerritory=false}: любое обновление состояния
     * (проект, развитие, смена цвета) выбивало право управлять территорией, и карта переставала
     * принимать claim, пока игрок не переоткроет пилон. Теперь вызывающий обязан назвать того, кому
     * отправляется снимок, и ошибка такого рода невозможна по построению.
     */
    public static CityPylonStatePayload createState(MinecraftServer server, City city, ServerPlayer viewer) {
        java.util.Objects.requireNonNull(viewer, "viewer");
        List<CityProjectSnapshot> projects = new ArrayList<>();
        for (CityProject project : city.getProjects()) {
            String status = "OFFLINE / UNLOADED";
            ServerLevel level = server.getLevel(
                    ResourceKey.create(Registries.DIMENSION, project.dimensionId())
            );
            if (level != null && level.hasChunkAt(project.controllerPos())) {
                if (level.getBlockEntity(project.controllerPos())
                        instanceof MineControllerBlockEntity controller
                        && controller.getProjectId().filter(project.projectId()::equals).isPresent()) {
                    status = controller.getRuntimeState().name();
                } else {
                    status = "OFFLINE / CONTROLLER MISSING";
                }
            }
            projects.add(new CityProjectSnapshot(
                    project.projectId(), project.projectType(), project.dimensionId(),
                    project.controllerPos(), project.creatorId(), project.resourceId(),
                    project.richness(), status
            ));
        }
        return new CityPylonStatePayload(
                city.getPylonPos(), city.getLevel(), city.plotLimit(), projects,
                null, List.of(),
                city.getClaimedPlotCount(), city.getColorRgb(),
                viewer != null && city.isAdmin(viewer.getUUID())
        );
    }

    private record CityContext(CityManager manager, City city) {
    }
}
