package com.example.examplemod.agro;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.neoforge.fluids.FluidUtil;

final class Sprinkler extends Block implements EntityBlock {
    static final DirectionProperty FACE=BlockStateProperties.FACING;
    static final IntegerProperty MODE=IntegerProperty.create("mode",0,2);
    Sprinkler(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(FACE,Direction.UP).setValue(MODE,0));
    }
    protected MapCodec<Sprinkler> codec() { return simpleCodec(Sprinkler::new); }
    protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FACE,MODE); }
    public BlockState getStateForPlacement(BlockPlaceContext c) {
        return defaultBlockState().setValue(FACE,c.getClickedFace());
    }
    protected VoxelShape getShape(BlockState s,BlockGetter l,BlockPos p,CollisionContext c) {
        return switch (s.getValue(FACE)) {
            case UP -> box(2,0,2,14,15,14);
            case DOWN -> box(2,1,2,14,16,14);
            case NORTH -> box(2,2,1,14,14,16);
            case SOUTH -> box(2,2,0,14,14,15);
            case WEST -> box(1,2,2,16,14,14);
            case EAST -> box(0,2,2,15,14,14);
        };
    }
    protected BlockState rotate(BlockState s,Rotation r) { return s.setValue(FACE,r.rotate(s.getValue(FACE))); }
    protected BlockState mirror(BlockState s,Mirror m) { return s.setValue(FACE,m.mirror(s.getValue(FACE))); }

    static BlockPos center(BlockPos pos,Direction face) {
        return face.getAxis().isHorizontal() ? pos.relative(face,4) : pos;
    }
    public BlockEntity newBlockEntity(BlockPos p,BlockState s) { return new Irrigator(p,s); }
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l,BlockState s,BlockEntityType<T> t) {
        return !l.isClientSide && t==Agro.WATERER.get() ? (w,p,b,e)->((Irrigator)e).tick() : null;
    }
    protected ItemInteractionResult useItemOn(ItemStack item,BlockState s,Level l,BlockPos p,Player user,InteractionHand hand,BlockHitResult hit) {
        if (l.getBlockEntity(p) instanceof Irrigator be && item.getItem() instanceof BucketItem) {
            if (l.isClientSide || FluidUtil.interactWithFluidHandler(user,hand,be.tank)) return ItemInteractionResult.sidedSuccess(l.isClientSide);
            return ItemInteractionResult.FAIL;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }
    protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player user,BlockHitResult hit) {
        if (!l.isClientSide && l.getBlockEntity(p) instanceof Irrigator be)
            user.displayClientMessage(be.tank.getFluid().getHoverName().copy().append(" · "+be.tank.getFluidAmount()+" / 2000 mB"),true);
        return InteractionResult.sidedSuccess(l.isClientSide);
    }
}