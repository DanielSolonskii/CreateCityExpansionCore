package com.example.examplemod.personnel;

import com.google.gson.*;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import java.util.*;

@EventBusSubscriber(modid=Personnel.ID)
final class ResearchCatalog extends SimpleJsonResourceReloadListener {
    static final Gson JSON=new Gson();
    static Map<String,Recipe> recipes=Map.of();
    record Ingredient(String item,int count,String tag) {
        String labelKey(){return tag==null?"":"tag.item."+tag.replace(':','.').replace('/','.');}
        boolean matches(net.minecraft.world.item.ItemStack stack){
            return tag==null ? stack.is(type()) : stack.is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,ResourceLocation.parse(tag)));
        }
        net.minecraft.world.item.Item type(){return BuiltInRegistries.ITEM.get(ResourceLocation.parse(item));}
    }
    record Recipe(String profession,Structure structure,int tier,String title,String description,String workstation,int ticks,List<Ingredient> materials,
                  @com.google.gson.annotations.SerializedName("required_city_level") int requiredCityLevel) {
        public int requiredCityLevel(){return Math.max(1,requiredCityLevel);}
        String displayTitle(){return structure==Structure.SAWMILL && "Лесопилка".equals(title)?"Биокупол":title;}
        int units(){return materials.stream().mapToInt(Ingredient::count).sum();}
        void validate(){
            if(profession==null || profession.isBlank() || structure==null || tier<1 || tier>structure.maxTier().level()
                    || workstation==null || !BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(workstation)) || title==null || title.isBlank() || description==null || materials==null || materials.isEmpty()
                    || materials.size()>64 || ticks<=0 || requiredCityLevel<0) throw new IllegalArgumentException("Invalid research definition");
            var ids=new HashSet<String>();
            long units=0;
            for(var row:materials){
                if(row.count<=0 || !ids.add(row.item) || !BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(row.item))
                        || row.type()==net.minecraft.world.item.Items.AIR) throw new IllegalArgumentException("Invalid research material: "+row);
                units+=row.count;
            }
            if(units>Integer.MAX_VALUE)throw new IllegalArgumentException("Research material count overflow");
        }
    }
    ResearchCatalog(){super(JSON,"staff_research");}
    @SubscribeEvent public static void reload(AddReloadListenerEvent event){event.addListener(new ResearchCatalog());}
    @Override protected void apply(Map<ResourceLocation,JsonElement> files,ResourceManager manager,ProfilerFiller profiler){
        var next=new TreeMap<String,Recipe>();
        var targets=new HashSet<String>();
        files.forEach((id,element)->{
            var recipe=JSON.fromJson(element,Recipe.class);
            recipe.validate();
            if(!targets.add(recipe.structure()+"/"+recipe.tier()))throw new IllegalArgumentException("Duplicate research target "+id);
            next.put(id.toString(),recipe);
        });
        recipes=Collections.unmodifiableMap(next);
    }
}
