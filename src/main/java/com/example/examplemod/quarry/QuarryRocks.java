package com.example.examplemod.quarry;

import com.google.gson.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import java.util.*;

@EventBusSubscriber(modid=Quarry.ID)
public final class QuarryRocks extends SimpleJsonResourceReloadListener {
    record Rock(String id,int rate,boolean sample){
        Item item(){return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));}
    }
    static List<Rock> rocks=List.of();
    QuarryRocks(){super(new Gson(),"quarry_rocks");}
    @SubscribeEvent public static void reload(AddReloadListenerEvent event){event.addListener(new QuarryRocks());}
    protected void apply(Map<ResourceLocation,JsonElement> resources,ResourceManager manager,ProfilerFiller profiler){
        var next=new LinkedHashMap<String,Rock>();
        for(var file:new TreeMap<>(resources).values())for(var element:file.getAsJsonArray()){
            var row=element.getAsJsonObject();
            String id=row.get("item").getAsString();
            var rock=new Rock(id,row.get("per_minute").getAsInt(),row.get("sample").getAsBoolean());
            if(!(rock.item() instanceof BlockItem) || rock.rate<1 || rock.rate>1200 || next.putIfAbsent(id,rock)!=null)
                throw new IllegalArgumentException("Invalid quarry rock: "+id);
        }
        rocks=List.copyOf(next.values());
    }
    public static Map<String,Integer> developmentRates(net.minecraft.server.level.ServerLevel level,UUID city){
        var rates=new LinkedHashMap<String,Integer>();
        for(var rock:rocks)if(!rock.sample() || QuarrySamples.get(level).knows(city,rock.id()))rates.put(rock.id(),rock.rate());
        return rates;
    }
    static Rock find(String id){for(var rock:rocks)if(rock.id.equals(id))return rock;return null;}
    static boolean contains(Item item){return find(BuiltInRegistries.ITEM.getKey(item).toString())!=null;}
}
