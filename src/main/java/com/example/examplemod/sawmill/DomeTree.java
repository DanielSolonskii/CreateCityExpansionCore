package com.example.examplemod.sawmill;

import com.example.examplemod.multiblock.BlueprintCatalog.Plan;
import net.minecraft.core.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

public final class DomeTree {
    private record Bed(Plan plan,BlockPos root,Set<BlockPos> interior){}
    // Keep one entry per tier so neighboring domes do not rebuild each other's canopy bounds.
    private static final java.util.concurrent.atomic.AtomicReferenceArray<Bed> cached =
            new java.util.concurrent.atomic.AtomicReferenceArray<>(3);
    private DomeTree(){}
    public static boolean example(BlockState state){return state.is(BlockTags.LOGS)||state.is(BlockTags.LEAVES);}
    private static Bed bed(Plan plan){
        var bed=cached.get(plan.tier().ordinal());
        if(bed!=null && bed.plan==plan)return bed;
        var soil=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("farmersdelight:rich_soil"));
        var footprint=plan.parts().stream().filter(p->p.block()==soil && p.addedIn().level()==1).map(p->p.position()).toList();
        if(footprint.isEmpty())return null;
        var root=BlockPos.containing(footprint.stream().mapToInt(BlockPos::getX).average().orElseThrow()+.5,
                footprint.stream().mapToInt(BlockPos::getY).min().orElseThrow()+1,
                footprint.stream().mapToInt(BlockPos::getZ).average().orElseThrow()+.5);
        // Interior spans follow the stepped cross-section at each height. This
        // also preserves timber that builders use outside the growing chamber.
        var rows=new HashMap<BlockPos,IntSummaryStatistics>();
        for(var part:plan.parts()){
            var pos=part.position();
            if(pos.getY()<root.getY() || example(part.state()) || part.state().isAir())continue;
            rows.computeIfAbsent(new BlockPos(0,pos.getY(),pos.getZ()),k->new IntSummaryStatistics()).accept(pos.getX());
        }
        var interior=new HashSet<BlockPos>();
        rows.forEach((row,span)->{
            for(int x=span.getMin()+1;x<span.getMax();x++)interior.add(row.offset(x,0,0));
        });
        bed=new Bed(plan,root,Set.copyOf(interior));
        cached.set(plan.tier().ordinal(),bed);
        return bed;
    }
    public static boolean examplePart(Plan plan,com.example.examplemod.multiblock.BlueprintCatalog.Part part){
        if(!example(part.state()))return false;
        var bed=bed(plan);
        return bed!=null && bed.interior.contains(part.position());
    }
    public static boolean ready(Level level,Plan plan,BlockPos controller,Direction facing){
        var bed=bed(plan);
        if(bed==null)return false;
        var root=plan.worldPosition(bed.root,controller,facing);
        if(!level.hasChunkAt(root)||!level.getBlockState(root).is(BlockTags.LOGS))return false;
        var logs=new ArrayDeque<BlockPos>();
        var leaves=new ArrayDeque<BlockPos>();
        var seen=new HashSet<BlockPos>();
        logs.add(bed.root);seen.add(bed.root);
        int wood=0,foliage=0;
        while(!logs.isEmpty()||!leaves.isEmpty()){
            boolean trunk=!logs.isEmpty();
            var pos=trunk?logs.remove():leaves.remove();
            if(trunk)wood++;else foliage++;
            if(wood>=3 && foliage>=5)return true;
            for(var side:Direction.values()){
                var next=pos.relative(side);
                if(!bed.interior.contains(next)||!seen.add(next))continue;
                var worldPos=plan.worldPosition(next,controller,facing);
                if(!level.hasChunkAt(worldPos))continue;
                var state=level.getBlockState(worldPos);
                if(trunk && state.is(BlockTags.LOGS))logs.add(next);
                else if(state.is(BlockTags.LEAVES))leaves.add(next);
            }
        }
        return false;
    }
}
