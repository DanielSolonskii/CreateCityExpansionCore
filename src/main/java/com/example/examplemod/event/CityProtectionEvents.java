package com.example.examplemod.event;

import com.example.examplemod.city.CityProtectionManager;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.block.SimulatedCompat;
import com.example.examplemod.electrical.DrillUnitBlock;
import com.example.examplemod.electrical.bridge.DcBridgeBlock;
import com.example.examplemod.quarry.QuarryController;
import com.example.examplemod.sawmill.CircularSaw;
import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;

public class CityProtectionEvents {
    private static final ResourceLocation YIGD_GRAVE = ResourceLocation.fromNamespaceAndPath("yigd", "grave");

    /** Called only after a committed type change, never from cancellable Break/Place events. */
    public static void onBlockChanged(ServerLevel level, BlockPos pos, BlockState previous, BlockState next) {
        var overworld = level.getServer().overworld();
        if (overworld == null) return;
        CityManager cities = CityManager.get(overworld);
        if (!cities.hasBlockAccessGrants()) return;
        var previousId = BuiltInRegistries.BLOCK.getKey(previous.getBlock());
        var nextId = BuiltInRegistries.BLOCK.getKey(next.getBlock());
        cities.onBlockChanged(level.dimension().location(), pos, previousId, nextId);
        if (cities.hasTransportAccessGrants())
            SimulatedCompat.onBlockChanged(level, pos, previousId, nextId, cities);
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {

        if (!(event.getPlayer() instanceof ServerPlayer player)) {
            return;
        }

        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!canDismantle(level, player, event.getPos(), event.getState())) {

            event.setCanceled(true);

            player.sendSystemMessage(
                    net.minecraft.network.chat.Component.literal(
                            "§cЭта территория защищена городом."
                    )
            );
        }
    }

