package com.example.examplemod.personnel;

import com.example.examplemod.quarry.QuarryRocks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** One row per product. Alternatives share a weighted progress counter. */
final class GrowthDelivery {
    static ListTag targets(ServerLevel level,UUID city,CompoundTag site) {
        var rows=new ListTag();
        var rules=GrowthRules.rules;
        int minutes=rules.minutes();
        String product=site.getString("product");
        switch(site.getString("kind")){
            case "AGROLAB" -> rules.crops().forEach((item,weight)->{
                if(BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(item)))
                    row(rows,item,rules.harvestPoints(),weight);
            });
            case "QUARRY" -> {
                var rates=QuarryRocks.developmentRates(level,city);
                int units=1;
                for(int rate:rates.values()){
                    int gcd=java.math.BigInteger.valueOf(units).gcd(java.math.BigInteger.valueOf(rate)).intValue();
                    if((long)units/gcd*rate>Integer.MAX_VALUE/minutes){units=120000;break;}
                    units=units/gcd*rate;
                }
                for(var entry:rates.entrySet())row(rows,entry.getKey(),minutes*units,Math.max(1,Math.round((float)units/entry.getValue())));
            }
            case "POULTRY" -> {
                row(rows,"minecraft:egg",8*minutes,0);
                row(rows,"minecraft:feather",2*minutes,0);
                row(rows,"minecraft:chicken",minutes,0);
            }
            case "BARN" -> {
                switch(product){
                    case "minecraft:beef" -> {row(rows,product,4*minutes,0);row(rows,"minecraft:leather",2*minutes,0);}
                    case "minecraft:mutton" -> {row(rows,product,2*minutes,0);row(rows,"minecraft:white_wool",4*minutes,0);}
                    case "minecraft:porkchop" -> row(rows,product,6*minutes,0);
                }
            }
            default -> row(rows,product,(int)Math.ceil(site.getDouble("rate")*minutes-1e-8),0);
        }
        return rows;
    }
    private static void row(ListTag rows,String id,int need,int weight){
        if(need<=0 || id.isBlank())return;
        var row=new CompoundTag();
        row.putString("item",id);
        row.putInt("need",need);
        row.putInt("weight",weight);
        if(id.equals("minecraft:white_wool"))row.putString("label","Любая шерсть");
        rows.add(row);
    }
    static int percent(CompoundTag order){
        var rows=order.getList("rows",10);
        long total=0,used=0;
        for(int i=0;i<rows.size();i++){
            var row=rows.getCompound(i);
            total+=row.getInt("need");used+=row.getInt("used");
            if(row.getInt("weight")>0)break;
        }
        return total==0?0:(int)(100*used/total);
    }
    static int[] available(Container stock,CityResearch.Project research){
        int[] counts=new int[stock.getContainerSize()];
        for(int i=0;i<counts.length;i++)counts[i]=stock.getItem(i).getCount();
        if(research!=null)for(int r=0;r<research.used.length;r++){
            var ingredient=research.recipe.materials().get(r);
            int reserve=ingredient.count()-research.used[r];
            for(int i=0;i<counts.length && reserve>0;i++){
                if(!ingredient.matches(stock.getItem(i)))continue;
                int take=Math.min(reserve,counts[i]);
                counts[i]-=take;reserve-=take;
            }
        }
        return counts;
    }
    private static boolean matches(ItemStack stack,CompoundTag row){
        return row.contains("label")?stack.is(net.minecraft.tags.ItemTags.WOOL):
                stack.is(BuiltInRegistries.ITEM.get(ResourceLocation.parse(row.getString("item"))));
    }
    static boolean supply(CompoundTag order,Container stock,CityResearch.Project research,boolean commit){
        var rows=order.getList("rows",10);
        var counts=available(stock,research);
        int shared=rows.getCompound(0).getInt("used");
        boolean changed=false;
        for(int r=0;r<rows.size();r++){
            var row=rows.getCompound(r);
            int weight=row.getInt("weight"),need=row.getInt("need");
            int used=weight>0?shared:row.getInt("used");
            int unit=Math.max(1,weight),available=0;
            for(int i=counts.length-1;i>=0;i--){
                if(counts[i]==0 || !matches(stock.getItem(i),row))continue;
                available+=counts[i];
                if(!commit || used>=need)continue;
                int take=(int)Math.min(counts[i],((long)need-used+unit-1)/unit);
                counts[i]-=take;
                int removed=stock.removeItem(i,take).getCount();
                used=(int)Math.min(need,used+(long)removed*unit);
                changed|=removed>0;
            }
            if(weight>0)shared=used;
            if(commit)row.putInt("used",used);
            else {
                row.putInt("items",available);
                row.putInt("stock",(int)Math.min(need,(long)available*unit));
            }
        }
        if(commit && rows.getCompound(0).getInt("weight")>0)
            for(var entry:rows)((CompoundTag)entry).putInt("used",shared);
        if(changed)stock.setChanged();
        return changed;
    }
}
