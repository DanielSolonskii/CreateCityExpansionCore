package com.example.examplemod.livestock;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.MineBlueprints;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

public final class FishPlan {
    public static final String FILE="data/createcityexpansioncore/blueprints/fishery/tier_1.snbt";
    public static final String BARN_FILE=FILE.replace("fishery","barn");
    private static volatile FishPlan yard;
    public static FishPlan barn(){return yard==null?BarnPlan.DEFAULT:yard;}
    public static void overrideBarn(FishPlan v){yard=v;}
    private static class BarnPlan {static final FishPlan DEFAULT=BuiltIn.read(BARN_FILE);}
    public static final String COOP_FILE=FILE.replace("fishery","poultry");
    private static volatile FishPlan coop;
    public static FishPlan poultry(){return coop==null?Coop.DEFAULT:coop;}
    public static void overrideCoop(FishPlan v){coop=v;}
    private static class Coop {static final FishPlan DEFAULT=BuiltIn.read(COOP_FILE);}
    private static class OriginalCoop {
        static final FishPlan VALUE=BuiltIn.read(COOP_FILE.replace("tier_1.snbt","original.snbt"));
    }
    static boolean originalAvailable(){return coop==null;}
    static FishPlan originalCoop(){return OriginalCoop.VALUE;}

    static final BlockPos INPUT=new BlockPos(-1,1,0), OUTPUT=new BlockPos(1,1,0), LIVE=new BlockPos(-3,0,0);
    final BlockPos input, output;
    private FishPlan lowPorts;
    public final Plan plan;
    final BlockPos tank,drive;
    final List<BlockPos> nozzles=new ArrayList<>();
    final List<BlockPos> screens=new ArrayList<>(), surface=new ArrayList<>();
    private static volatile FishPlan custom;

    public FishPlan(Map<BlockPos,BlockState> cells) {
        boolean barn=cells.getOrDefault(BlockPos.ZERO,Blocks.AIR.defaultBlockState()).is(Fishery.BARN.get());
        boolean birds=cells.getOrDefault(BlockPos.ZERO,Blocks.AIR.defaultBlockState()).is(Fishery.COOP.get());
        boolean raised=cells.getOrDefault(INPUT,Blocks.AIR.defaultBlockState()).is(CreateCityExpansionCore.MINE_GATEWAY.get());
        input=raised?INPUT:INPUT.below();
        output=raised?OUTPUT:OUTPUT.below();
        for(var p:birds || barn?List.of(input,output,BlockPos.ZERO):List.of(input,output,LIVE,BlockPos.ZERO)) {
            var expected=p.equals(LIVE)?Fishery.HATCH.get():p.equals(BlockPos.ZERO)?(barn?Fishery.BARN.get():birds?Fishery.COOP.get():Fishery.CONTROLLER.get()):
                    CreateCityExpansionCore.MINE_GATEWAY.get();
            if(!cells.containsKey(p)||!cells.get(p).is(expected))
                throw new IllegalArgumentException("Рыбная ферма: проверьте шлюзы, отсадник и контроллер "+p);
        }
        var tanks=new ArrayList<BlockPos>();
        var shafts=new ArrayList<BlockPos>();
        cells.forEach((p,s)->{
            if(s.is(CreateCityExpansionCore.TECHNICAL_SCREEN.get())) screens.add(p);
            if (s.getBlock() instanceof com.simibubi.create.content.fluids.pipes.FluidPipeBlock
                    && cells.containsKey(p.below()) && cells.get(p.below()).is(Blocks.WATER)) nozzles.add(p);
            if(s.is(Blocks.WATER) && !cells.containsKey(p.above())) surface.add(p);
            if(s.getBlock() instanceof com.simibubi.create.content.fluids.tank.FluidTankBlock &&
                    (!cells.containsKey(p.below()) || !cells.get(p.below()).is(s.getBlock()))) tanks.add(p);
            if(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString().equals("create:shaft")) shafts.add(p);
        });
        if(tanks.isEmpty() || shafts.isEmpty() || screens.size()<2 || !barn && !birds && surface.size()<8)
            throw new IllegalArgumentException("Нужны бак, вал, два экрана и бассейны");
        tank=Collections.min(tanks,Comparator.comparingLong(BlockPos::asLong));
        for(var p:tanks) if(p.getY()!=tank.getY() || Math.abs(p.getX()-tank.getX())>2 || Math.abs(p.getZ()-tank.getZ())>2)
            throw new IllegalArgumentException("Требуется один общий бак");
        drive=Collections.max(shafts,Comparator.<BlockPos>comparingInt(BlockPos::getZ).thenComparingInt(BlockPos::getX));
        surface.sort(Comparator.comparingLong(BlockPos::asLong));
        plan=new Plan(barn?Structure.BARN:birds?Structure.POULTRY:Structure.FISHERY,Tier.I,BlockPos.ZERO,cells.entrySet().stream()
                .map(e->new Part(e.getKey(),e.getValue(),Tier.I)).toList());
    }
    FishPlan withPortHeight(boolean low) {
        return low && lowPorts!=null ? lowPorts : this;
    }

    private static class BuiltIn {
        static final FishPlan VALUE=read(FILE);
        static FishPlan read(String file) {
            try(var in=FishPlan.class.getClassLoader().getResourceAsStream(file)) {
                var cells=MineBlueprints.decode(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
                var current=new FishPlan(cells);
                if (current.input.equals(INPUT)) {
                    // Previous built-in facades had both ports and their displays one block lower.
                    var legacy=new HashMap<>(cells);
                    for (var port:List.of(INPUT,OUTPUT)) {
                        legacy.put(port.below(),cells.get(port));
                        legacy.put(port,cells.get(port.above()));
                        legacy.remove(port.above());
                    }
                    if (!file.equals(COOP_FILE)) {
                        legacy.remove(BlockPos.ZERO.above());
                        legacy.remove(BlockPos.ZERO.above(2));
                    }
                    current.lowPorts=new FishPlan(legacy);
                }
                return current;
            } catch(Exception e) { throw new IllegalStateException(file,e); }
        }
    }
    public static FishPlan current(){ return custom==null?BuiltIn.VALUE:custom; }
    public static void override(FishPlan value){ custom=value; }
}
