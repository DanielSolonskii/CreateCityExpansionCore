package com.example.examplemod.personnel;

import com.google.gson.*;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import java.util.*;

@EventBusSubscriber(modid=Personnel.ID)
public final class GrowthRules extends SimpleJsonResourceReloadListener {
    record Rules(List<Integer> plots,int minutes,List<Integer> programs,List<Integer> advanced,
                 int harvestPoints,Map<String,Integer> crops,List<Structure> types) {}
    static Rules rules;
    public static int plots(int level) {
        return (rules==null?List.of(25,49,100):rules.plots()).get(Math.clamp(level,1,3)-1);
    }
    GrowthRules(){super(new Gson(),"city_development");}
    @SubscribeEvent public static void reload(AddReloadListenerEvent event){event.addListener(new GrowthRules());}
    @Override protected void apply(Map<ResourceLocation,JsonElement> data,ResourceManager manager,ProfilerFiller profiler){
        var r=new Gson().fromJson(data.get(ResourceLocation.fromNamespaceAndPath(Personnel.ID,"rules")),Rules.class);
        if(r==null || r.plots.size()!=3 || r.programs.size()!=2 || r.advanced.size()!=2
                || r.minutes<1 || r.minutes>10080 || r.harvestPoints<1 || r.crops.isEmpty()
                || r.types.contains(null) || new HashSet<>(r.types).size()!=r.types.size())
            throw new IllegalArgumentException("Invalid city development rules");
        for(int i=0;i<2;i++)if(r.plots.get(i)<1 || r.plots.get(i)>r.plots.get(i+1)
                || r.programs.get(i)<1 || r.programs.get(i)>r.types.size()
                || r.advanced.get(i)<0 || r.advanced.get(i)>r.programs.get(i))
            throw new IllegalArgumentException("Invalid city level "+(i+1));
        r.crops.forEach((id,w)->{if(w<1 || ResourceLocation.tryParse(id)==null)throw new IllegalArgumentException(id);});
        rules=r;
    }
}
