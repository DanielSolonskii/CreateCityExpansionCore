package com.example.examplemod.projectboard;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;

public class BoardBlock extends Block implements EntityBlock {
    public BoardBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_FACING);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return state.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis() == Direction.Axis.Z
                ? box(0,0,5,16,16,11) : box(5,0,0,11,16,16);
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new BoardEntity(pos, state); }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moving){
        if(!next.is(this) && level instanceof net.minecraft.server.level.ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof BoardEntity board && board.linked){
            var economy=com.example.examplemod.economy.EconomyManager.get(serverLevel.getServer().overworld());
            if(economy.projects().boards().removeEmpty(board))economy.setDirty();
        }
        super.onRemove(state,level,pos,next,moving);
        if(!next.is(this) && level instanceof net.minecraft.server.level.ServerLevel serverLevel)
            BoardMapIndex.get(serverLevel).remove(pos);
    }

    @Override public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean harvest, net.minecraft.world.level.material.FluidState fluid){
        if(player instanceof ServerPlayer actor && level.getBlockEntity(pos) instanceof BoardEntity project
                && !project.manages(actor) && !actor.hasPermissions(2)){
            actor.displayClientMessage(net.minecraft.network.chat.Component.translatable("board.ccec.denied"),true);
            return false;
        }
        if(level.getBlockEntity(pos) instanceof BoardEntity board && board.orders.hasAssets()){
            if(!level.isClientSide)player.displayClientMessage(net.minecraft.network.chat.Component.translatable("board.ccec.empty_first"),true);
            return false;
        }
        return super.onDestroyedByPlayer(state,level,pos,player,harvest,fluid);
    }
    @Override protected void onExplosionHit(BlockState state,Level level,BlockPos pos,Explosion explosion,java.util.function.BiConsumer<ItemStack,BlockPos> drops){
        if(level.getBlockEntity(pos) instanceof BoardEntity board && (board.orders.hasAssets() || !board.draft()))return;
        super.onExplosionHit(state,level,pos,explosion,drops);
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof BoardEntity board) board.place(player);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer viewer && level.getBlockEntity(pos) instanceof BoardEntity board) board.open(viewer);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
