package com.example.examplemod.presentation;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityProtectionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
abstract class DisplayPanelBlock extends Block {
    static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    static final IntegerProperty SLOT = IntegerProperty.create("slot", 0, DisplayLayout.COUNT - 1);

    DisplayPanelBlock(Properties properties) {
        super(properties);
    }

    static final class Center extends DisplayPanelBlock implements EntityBlock {
        Center(Properties properties) {
            super(properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PresentationDisplay(pos, state);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            Direction face = context.getClickedFace();
            if (face.getAxis().isVertical()) face = context.getHorizontalDirection().getOpposite();
            return defaultBlockState().setValue(FACING, face);
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
            super.onRemove(state, level, pos, next, moving);
            if (next.is(this) || level.isClientSide || level.restoringBlockSnapshots) return;
            var layout = new DisplayLayout(pos, state.getValue(FACING));
            for (int slot = 0; slot < DisplayLayout.COUNT; slot++) {
                if (slot == DisplayLayout.MIDDLE) continue;
                BlockPos tile = layout.position(slot);
                if (level.getBlockState(tile) == Tile.at(layout.facing(), slot)) {
                    level.removeBlock(tile, false);
                }
            }
        }
    }

    static final class Tile extends DisplayPanelBlock {
        Tile(Properties properties) {
            super(properties);
        }

        static BlockState at(Direction face, int slot) {
            return CityDisplays.TILE.get().defaultBlockState().setValue(FACING, face).setValue(SLOT, slot);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(SLOT);
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
            super.onRemove(state, level, pos, next, moving);
            if (next.is(this) || level.isClientSide || level.restoringBlockSnapshots) return;
            // Non-player removal (e.g. an explosion) must also dismantle the display.
            BlockPos center = layout(pos, state).center();
            if (matches(level.getBlockState(center), state)) level.removeBlock(center, false);
        }

        @Override
        public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
            BlockState center = level.getBlockState(layout(pos, state).center());
            return matches(center, state) ? new ItemStack(center.getBlock()) : ItemStack.EMPTY;
        }
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        if (mirror == Mirror.NONE) return state;
        if (state.hasProperty(SLOT)) {
            int slot = state.getValue(SLOT);
            state = state.setValue(SLOT, slot + DisplayLayout.SIZE - 1 - 2 * (slot % DisplayLayout.SIZE));
        }
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (state.getValue(FACING)) {
            case NORTH -> box(0, 0, 14, 16, 16, 16);
            case SOUTH -> box(0, 0, 0, 16, 16, 2);
            case WEST -> box(14, 0, 0, 16, 16, 16);
            default -> box(0, 0, 0, 2, 16, 16);
        };
    }

    private static DisplayLayout layout(BlockPos pos, BlockState state) {
        int slot = state.getOptionalValue(SLOT).orElse(DisplayLayout.MIDDLE);
        return DisplayLayout.fromTile(pos, state.getValue(FACING), slot);
    }

    private static boolean matches(BlockState center, BlockState part) {
        return center.getBlock() instanceof Center && center.getValue(FACING) == part.getValue(FACING);
    }

    static PresentationDisplay find(Level level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return null;
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof DisplayPanelBlock)) return null;
        BlockPos center = layout(pos, state).center();
        if (!level.hasChunkAt(center) || !matches(level.getBlockState(center), state)) return null;
        return level.getBlockEntity(center) instanceof PresentationDisplay display ? display : null;
    }

    // Cancel before vanilla damages the tool or commits a partial break across a plot boundary.
    @SubscribeEvent
    public static void checkBreak(BlockEvent.BreakEvent event) {
        if (!(event.getState().getBlock() instanceof DisplayPanelBlock)
                || !(event.getPlayer() instanceof ServerPlayer player)) return;
        var level = player.serverLevel();
        var layout = layout(event.getPos(), event.getState());
        if (!matches(level.getBlockState(layout.center()), event.getState())) return;
        for (int slot = 0; slot < DisplayLayout.COUNT; slot++) {
            BlockPos part = layout.position(slot);
            if (!level.mayInteract(player, part) || !CityProtectionManager.canModify(level, player, part)) {
                event.setCanceled(true);
                player.displayClientMessage(Component.translatable("presentation.denied"), true);
                return;
            }
        }
    }

    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player,
                                       boolean harvest, FluidState fluid) {
        // Only the centre has a loot table. Creative removal never drops an item.
        if (!level.isClientSide && this instanceof Tile) {
            BlockPos center = layout(pos, state).center();
            if (matches(level.getBlockState(center), state)) {
                return level.destroyBlock(center, harvest && !player.isCreative(), player);
            }
        }
        return super.onDestroyedByPlayer(state, level, pos, player, harvest, fluid);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.is(CityDisplays.REMOTE.get())) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        PresentationDisplay display = find(level, pos);
        if (display == null || player.isSpectator() || !player.mayBuild()) return InteractionResult.PASS;
        if (level.isClientSide) PresentationRenderer.edit(display, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
