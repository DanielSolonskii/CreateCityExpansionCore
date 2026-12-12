package com.example.examplemod.agro;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;

@EventBusSubscriber(modid=Agro.ID)
public final class Irrigator extends BlockEntity {
    final FluidTank tank=new FluidTank(2000,s->s.is(Fluids.WATER) || s.is(Agro.FOOD.get())) {
        protected void onContentsChanged() { setChanged(); }
    };
    private int debt;
    private long lastDose = Long.MIN_VALUE;
    private static final int SWEEP_TICKS = 81 * 2;
    private Direction cachedFace;
    private final BlockPos[] beds=new BlockPos[81];
    private static final Map<ServerLevel,Map<BlockPos,Irrigator>> pending=new IdentityHashMap<>();
    Irrigator(BlockPos p,BlockState s) { super(Agro.WATERER.get(),p,s); }

    // Match world columns by residue so overlapping devices visit each plant on the same tick.
    void tick() {
        ServerLevel l=(ServerLevel)level;
        long time=l.getGameTime();
        if (time%2!=0) return;
        int mode=tank.isEmpty() || l.hasNeighborSignal(worldPosition)?0:tank.getFluid().is(Agro.FOOD.get())?2:1;
        if (getBlockState().getValue(Sprinkler.MODE)!=mode) {
            l.setBlock(worldPosition,getBlockState().setValue(Sprinkler.MODE,mode),2);
        }
        if (mode==0) return;
        int index=(int)(time/2%81);
        var face=getBlockState().getValue(Sprinkler.FACE);
        if (cachedFace!=face) {
            Arrays.fill(beds,null);
            cachedFace=face;
        }
        var center=Sprinkler.center(worldPosition,face);
        int x=center.getX(), z=center.getZ();
        int dx=Math.floorMod(index%9-x+4,9)-4, dz=Math.floorMod(index/9-z+4,9)-4;
        var top=center.offset(dx,0,dz);
        if (!l.hasChunkAt(top)) return;
        var bed=beds[index];
        if (bed==null || (time/162)%4==0 || !soil(l.getBlockState(bed))) {
            bed=null;
            for (int i=1;i<=5;i++) {
                var pos=top.below(i);
                var state=l.getBlockState(pos);
                if (soil(state)) { bed=pos; break; }
                if (state.isSolidRender(l,pos)) break;
            }
            beds[index]=bed;
        }
        if (bed!=null) pending.computeIfAbsent(l,key->new HashMap<>()).merge(bed,this,
                (a,b)->a.tank.getFluid().is(Agro.FOOD.get())?a:b);
        // Bill in mB with fractional carry. Fertilizer is charged only during productive sweeps.
        if (mode==1) charge(1000);
    }

    private void charge(int units) {
        debt+=units;
        if (debt>=1200) {
            tank.drain(debt/1200,EXECUTE);
            debt%=1200;
        }
    }
    private void dose(ServerLevel l,boolean food) {
        long sweep=l.getGameTime()/SWEEP_TICKS;
        if (food && lastDose!=sweep) {
            lastDose=sweep;
            charge(100*SWEEP_TICKS);
        }
    }

    private static boolean soil(BlockState s) {
        return s.is(Blocks.FARMLAND) || s.hasProperty(FarmBlock.MOISTURE) || s.is(net.minecraft.tags.BlockTags.DIRT)
                || s.is(net.minecraft.tags.BlockTags.SAND);
    }
    @SubscribeEvent public static void finish(LevelTickEvent.Post e) {
        if (!(e.getLevel() instanceof ServerLevel l)) return;
        var jobs=pending.remove(l);
        if (jobs!=null) jobs.forEach((p,be)->{
            if (!be.isRemoved() && !be.tank.isEmpty() && l.hasChunkAt(p)) be.irrigate(l,p);
        });
    }
    private void irrigate(ServerLevel l,BlockPos bed) {
        var soil=l.getBlockState(bed);
        if (soil.hasProperty(FarmBlock.MOISTURE) && soil.getValue(FarmBlock.MOISTURE)<7)
            l.setBlock(bed,soil.setValue(FarmBlock.MOISTURE,7),2);
        var pos=bed.above();
        var s=l.getBlockState(pos);
        if (s.isAir() || l.getRawBrightness(pos,0)<9) return;
        boolean rich=BuiltInRegistries.BLOCK.getKey(soil.getBlock()).getNamespace().equals("farmersdelight");
        boolean food=tank.getFluid().is(Agro.FOOD.get());
        int extra=food?(rich?9:4):(rich?3:1);
        if (s.is(Blocks.CACTUS) || s.is(Blocks.SUGAR_CANE)) {
            if (l.getBlockState(pos.above()).is(s.getBlock())) pos=pos.above();
            if (!l.isEmptyBlock(pos.above()) || !s.canSurvive(l,pos.above())) return;
            dose(l,food);
            if (l.random.nextDouble()<extra*8.1/1080) l.setBlockAndUpdate(pos.above(),s.getBlock().defaultBlockState());
            return;
        }
        if (!(s.getBlock() instanceof CropBlock || s.getBlock() instanceof StemBlock || s.is(Blocks.SWEET_BERRY_BUSH)
                || BuiltInRegistries.BLOCK.getKey(s.getBlock()).getNamespace().equals("farmersdelight"))) return;
        if (!(s.getBlock().getStateDefinition().getProperty("age") instanceof IntegerProperty age)) return;
        int current=s.getValue(age);
        if (current>=Collections.max(age.getPossibleValues())) {
            if (s.getBlock() instanceof StemBlock) {
                boolean free=false;
                for (Direction side:Direction.Plane.HORIZONTAL) {
                    BlockPos target=pos.relative(side);
                    if (l.hasChunkAt(target) && l.isEmptyBlock(target) && soil(l.getBlockState(target.below()))) free=true;
                }
                if (!free) return;
                dose(l,food);
                if (l.random.nextDouble()<extra*8.1/180) s.randomTick(l,pos,l.random);
            }
            return;
        }
        dose(l,food);
        if (l.random.nextDouble()<extra*8.1/180) {
            if (s.getBlock() instanceof CropBlock || s.is(Blocks.SWEET_BERRY_BUSH) || s.getBlock() instanceof StemBlock)
                l.setBlock(pos,s.setValue(age,current+1),3);
            else s.randomTick(l,pos,l.random);
            if (food && l.random.nextInt(6)==0)
                l.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                        pos.getX()+.5,pos.getY()+.6,pos.getZ()+.5,2,.14,.1,.14,0);
        }
    }
    protected void saveAdditional(CompoundTag t,HolderLookup.Provider r) {
        super.saveAdditional(t,r);
        t.put("Tank",tank.writeToNBT(r,new CompoundTag()));
        t.putInt("Debt",debt);
        t.putLong("Dose",lastDose);
    }
    protected void loadAdditional(CompoundTag t,HolderLookup.Provider r) {
        super.loadAdditional(t,r);
        tank.readFromNBT(r,t.getCompound("Tank"));
        debt=t.getInt("Debt");
        if (t.contains("Dose")) lastDose=t.getLong("Dose");
    }
}