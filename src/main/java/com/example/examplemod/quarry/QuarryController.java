package com.example.examplemod.quarry;

import com.example.examplemod.city.*;
import com.example.examplemod.block.SimulatedCompat;
import com.example.examplemod.machine.MachinePanels;
import net.minecraft.world.item.DyeColor;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.BlockHitResult;

public final class QuarryController extends HorizontalDirectionalBlock implements EntityBlock {
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty WING=
            net.minecraft.world.level.block.state.properties.BooleanProperty.create("wing");
    private static final MapCodec<QuarryController> CODEC=simpleCodec(QuarryController::new);
    protected MapCodec<QuarryController> codec(){return CODEC;}
    QuarryController(Properties properties){super(properties.pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK));registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH).setValue(WING,false).setValue(MachinePanels.COLOR,DyeColor.BROWN));}
    protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING,WING,MachinePanels.COLOR);}
    public static BlockPos other(BlockState state,BlockPos pos){
        var facing=state.getValue(FACING);
        return pos.relative(state.getValue(WING)?facing.getClockWise():facing.getCounterClockWise());
    }
    private static BlockPos anchor(BlockState state,BlockPos pos){return state.getValue(WING)?other(state,pos):pos;}
    public BlockState getStateForPlacement(BlockPlaceContext c){
        var state=defaultBlockState().setValue(FACING,c.getHorizontalDirection().getOpposite());
        var pos=other(state,c.getClickedPos());
        var level=c.getLevel();
        var player=c.getPlayer();
        if(!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos) || !level.getBlockState(pos).canBeReplaced()
                || !level.getFluidState(pos).isEmpty() || player!=null && (!level.mayInteract(player,pos)
                || !player.mayUseItemAt(pos,c.getClickedFace(),c.getItemInHand()))
                || player instanceof ServerPlayer server && !CityProtectionManager.canModify(server.serverLevel(),server,pos)
                || !level.isUnobstructed(state, pos, net.minecraft.world.phys.shapes.CollisionContext.empty()))return null;
        return state;
    }
    public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return state.getValue(WING)?null:new QuarryMachine(pos,state);}
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState s,BlockEntityType<T> type){
        return !level.isClientSide && type==Quarry.MACHINE.get()?(world,pos,state,be)->((QuarryMachine)be).work((ServerLevel)world):null;
    }
    @Override public void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moving){
        if(!state.is(next.getBlock()) && level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof QuarryMachine machine)
            machine.bridge.park(server,pos,true);
        if(!level.isClientSide && !state.is(next.getBlock())){
            var other=other(state,pos);
            if(level.getBlockState(other)==state.cycle(WING))level.removeBlock(other,false);
        }
        super.onRemove(state,level,pos,next,moving);
    }
    public static InteractionResult paint(ServerPlayer player,BlockPos pos,BlockState state,DyeColor color,Direction face,ItemStack tool){
        var level=player.serverLevel();
        var partner=other(state,pos);
        if(!level.hasChunkAt(partner) || !level.getWorldBorder().isWithinBounds(partner)
                || !level.mayInteract(player,partner) || !player.mayUseItemAt(partner,face,tool)
                || !CityProtectionManager.canModify(level,player,partner)
                || !SimulatedCompat.canModifySubLevelBlock(player,level,pos)
                || !SimulatedCompat.canModifySubLevelBlock(player,level,partner))return InteractionResult.FAIL;
        var second=level.getBlockState(partner);
        if(!second.is(state.getBlock()) || second.getValue(FACING)!=state.getValue(FACING)
                || second.getValue(WING)==state.getValue(WING))return InteractionResult.FAIL;
        var firstPainted=state.setValue(MachinePanels.COLOR,color);
        var secondPainted=second.setValue(MachinePanels.COLOR,color);
        if(state==firstPainted && second==secondPainted)return InteractionResult.CONSUME;
        if(state!=firstPainted && !level.setBlock(pos,firstPainted,Block.UPDATE_CLIENTS))return InteractionResult.FAIL;
        if(second!=secondPainted && !level.setBlock(partner,secondPainted,Block.UPDATE_CLIENTS)){
            if(state!=firstPainted)level.setBlock(pos,state,Block.UPDATE_CLIENTS);
            return InteractionResult.FAIL;
        }
        return InteractionResult.SUCCESS;
    }
    public boolean turn(ServerLevel level,BlockPos root,BlockState next){
        var base=level.getBlockState(root);
        var old=other(base,root);
        var dest=other(next,root);
        if(level.getBlockState(old)!=base.setValue(WING,true) || !level.isEmptyBlock(dest)
                || !(level.getBlockEntity(root) instanceof QuarryMachine machine) || !machine.parkForTurn(level))return false;
        level.setBlock(root,next,Block.UPDATE_CLIENTS);
        level.removeBlock(old,false);
        level.setBlockAndUpdate(dest,next.setValue(WING,true));
        level.updateNeighborsAt(root,this);
        return true;
    }
    public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity entity,ItemStack stack){
        if(!level.isClientSide && !state.getValue(WING))level.setBlockAndUpdate(other(state,pos),state.setValue(WING,true));
        if(entity instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof QuarryMachine machine)machine.bind(player);
    }
    protected ItemInteractionResult useItemOn(ItemStack stack,BlockState state,Level world,BlockPos pos,Player player,InteractionHand hand,BlockHitResult hit){
        if(stack.getItem() instanceof com.example.examplemod.belt.ShelfConnector){
            if(player instanceof ServerPlayer server)
                QuarryLiftPlacement.place(server,anchor(state,pos),state.getValue(FACING),stack);
            return ItemInteractionResult.sidedSuccess(world.isClientSide);
        }
        if(hit.getDirection()!=state.getValue(FACING) || !QuarryRocks.contains(stack.getItem()))return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if(player instanceof ServerPlayer p && world.getBlockEntity(anchor(state,pos)) instanceof QuarryMachine machine)machine.sample(p,stack);
        return ItemInteractionResult.sidedSuccess(world.isClientSide);
    }
    protected InteractionResult useWithoutItem(BlockState state,Level world,BlockPos pos,Player player,BlockHitResult hit){
        if(hit.getDirection()!=state.getValue(FACING))return InteractionResult.PASS;
        var local=hit.getLocation().subtract(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
        var right=hit.getDirection().getCounterClockWise();
        double x=16*((state.getValue(WING)?1.5:.5)+local.x*right.getStepX()+local.z*right.getStepZ());
        if(player instanceof ServerPlayer p && world.getBlockEntity(anchor(state,pos)) instanceof QuarryMachine machine){
            if(local.y>=5.4/16 && local.y<=11.7/16){
                if(x>=1.8 && x<=7.9)machine.change(p,-1);
                else if(x>=16.7 && x<=23.1)machine.change(p,1);
                else if(x>=24.3 && x<=30.8)machine.pause(p);
                else machine.describe(p);
            }else machine.describe(p);
        }
        return InteractionResult.sidedSuccess(world.isClientSide);
    }
}
