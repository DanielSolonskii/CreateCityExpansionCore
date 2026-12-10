package com.example.examplemod.quarry;

import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.BlueprintMaterials;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Only the 7 by 5 working bed accepts interchangeable rock. Never widen the wall palette. */
public final class QuarryFloor {
    private static final TagKey<Block> FLOOR=TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(Quarry.ID,"quarry_floor"));

    public static boolean cell(Plan plan, Part part){
        if(plan.structure()!=Structure.QUARRY)return false;
        var pos=part.position().subtract(plan.anchor());
        return pos.getY()==-7 && pos.getX()>=-7 && pos.getX()<=-1 && pos.getZ()>=3 && pos.getZ()<=7
                && !part.state().isAir();
    }

    public static boolean accepts(BlockState state){
        return state.is(FLOOR) && !state.isAir();
    }

    public static Map<List<Item>,Integer> materials(Plan plan,boolean additions){
        var counts=plan.materials(additions);
        if(plan.structure()!=Structure.QUARRY)return BlueprintMaterials.alternatives(counts);
        var rest=new LinkedHashMap<>(counts);
        int total=0;
        for(var part:plan.parts()){
            if(!cell(plan,part) || additions && part.addedIn()!=plan.tier())continue;
            rest.computeIfPresent(part.block().asItem(),(item,n)->n==1?null:n-1);
            total++;
        }
        var result=BlueprintMaterials.alternatives(rest);
        if(total>0){
            var choices=BuiltInRegistries.BLOCK.getTag(FLOOR).orElseThrow().stream()
                    .map(holder->holder.value().asItem()).filter(item->item!=Items.AIR).distinct().toList();
            if(!choices.isEmpty())result.merge(choices,total,Integer::sum);
        }
        return result;
    }
}
