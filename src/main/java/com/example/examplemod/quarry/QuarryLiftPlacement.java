package com.example.examplemod.quarry;

import com.example.examplemod.block.SimulatedCompat;
import com.example.examplemod.multiblock.MineBlueprints;
import com.example.examplemod.territory.LandGuard;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;

/** The lower pulley is enclosed once the quarry floor is finished. */
final class QuarryLiftPlacement {
    static void place(ServerPlayer player, BlockPos origin, Direction facing, ItemStack connector) {
        var level = player.serverLevel();
        if (!player.mayBuild() || !editable(player, origin, connector)) return;
        var layout = QuarryPlan.forAssembly(level, origin, facing);
        var bottom = layout.plan.worldPosition(layout.lift, origin, facing);
        var top = bottom.above(layout.liftLength - 1);
        var axis = MineBlueprints.rotation(facing).rotate(layout.liftOutput).getClockWise().getAxis();
        var shaft = QuarryPlan.createBlock("shaft").defaultBlockState().setValue(BlockStateProperties.AXIS, axis);
        int missing = 0;
        for (int i = 0; i < layout.liftLength; i++) {
            var pos = bottom.above(i);
            if (!editable(player, pos, connector)) return;
            boolean end = pos.equals(bottom) || pos.equals(top);
            var state = level.getBlockState(pos);
            if (end && state.is(shaft.getBlock()) && state.getValue(BlockStateProperties.AXIS) == axis) continue;
            if (!state.isAir() || level.getBlockEntity(pos) != null
                    || !level.isUnobstructed(shaft, pos, CollisionContext.empty())) {
                player.displayClientMessage(Component.translatable("item.createcityexpansioncore.shelf_belt.blocked", pos.toShortString()), true);
                return;
            }
            if (end) missing++;
        }
        var inventory = player.getInventory().items;
        var item = shaft.getBlock().asItem();
        if (!player.isCreative() && inventory.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum() < missing) {
            player.displayClientMessage(Component.translatable("item.createcityexpansioncore.shelf_belt.shafts", missing), true);
            return;
        }
        // Charge each shaft only when placed. Incompatible rotation or Create's length
        // limit can still prevent connection, in which case both shafts stay in the world.
        for (var pos : new BlockPos[]{bottom, top}) {
            if (!level.getBlockState(pos).isAir()) continue;
            if (!level.setBlockAndUpdate(pos, shaft)) return;
            if (!player.isCreative()) inventory.stream().filter(s -> s.is(item)).findFirst().orElseThrow().shrink(1);
        }
        if (!BeltConnectorItem.validateAxis(level, bottom) || !BeltConnectorItem.validateAxis(level, top)
                || !BeltConnectorItem.canConnect(level, bottom, top)) return;
        BeltConnectorItem.createBelts(level, bottom, top);
        if (!(level.getBlockEntity(bottom) instanceof com.simibubi.create.content.kinetics.belt.BeltBlockEntity)) return;
        QuarryBelt.install(level, layout.plan, origin, facing);
        connector.remove(AllDataComponents.BELT_FIRST_SHAFT);
        connector.consume(1, player);
        player.getInventory().setChanged();
    }

    private static boolean editable(ServerPlayer player, BlockPos pos, ItemStack stack) {
        var level = player.serverLevel();
        return level.hasChunkAt(pos) && !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(player, pos) && player.mayUseItemAt(pos, Direction.UP, stack)
                && LandGuard.canEdit(level, player, pos) && SimulatedCompat.canModifySubLevelBlock(player, level, pos);
    }
}
