package com.example.examplemod.noticeboard;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

final class NoticeBoard extends HorizontalDirectionalBlock implements EntityBlock {
    NoticeBoard(Properties properties) {
        super(properties);
    }

    @Override protected MapCodec<NoticeBoard> codec() {
        return simpleCodec(NoticeBoard::new);
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new NoticeBoardEntity(pos, state);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Direction side = context.getClickedFace();
        BlockState support = level.getBlockState(pos.relative(side.getOpposite()));
        Direction facing = side.getAxis().isHorizontal() ? side : context.getHorizontalDirection().getOpposite();
        // A click on a thin side edge extends the panel in its original plane.
        if (support.is(this)) facing = support.getValue(FACING);
        NoticeBoardLayout layout = NoticeBoardLayout.scan(level, pos, facing);
        if (layout == null || layout.overlaps(pos, panel ->
                level.getBlockEntity(panel) instanceof NoticeBoardEntity board ? board.occupiedRows() : -1)) {
            if (context.getPlayer() != null && level.isClientSide)
                context.getPlayer().displayClientMessage(Component.translatable(
                        layout == null ? "notice_board.limit" : "notice_board.overlap"), true);
            return null;
        }
        return defaultBlockState().setValue(FACING, facing);
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case NORTH -> box(0, 0, 14, 16, 16, 16);
            case SOUTH -> box(0, 0, 0, 16, 16, 2);
            case WEST -> box(14, 0, 0, 16, 16, 16);
            default -> box(0, 0, 0, 2, 16, 16);
        };
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          Player player, BlockHitResult hit) {
        if (player.isSpectator() || !player.mayBuild() || player.getMainHandItem().is(asItem()))
            return InteractionResult.PASS;
        if (level.isClientSide && level.getBlockEntity(pos) instanceof NoticeBoardEntity board)
            NoticeBoardScreen.open(board, player, hit);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
