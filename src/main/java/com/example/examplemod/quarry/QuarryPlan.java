package com.example.examplemod.quarry;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.MineBlueprints;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import java.nio.charset.StandardCharsets;
import net.minecraft.core.Direction;
import com.simibubi.create.content.kinetics.gantry.GantryShaftBlock;
import com.simibubi.create.content.contraptions.gantry.GantryCarriageBlock;
import java.util.*;
import com.simibubi.create.content.kinetics.belt.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class QuarryPlan {
    public static final String FILE="data/createcityexpansioncore/blueprints/quarry/tier_1.snbt";
    private static volatile QuarryPlan override;
    public final Plan plan;
    final BlockPos port,gateway,bridge,lift;
    final int liftLength;
    final Direction liftOutput;
    final List<BlockPos> screens, fans, exhausts;
    final Map<BlockPos,BlockState> moving;
    private static class BuiltIn {
        static final QuarryPlan INSTANCE=read(FILE);
        static QuarryPlan read(String path){
            try(var in=QuarryPlan.class.getClassLoader().getResourceAsStream(path)){
                return new QuarryPlan(MineBlueprints.decode(new String(Objects.requireNonNull(in).readAllBytes(),StandardCharsets.UTF_8)));
            }catch(Exception e){throw new IllegalStateException(path,e);}
        }
    }
    private static class Original {
        static final QuarryPlan INSTANCE=BuiltIn.read(FILE.replace("tier_1.snbt","original.snbt"));
    }
    static QuarryPlan forAssembly(net.minecraft.server.level.ServerLevel level,BlockPos origin,Direction facing){
        var plan=current();
        if(override!=null)return plan;
        var cap=plan.plan.worldPosition(new BlockPos(-4,1,10),origin,facing);
        if(level.hasChunkAt(cap) && com.example.examplemod.multiblock.BlueprintMaterials.matches(
                net.minecraft.world.level.block.Blocks.CUT_COPPER_SLAB.defaultBlockState(),level.getBlockState(cap)))
            return Original.INSTANCE;
        return plan;
    }
    public static QuarryPlan current(){return override==null?BuiltIn.INSTANCE:override;}
    public static void override(QuarryPlan value){override=value;}
    public QuarryPlan(Map<BlockPos,BlockState> cells){
        var control=cells.get(BlockPos.ZERO);
        if(control==null || !control.is(Quarry.CONTROLLER.get()) || control.getValue(QuarryController.WING))throw new IllegalArgumentException("Контроллер карьера должен быть якорем");
        port=single(cells,CreateCityExpansionCore.MINE_POWER_PORT.get());
        gateway=single(cells,CreateCityExpansionCore.MINE_GATEWAY.get());
        var drive=single(cells,createBlock("gearbox"));
        bridge=drive.above();
        screens=positions(cells,CreateCityExpansionCore.TECHNICAL_SCREEN.get());
        if(screens.stream().noneMatch(p->p.distManhattan(port)==1))throw new IllegalArgumentException("Нужен экран у энергопорта");
        fans=positions(cells,createBlock("encased_fan"));
        // Only exposed upward outlets belonging to a nearby fan are exhausts.
        exhausts=positions(cells,createBlock("fluid_pipe")).stream()
                .filter(p->cells.get(p).getValue(BlockStateProperties.UP))
                .filter(p->!cells.containsKey(p.above()) || cells.get(p.above()).isAir())
                .filter(p->fans.stream().anyMatch(f->p.getY()>f.getY() && p.distManhattan(f)<=3))
                .toList();
        var lifts=positions(cells,createBlock("belt")).stream().sorted(Comparator.comparingInt(BlockPos::getY)).toList();
        if(lifts.size()<2)throw new IllegalArgumentException("Нужен вертикальный полочный ремень");
        lift=lifts.getFirst();
        liftLength=lifts.size();
        var top=lifts.getLast();
        var output=gateway.subtract(top);
        if(output.getY()!=0 || top.distManhattan(gateway)!=1)throw new IllegalArgumentException("Шлюз должен примыкать к верхнему валу ремня");
        liftOutput=Direction.fromDelta(output.getX(),0,output.getZ());
        for(int i=0;i<liftLength;i++){
            var state=cells.get(lifts.get(i));
            var face=state.getValue(BeltBlock.HORIZONTAL_FACING);
            var expected=i==0?BeltPart.START:i==liftLength-1?BeltPart.END:BeltPart.MIDDLE;
            if(face.getAxisDirection()==Direction.AxisDirection.NEGATIVE && expected!=BeltPart.MIDDLE)
                expected=expected==BeltPart.END?BeltPart.START:BeltPart.END;
            if(!lift.above(i).equals(lifts.get(i)) || state.getValue(BeltBlock.SLOPE)!=BeltSlope.VERTICAL
                    || face!=cells.get(lift).getValue(BeltBlock.HORIZONTAL_FACING) || face.getAxis()!=liftOutput.getAxis()
                    || state.getValue(BeltBlock.PART)!=expected)throw new IllegalArgumentException("Проверьте концы и направление полочного ремня");
        }
        var parts=new TreeMap<>(cells);
        var wing=QuarryController.other(control,BlockPos.ZERO);
        var extension=control.setValue(QuarryController.WING,true);
        if(parts.containsKey(wing) && !parts.get(wing).isAir() && parts.get(wing)!=extension)
            throw new IllegalArgumentException("Занята правая половина пульта карьера");
        parts.put(wing,extension);
        var movingParts=new LinkedHashMap<BlockPos,BlockState>();
        for(int x=0;x<=8;x++){
            var pos=bridge.offset(x,1,0);
            var state=cells.get(pos);
            boolean valid=x==0 || x==8 ? carriage(state,Direction.UP,Direction.Axis.Z)
                    : state!=null && state.getBlock() instanceof GantryShaftBlock
                    && state.getValue(GantryShaftBlock.FACING).getAxis()==Direction.Axis.X;
            requireMount(movingParts,pos,state,valid);
        }
        var saddle=bridge.offset(4,0,0);
        requireMount(movingParts,saddle,cells.get(saddle),carriage(cells.get(saddle),Direction.DOWN,Direction.Axis.X));
        for(int depth=1;depth<=6;depth++){
            var pos=saddle.below(depth);
            var state=cells.get(pos);
            requireMount(movingParts,pos,state,state!=null && (depth==6?state.is(Quarry.CUTTER.get()):isVerticalRod(state)));
        }
        moving=Map.copyOf(movingParts);
        for(int y=-6;y<=1;y++)for(int x=y==1?0:1;x<=(y==1?8:7);x++)for(int z=-2;z<=2;z++){
            var pos=bridge.offset(x,y,z);
            if(moving.containsKey(pos))continue;
            if(parts.containsKey(pos) && !parts.get(pos).isAir())throw new IllegalArgumentException("Зона движения моста занята: "+pos);
            parts.put(pos,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        }
        plan=new Plan(Structure.QUARRY,Tier.I,BlockPos.ZERO,parts.entrySet().stream().map(e->new Part(e.getKey(),e.getValue(),Tier.I)).toList());
    }
    static Block createBlock(String path){
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create",path));
    }
    static boolean isVerticalRod(BlockState state){
        return state.is(createBlock("piston_extension_pole")) && state.getValue(BlockStateProperties.FACING).getAxis().isVertical();
    }

    private static boolean carriage(BlockState state,Direction facing,Direction.Axis axis){
        return state!=null && state.getBlock() instanceof GantryCarriageBlock
                && state.getValue(GantryCarriageBlock.FACING)==facing
                && GantryCarriageBlock.getValidGantryShaftAxis(state)==axis;
    }
    private static void requireMount(Map<BlockPos,BlockState> parts,BlockPos pos,BlockState state,boolean valid){
        if(!valid)throw new IllegalArgumentException("Проверьте деталь подвижного моста и её ориентацию: "+pos);
        parts.put(pos,state);
    }
    private static List<BlockPos> positions(Map<BlockPos,BlockState> cells,Block block){
        return cells.entrySet().stream().filter(e->e.getValue().is(block)).map(Map.Entry::getKey).toList();
    }
    private static BlockPos single(Map<BlockPos,BlockState> cells,Block block){
        var list=positions(cells,block);if(list.size()!=1)throw new IllegalArgumentException("Ожидался один "+block);return list.getFirst();
    }
}
