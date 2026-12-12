package com.example.examplemod.presentation;

import com.example.examplemod.city.CityProtectionManager;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.List;

final class DisplayItem extends BlockItem {
    DisplayItem(Block block) {
        super(block, new Properties());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("presentation.placement").withStyle(ChatFormatting.GRAY));
        String hint = getBlock() == CityDisplays.POSTER.get() ? "presentation.pick" : "presentation.edit";
        lines.add(Component.translatable(hint).withStyle(ChatFormatting.GOLD));
    }

    @Override
    protected boolean placeBlock(BlockPlaceContext context, BlockState state) {
        Level level = context.getLevel();
        // BlockItem applies these properties to the centre after placeBlock returns.
        state = context.getItemInHand().getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY).apply(state);
        var layout = new DisplayLayout(context.getClickedPos(), state.getValue(DisplayPanelBlock.FACING));
        var player = context.getPlayer();
        var collision = player == null ? CollisionContext.empty() : CollisionContext.of(player);
        for (int slot = 0; slot < DisplayLayout.COUNT; slot++) {
            BlockPos pos = layout.position(slot);
            if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.hasChunkAt(pos) || !level.isEmptyBlock(pos)
                    || !level.isUnobstructed(state, pos, collision)) {
                if (player != null) player.displayClientMessage(Component.translatable("presentation.space"), true);
                return false;
            }
            if (player instanceof ServerPlayer serverPlayer && (!level.mayInteract(player, pos)
                    || !CityProtectionManager.canModify(serverPlayer.serverLevel(), serverPlayer, pos))) {
                player.displayClientMessage(Component.translatable("presentation.denied"), true);
                return false;
            }
        }

        if (!super.placeBlock(context, state)) return false;
        if (level.isClientSide) return true;
        for (int slot = 0; slot < DisplayLayout.COUNT; slot++) {
            if (slot == DisplayLayout.MIDDLE) continue;
            BlockPos pos = layout.position(slot);
            BlockState tile = DisplayPanelBlock.Tile.at(layout.facing(), slot);
            if (!level.isEmptyBlock(pos) || !level.setBlock(pos, tile, Block.UPDATE_ALL)) {
                // Removing the centre also removes exactly the tiles placed so far.
                level.removeBlock(layout.center(), false);
                return false;
            }
        }
        return true;
    }
}
