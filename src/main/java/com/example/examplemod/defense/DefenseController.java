package com.example.examplemod.defense;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.machine.MachinePanels;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.BlockHitResult;

public final class DefenseController extends HorizontalDirectionalBlock implements EntityBlock {
    private static final MapCodec<DefenseController> CODEC=simpleCodec(DefenseController::new);
    DefenseController(Properties props){super(props);registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH).setValue(MachinePanels.COLOR,MachinePanels.DEFAULT_COLOR));}
    @Override protected MapCodec<DefenseController> codec(){return CODEC;}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING,MachinePanels.COLOR);}
    @Override public BlockState getStateForPlacement(BlockPlaceContext c){return defaultBlockState().setValue(FACING,c.getHorizontalDirection().getOpposite());}
    @Override protected BlockState rotate(BlockState state,Rotation rotation){return state.setValue(FACING,rotation.rotate(state.getValue(FACING)));}
    @Override protected BlockState mirror(BlockState state,Mirror mirror){return rotate(state,mirror.getRotation(state.getValue(FACING)));}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new DefenseMachine(pos,state);}
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type){
        return !level.isClientSide && type==DefenseBattery.MACHINE.get()?(world,pos,s,be)->((DefenseMachine)be).tick((ServerLevel)world):null;
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit){
        if(level instanceof ServerLevel server){
            var city=DefenseBattery.city(server,pos);
            String key="ward_incomplete";
            if(city!=null && pos.equals(city.defense().anchor) && city.defense().tier>0){
                var r=city.defense();
                if(!city.isOwner(player.getUUID())) key="ward_owner";
                else{
                    r.configure(r.tier,!r.paused,System.currentTimeMillis());
                    CityManager.get(server).setDirty();
                    ((DefenseMachine)level.getBlockEntity(pos)).refresh();
                    key=r.paused?"ward_paused":"ward_resumed";
                }
            }
            player.displayClientMessage(Component.translatable("gui.createcityexpansioncore.machine.state."+key),true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
