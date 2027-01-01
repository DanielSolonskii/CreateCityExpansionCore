package com.example.examplemod.city;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.block.CityPylonBlock;
import com.example.examplemod.menu.CityPylonMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Two-step move approved by the mayor or a deputy. A carried pylon is never a reservation at the destination. */
public final class CityRelocation {
    private static final String MOVE_KEY = "createcityexpansioncore:pylon_move";

    private CityRelocation() {}

    /** Only the opaque ticket is copied to the item. The server keeps the approved shape and target. */
    record Plan(UUID token, UUID owner, CityPlot target, long origin, List<Long> shape) {
        static Plan ticket(City city, CityPlot target) {
            return new Plan(UUID.randomUUID(), city.getOwner(), target, city.getPylonPlot().packedXZ(),
                    city.getClaimedPlots().stream().map(CityPlot::packedXZ).toList());
        }

        boolean matches(City city) {
            return owner.equals(city.getOwner()) && target.dimension().equals(city.getPylonDimension())
                    && origin == city.getPylonPlot().packedXZ()
                    && shape.equals(city.getClaimedPlots().stream().map(CityPlot::packedXZ).toList());
        }

        CompoundTag encode() {
            var tag = new CompoundTag();
            tag.putUUID("Token", token);
            tag.putUUID("Owner", owner);
            tag.putString("Dimension", target.dimension().toString());
            tag.putInt("PlotX", target.plotX());
            tag.putInt("PlotZ", target.plotZ());
            tag.putLong("Origin", origin);
            tag.putLongArray("Shape", shape);
            return tag;
        }

        static Plan decode(CompoundTag tag) {
            var dimension = ResourceLocation.tryParse(tag.getString("Dimension"));
            if (dimension == null || !tag.hasUUID("Token") || !tag.hasUUID("Owner")
                    || !tag.contains("Origin", Tag.TAG_LONG) || !tag.contains("PlotX", Tag.TAG_INT)
                    || !tag.contains("PlotZ", Tag.TAG_INT) || !tag.contains("Shape", Tag.TAG_LONG_ARRAY)) return null;
            var target = new CityPlot(dimension, tag.getInt("PlotX"), tag.getInt("PlotZ"));
            if (!target.isValid()) return null;
            return new Plan(tag.getUUID("Token"), tag.getUUID("Owner"), target, tag.getLong("Origin"),
                    Arrays.stream(tag.getLongArray("Shape")).boxed().toList());
        }
    }

    /** Check the full block extents and the point nearest spawn without loading any destination chunks. */
    public static boolean allowedPlot(ServerPlayer player, ServerLevel level, CityPlot plot) {
        if (plot == null || !plot.isValid() || !level.dimension().location().equals(plot.dimension())) return false;
        var border = level.getWorldBorder();
        if (plot.minX() < border.getMinX() || plot.maxX() + 1d > border.getMaxX()
                || plot.minZ() < border.getMinZ() || plot.maxZ() + 1d > border.getMaxZ()) return false;
        var spawn = level.getSharedSpawnPos();
        var nearest = new BlockPos(Math.clamp(spawn.getX(), plot.minX(), plot.maxX()), spawn.getY(),
                Math.clamp(spawn.getZ(), plot.minZ(), plot.maxZ()));
        return !level.getServer().isUnderSpawnProtection(level, nearest, player);
    }

    public static String preview(ServerPlayer player, City city, CityPlot target) {
        ServerLevel level = player.serverLevel();
        var manager = CityManager.get(level.getServer().overworld());
        if (city == null || !city.isPylonActive() || !city.isAdmin(player.getUUID())
                || !player.isAlive() || player.isSpectator() || !player.getAbilities().mayBuild
                || !(player.containerMenu instanceof CityPylonMenu menu)
                || !menu.getPylonPos().equals(city.getPylonPos())
                || !menu.getDimensionId().equals(city.getPylonDimension())
                || !level.dimension().location().equals(city.getPylonDimension())
                || player.distanceToSqr(city.getPylonPos().getCenter()) > 64
                || !level.hasChunkAt(city.getPylonPos())
                || !level.getBlockState(city.getPylonPos()).is(CreateCityExpansionCore.CITY_PYLON.get())) {
            return "Мэру или заместителю нужно открыть настройки рядом с действующим пилоном.";
        }
        return manager.checkRelocation(city, player.getUUID(), target, p -> allowedPlot(player, level, p));
    }

    public static String collect(ServerPlayer player, City city, CityPlot target) {
        String rejection = preview(player, city, target);
        if (!rejection.isEmpty()) return rejection;
        if (player.getInventory().getFreeSlot() < 0) return "Освободите место для пилона в инвентаре.";
        ServerLevel level = player.serverLevel();
        var manager = CityManager.get(level.getServer().overworld());
        var plan = Plan.ticket(city, target);
        ItemStack stack = CityPylonBlock.transferableStack(city);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, data -> data.putUUID(MOVE_KEY, plan.token()));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Пилон · " + area(target)));
        if (!level.removeBlock(city.getPylonPos(), false)) return "Не удалось снять пилон.";
        manager.beginRelocation(city, plan);
        player.getInventory().placeItemBackInInventory(stack, false);
        player.closeContainer();
        player.sendSystemMessage(Component.literal("Установите пилон в пределах " + area(target)
                + ". До установки прежняя земля защищена. Для отмены поставьте пилон на прежней территории."));
        return "";
    }

    static String area(CityPlot plot) {
        return "X " + plot.minX() + "…" + plot.maxX() + ", Z " + plot.minZ() + "…" + plot.maxZ();
    }

    public static boolean containsTicket(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(MOVE_KEY);
    }

    public static String validateItem(ServerPlayer player, BlockPos pos, ItemStack stack, boolean commit) {
        var level = player.serverLevel();
        if (commit && (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(CreateCityExpansionCore.CITY_PYLON.get()))) {
            return "Пилон не установлен.";
        }
        var manager = CityManager.get(level.getServer().overworld());
        City city = CityPylonItemData.read(stack).map(manager::getCity).orElse(null);
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!data.hasUUID(MOVE_KEY) || !player.isAlive() || player.isSpectator() || !player.getAbilities().mayBuild) {
            return "Установка этого пилона недоступна.";
        }
        return manager.placeRelocation(city, player.getUUID(), data.getUUID(MOVE_KEY),
                level.dimension().location(), pos, p -> allowedPlot(player, level, p), commit);
    }
}
