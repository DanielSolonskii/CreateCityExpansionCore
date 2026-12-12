package com.example.examplemod.climate;

import com.example.examplemod.machine.MachinePanels;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;

public final class ClimateController extends HorizontalDirectionalBlock implements EntityBlock {
    private static final MapCodec<ClimateController> CODEC = simpleCodec(ClimateController::new);

    ClimateController(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH)
                .setValue(MachinePanels.COLOR, MachinePanels.DEFAULT_COLOR));
    }

    @Override protected MapCodec<ClimateController> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, MachinePanels.COLOR);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }
    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new ClimateMachine(pos,state);}
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type){
        if (type != ClimateStation.MACHINE.get()) return null;
        if (level.isClientSide) return (world,pos,s,be) -> ClimateStationAudio.update((ClimateMachine)be);
        return (world,pos,s,be) -> ((ClimateMachine)be).tick((ServerLevel)world);
    }
    @Override protected void onRemove(BlockState old,Level level,BlockPos pos,BlockState next,boolean moving){
        if(!old.is(next.getBlock()) && level instanceof ServerLevel server && level.dimension()==Level.OVERWORLD){
            var data=ClimateLedger.get(server);
            for(var station:data.stations.values())if(pos.equals(station.controller)){
                station.controller=null; station.tier=0; data.setDirty();
            }
        }
        super.onRemove(old,level,pos,next,moving);
    }
}