    // A purchase or release may leave an existing structure across two owners' plots.
    // Mirror the linked parts removed by the block itself, without force-loading its neighbours.
    private static boolean canDismantle(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState state) {
        if (!LandGuard.canEdit(level, player, pos)) return false;
        if (state.getBlock() instanceof com.example.examplemod.estate.EstateOfficeBlock) {
            var land = CityManager.get(level.getServer().overworld()).territoryAt(level.dimension().location(), pos);
            return land.estate() == null || !land.estate().office().equals(pos)
                    || !(player instanceof FakePlayer) && land.city().isAdmin(player.getUUID());
        }
        if (state.getBlock() instanceof DrillUnitBlock drill
                && state.getValue(DrillUnitBlock.PART) != DrillUnitBlock.Part.SINGLE) {
            BlockPos base = DrillUnitBlock.origin(pos, state);
            for (BlockPos offset : BlockPos.betweenClosed(0, 0, 0, 1, 1, 1)) {
                var part = base.offset(offset);
                if (part.equals(pos) || LandGuard.canEdit(level, player, part)) continue;
                if (!level.hasChunkAt(part) || level.getBlockState(part) == drill.partState(offset.getX(),
                        offset.getY(), offset.getZ(), state.getValue(DrillUnitBlock.FACING))) return false;
            }
        } else if (state.getBlock() instanceof CircularSaw) {
            var root = pos.subtract(CircularSaw.offset(state, state.getValue(CircularSaw.CELL)));
            for (int i = 0; i < 9; i++) {
                var part = root.offset(CircularSaw.offset(state, i));
                if (part.equals(pos) || LandGuard.canEdit(level, player, part)) continue;
                if (!level.hasChunkAt(part) || CircularSaw.matches(level.getBlockState(part), state.setValue(CircularSaw.CELL, i)))
                    return false;
            }
        } else if (state.getBlock() instanceof DcBridgeBlock) {
            var part = DcBridgeBlock.partner(pos, state);
            return LandGuard.canEdit(level, player, part)
                    || level.hasChunkAt(part) && !DcBridgeBlock.matches(state, level.getBlockState(part));
        } else if (state.getBlock() instanceof QuarryController) {
            var part = QuarryController.other(state, pos);
            return LandGuard.canEdit(level, player, part)
                    || level.hasChunkAt(part) && level.getBlockState(part) != state.cycle(QuarryController.WING);
        } else if (state.getBlock() instanceof BedBlock) {
            var facing = state.getValue(BedBlock.FACING);
            var part = pos.relative(state.getValue(BedBlock.PART) == BedPart.FOOT ? facing : facing.getOpposite());
            return LandGuard.canEdit(level, player, part)
                    || level.hasChunkAt(part) && !level.getBlockState(part).is(state.getBlock());
        }
        return true;
    }

    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        if (!(event.getLevel() instanceof ServerLevel level)) return;
        // A door, bed or other multi-block placement can cross a parcel seam.
        if (!LandGuard.canEdit(level, player, event.getPos())
                || event instanceof BlockEvent.EntityMultiPlaceEvent multi
                && multi.getReplacedBlockSnapshots().stream()
                .anyMatch(snapshot -> !LandGuard.canEdit(level, player, snapshot.getPos()))) {

            event.setCanceled(true);

            player.sendSystemMessage(
                    net.minecraft.network.chat.Component.literal(
                            "§cЭта территория защищена городом."
                    )
            );
        }
    }
    // Traveler's Backpack can remove the block during RightClickBlock, before a BreakEvent.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBackpackPickup(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isShiftKeyDown()) return;
        ServerLevel level = player.serverLevel();
        BlockPos pos = event.getPos();
        if (!level.hasChunkAt(pos)) return;
        var id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        if (!id.getNamespace().equals("travelersbackpack") || id.getPath().endsWith("_sleeping_bag")) return;
        if (CityProtectionManager.canModify(level, player, pos)) return;

        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        if (event.getHand() == InteractionHand.MAIN_HAND) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("§cЭта территория защищена городом."));
        }
    }

    @SubscribeEvent
    public static void onBlockInteract(
            net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event
    ) {

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        if (player instanceof FakePlayer && !LandGuard.canEdit(player.serverLevel(), player, event.getPos())) {
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
            event.setCanceled(true);
            return;
        }
        if (com.example.examplemod.personnel.TradeCounter.handleTradeClick(player, event.getHand(),
                event.getPos(), event.getHitVec())) {
            event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
            event.setCanceled(true);
            return;
        }
        boolean wrench = event.getItemStack().getItem() instanceof com.simibubi.create.content.equipment.wrench.WrenchItem;
        var level = player.serverLevel();
        boolean allowed = wrench
                ? level.hasChunkAt(event.getPos()) && canDismantle(level, player, event.getPos(), level.getBlockState(event.getPos()))
                : player instanceof FakePlayer || CityProtectionManager.canInteract(level, player, event.getPos());
        if (!allowed) {
            // Only YIGD's block action may run. YIGD checks the owner, locks and recovery rules.
            if (event.getHand() == InteractionHand.MAIN_HAND && isUnclaimedGrave(player.serverLevel(), event.getPos())) {
                event.setUseItem(TriState.FALSE);
                return;
            }

            event.setCanceled(true);
            // The client may retry with the off hand after the server has already removed the grave.
            if (event.getHand() == InteractionHand.OFF_HAND) return;

            player.sendSystemMessage(
                    net.minecraft.network.chat.Component.literal(
                            "§cЭта территория защищена городом."
                    )
            );
        }
    }

    private static boolean isUnclaimedGrave(ServerLevel level, BlockPos pos) {
        if (!YIGD_GRAVE.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()))) return false;
        var grave = level.getBlockEntity(pos);
        if (grave == null) return false;
        // YIGD 2.0 uses the same block for decorative headstones and player graves.
        var data = grave.saveWithoutMetadata(level.registryAccess());
        return data.hasUUID("graveId") && !data.getBoolean("claimed");
    }

}
