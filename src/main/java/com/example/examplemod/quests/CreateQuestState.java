package com.example.examplemod.quests;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.fluids.spout.SpoutBlockEntity;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class CreateQuestState extends SavedData {
    private static final String OWNER = "ccecCreateQuestSpoutOwner";
    private static final ResourceLocation STURDY_SHEET = ResourceLocation.fromNamespaceAndPath("create", "sequenced_assembly/sturdy_sheet");
    private static final ResourceLocation BRASS_CASING = ResourceLocation.fromNamespaceAndPath("create", "brass_casing");
    private static final ResourceLocation SPOUT = ResourceLocation.fromNamespaceAndPath("create", "spout");
    private static final Factory<CreateQuestState> FACTORY = new Factory<>(CreateQuestState::new, CreateQuestState::load, null);
    private final Map<UUID, Integer> flags = new HashMap<>();

    private static CreateQuestState world(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "ccec_create_quests");
    }

    private static CreateQuestState load(CompoundTag tag, HolderLookup.Provider lookup) {
        CreateQuestState data = new CreateQuestState();
        for (String key : tag.getAllKeys()) {
            try {
                data.flags.put(UUID.fromString(key), tag.getInt(key) & CreateQuestProgress.RAIL_REQUIREMENTS);
            } catch (IllegalArgumentException ignored) {
                // Ignore invalid owner identifiers in the save.
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        flags.forEach((owner, progress) -> tag.putInt(owner.toString(), progress));
        return tag;
    }

    private static void complete(MinecraftServer server, UUID owner, int quest) {
        CreateQuestState data = world(server);
        int previous = data.flags.getOrDefault(owner, 0);
        int updated = previous | quest;
        if (updated != previous) {
            data.flags.put(owner, updated);
            data.setDirty();
            ServerPlayer online = server.getPlayerList().getPlayer(owner);
            if (online != null) CreateQuestProgress.send(online, updated);
        }
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)) {
            CreateQuestProgress.send(player, world(player.server).flags.getOrDefault(player.getUUID(), 0));
        }
    }

    public static void applied(ServerPlayer player, BlockState result) {
        if (!(player instanceof FakePlayer)
                && BRASS_CASING.equals(BuiltInRegistries.BLOCK.getKey(result.getBlock()))) {
            complete(player.server, player.getUUID(), CreateQuestProgress.BRASS_CASING);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void placed(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)
                && SPOUT.equals(BuiltInRegistries.BLOCK.getKey(event.getPlacedBlock().getBlock()))
                && event.getLevel().getBlockEntity(event.getPos()) instanceof SpoutBlockEntity spout) {
            claim(spout, player);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void use(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)
                && player.isShiftKeyDown() && event.getItemStack().isEmpty()
                && event.getLevel().getBlockEntity(event.getPos()) instanceof SpoutBlockEntity spout) {
            claim(spout, player);
        }
    }

    private static void claim(SpoutBlockEntity spout, ServerPlayer player) {
        CompoundTag data = spout.getPersistentData();
        if (!data.hasUUID(OWNER)) {
            data.putUUID(OWNER, player.getUUID());
            spout.setChanged();
        }
    }

    public static void filled(SpoutBlockEntity spout, ServerLevel level, FluidStack before, int amount, ItemStack result) {
        if (!before.is(Fluids.LAVA) || amount != 500 || result.isEmpty()) return;
        var assembly = result.get(AllDataComponents.SEQUENCED_ASSEMBLY);
        if (assembly == null || !STURDY_SHEET.equals(assembly.id()) || assembly.step() != 1) return;
        CompoundTag data = spout.getPersistentData();
        if (data.hasUUID(OWNER)) {
            complete(level.getServer(), data.getUUID(OWNER), CreateQuestProgress.SPOUT);
        }
    }
}
