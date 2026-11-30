package com.example.examplemod.personnel;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.function.Supplier;

@EventBusSubscriber(modid=Personnel.ID)
final class SpecialistStation extends BlockEntity {
    static final DeferredRegister<BlockEntityType<?>> TYPES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,Personnel.ID);
    static final Supplier<BlockEntityType<SpecialistStation>> TYPE=TYPES.register("specialist_station",
            () -> BlockEntityType.Builder.of(SpecialistStation::new,StaffWorkBlocks.DAIRY_BENCH.get(),
                    StaffWorkBlocks.PRESERVING_KETTLE.get(),StaffWorkBlocks.ARMORER_BENCH.get()).build(null));
    static final BooleanProperty WORKING=BooleanProperty.create("working");

    SpecialistStation(BlockPos pos,BlockState state){super(TYPE.get(),pos,state);}

    static boolean isSpecialist(String job){
        return "Животновод".equals(job) || "Повар".equals(job) || "Оружейник".equals(job);
    }

    @SubscribeEvent static void restoreLegacy(EntityTickEvent.Post event){
        if(event.getEntity() instanceof StaffNpc npc && (npc.tickCount+npc.getId())%100==0
                && npc.level() instanceof ServerLevel level) StaffComputers.get(level).restoreWorkstation(level,npc);
    }

    static void refresh(ServerLevel level,BlockPos pos){
        var state=level.getBlockState(pos);
        if(!(state.getBlock() instanceof Block block))return;
        level.getChunkAt(pos).getBlockEntity(pos,net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.IMMEDIATE);
        boolean working=StaffComputers.get(level).working(level,pos,block);
        if(state.getValue(WORKING)!=working)level.setBlock(pos,state.setValue(WORKING,working),Block.UPDATE_CLIENTS);
    }

    static double phase(long ticks,float partial,BlockPos pos,int period){
        return (Math.floorMod(ticks+pos.getX()*43L+pos.getY()*17L+pos.getZ()*31L,period)+partial)/period;
    }

    static final class Block extends StaffWorkBlocks implements EntityBlock {
        private static final MapCodec<Block> CODEC=simpleCodec(Block::new);
        Block(Properties properties){super(properties);registerDefaultState(defaultBlockState().setValue(WORKING,false));}
        @Override protected MapCodec<Block> codec(){return CODEC;}
        boolean matches(String job){
            return ("Повар".equals(job) && this==StaffWorkBlocks.PRESERVING_KETTLE.get())
                    || ("Животновод".equals(job) && this==StaffWorkBlocks.DAIRY_BENCH.get())
                    || ("Оружейник".equals(job) && this==StaffWorkBlocks.ARMORER_BENCH.get());
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block,BlockState> builder){
            super.createBlockStateDefinition(builder);builder.add(WORKING);
        }
        @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new SpecialistStation(pos,state);}
        @Override protected void onPlace(BlockState state,Level level,BlockPos pos,BlockState previous,boolean moving){
            if(!level.isClientSide && !state.is(previous.getBlock()))level.scheduleTick(pos,this,1);
        }
        @Override protected void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random){refresh(level,pos);}
        @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type){
            if(!level.isClientSide || type!=TYPE.get() || !state.is(StaffWorkBlocks.PRESERVING_KETTLE.get()) || !state.getValue(WORKING))return null;
            return (world,pos,s,be)->{
                int tick=(int)Math.round(phase(world.getGameTime(),0,pos,128)*128);
                if(tick!=88 && tick!=93)return;
                var front=s.getValue(FACING);var right=front.getClockWise();
                double x=pos.getX()+.5+right.getStepX()*(1.035/16)-front.getStepX()*(3.075/16);
                double z=pos.getZ()+.5+right.getStepZ()*(1.035/16)-front.getStepZ()*(3.075/16);
                world.addParticle(ParticleTypes.POOF,x,pos.getY()+.99,z,0,.026,0);
            };
        }
    }
}
