package com.example.examplemod.sawmill;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.BlockHitResult;
import com.example.examplemod.city.CityManager;

public final class MillController extends HorizontalDirectionalBlock implements EntityBlock {
    private static final MapCodec<MillController> CODEC=simpleCodec(MillController::new);
    protected MapCodec<MillController> codec(){return CODEC;}
    MillController(Properties p){super(p);registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH));}
    protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(FACING);}
    public BlockState getStateForPlacement(BlockPlaceContext c){return defaultBlockState().setValue(FACING,c.getHorizontalDirection().getOpposite());}
    public BlockEntity newBlockEntity(BlockPos p,BlockState s){return new MillMachine(p,s);}
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l,BlockState s,BlockEntityType<T> type){
        return !l.isClientSide && type==Sawmill.MACHINE.get()?(world,pos,state,be)->((MillMachine)be).work((ServerLevel)world):null;
    }
    public void setPlacedBy(Level world,BlockPos pos,BlockState state,LivingEntity placer,ItemStack stack){
        if(placer instanceof ServerPlayer p && world.getBlockEntity(pos) instanceof MillMachine machine)machine.bind(p);
    }
    protected InteractionResult useWithoutItem(BlockState state,Level world,BlockPos pos,Player player,BlockHitResult hit){
        if(player instanceof ServerPlayer p && world.getBlockEntity(pos) instanceof MillMachine machine){
            if(machine.city==null && !p.isSpectator() && com.example.examplemod.city.CityProtectionManager.canModify(p.serverLevel(),p,pos))machine.bind(p);
            p.displayClientMessage(Component.literal(machine.status).append(" · ").append(forecast(world,pos)),true);
        }
        return InteractionResult.sidedSuccess(world.isClientSide);
    }
    static Component forecast(Level level,BlockPos pos){
        var timber=Timber.at(level.getBiome(pos));
        return timber==null?Component.literal("Нет подходящей древесины"):timber.log.getDescription().copy().append(" · "+timber.perMinute/64+" стак/мин");
    }
    public static final class Item extends net.minecraft.world.item.BlockItem {
        Item(Block block,Properties properties){super(block,properties);}
        public void inventoryTick(ItemStack stack,Level world,net.minecraft.world.entity.Entity entity,int slot,boolean held){
            if(held && entity instanceof ServerPlayer player && world.getGameTime()%12==0
                    && player.pick(player.blockInteractionRange(),1,false) instanceof BlockHitResult hit && hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK){
                var ctx=new BlockPlaceContext(player,net.minecraft.world.InteractionHand.MAIN_HAND,stack,hit);
                player.displayClientMessage(forecast(world,ctx.getClickedPos()),true);
            }
        }
    }
}
