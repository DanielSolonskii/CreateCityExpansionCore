package com.example.examplemod.agro;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;

final class Chalkboard extends HorizontalDirectionalBlock implements EntityBlock {
    Chalkboard(Properties props) { super(props); }
    protected MapCodec<Chalkboard> codec() { return simpleCodec(Chalkboard::new); }
    protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FACING); }
    public BlockEntity newBlockEntity(BlockPos p,BlockState s) { return new ChalkDrawing(p,s); }
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction face=ctx.getClickedFace();
        return defaultBlockState().setValue(FACING,face.getAxis().isHorizontal()?face:ctx.getHorizontalDirection().getOpposite());
    }
    protected BlockState rotate(BlockState s,Rotation r) { return s.setValue(FACING,r.rotate(s.getValue(FACING))); }
    protected BlockState mirror(BlockState s,Mirror m) { return rotate(s,m.getRotation(s.getValue(FACING))); }

    protected VoxelShape getShape(BlockState s,BlockGetter world,BlockPos pos,CollisionContext ctx) {
        return switch(s.getValue(FACING)) {
            case NORTH -> box(0,0,14,16,16,16);
            case SOUTH -> box(0,0,0,16,16,2);
            case WEST -> box(14,0,0,16,16,16);
            default -> box(0,0,0,2,16,16);
        };
    }
    protected InteractionResult useWithoutItem(BlockState s,Level level,BlockPos p,Player player,BlockHitResult hit) {
        if (player.isSpectator() || !player.mayBuild()) return InteractionResult.PASS;
        if (level.isClientSide && level.getBlockEntity(p) instanceof ChalkDrawing drawing)
            ChalkScreen.open(drawing);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
