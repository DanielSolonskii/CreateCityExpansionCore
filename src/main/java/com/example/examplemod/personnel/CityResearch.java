package com.example.examplemod.personnel;

import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.example.examplemod.network.BlueprintAccessNetwork;
import com.google.gson.JsonParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid=Personnel.ID)
public final class CityResearch extends SavedData {
    static final class Project {
        final ResearchCatalog.Recipe recipe;
        final int[] used;
        int elapsed,spent;
        final net.minecraft.world.item.Item[] items;
        final int total;
        boolean active;
        Project(ResearchCatalog.Recipe recipe){this.recipe=recipe;used=new int[recipe.materials().size()];total=recipe.units();
            items=recipe.materials().stream().map(ResearchCatalog.Ingredient::type).toArray(net.minecraft.world.item.Item[]::new);}
        int stock(Container storage,int row){
            if(storage==null)return 0;
            var material=recipe.materials().get(row);
            if(material.tag()==null)return storage.countItem(items[row]);
            int count=0;
            for(int i=0;i<storage.getContainerSize();i++)if(material.matches(storage.getItem(i)))count+=storage.getItem(i).getCount();
            return count;
        }
        int availableSlot(Container storage,int row){
            if(storage!=null && used[row]<recipe.materials().get(row).count())
                for(int slot=storage.getContainerSize()-1;slot>=0;slot--)
                    if(recipe.materials().get(row).matches(storage.getItem(slot)))return slot;
            return -1;
        }
        Workplace workplace;

        private int ticksCoveredBy(int units){
            int last=(int)(((long)units*recipe.ticks()+total-1)/total);
            // If multiple items fall due on this tick, all of them must be present.
            return (long)last*total/recipe.ticks()>units ? last-1 : last;
        }

        void writeTimes(CompoundTag view,Container storage){
            int funded=spent;
            for(int i=0;i<used.length;i++)
                funded+=Math.min(recipe.materials().get(i).count()-used[i],stock(storage,i));
            int remaining=recipe.ticks()-elapsed;
            int covered=funded==spent?0:Math.max(0,ticksCoveredBy(funded)-elapsed);
            view.putString("remainingTime",formatTime(remaining));
            view.putString("supplyTime",formatTime(covered));
        }

        private static String formatTime(int ticks){
            long seconds=(ticks+19L)/20;
            return seconds/60+":"+(seconds%60<10?"0":"")+seconds%60;
        }

        boolean advance(Container storage, long ticks){
            if(!active || storage==null || ticks<=0)return false;
            int target=elapsed+(int)Math.min(ticks,recipe.ticks()-elapsed);
            int due=(int)((long)target*total/recipe.ticks());
            int before=spent;
            boolean supplyLeft=false;
            for(int slot=storage.getContainerSize()-1;slot>=0;slot--){
                var stack=storage.getItem(slot);
                if(stack.isEmpty())continue;
                for(int row=0;row<items.length;row++){
                    int missing=recipe.materials().get(row).count()-used[row];
                    if(!recipe.materials().get(row).matches(stack) || missing<=0)continue;
                    int available=Math.min(missing,stack.getCount());
                    int amount=Math.min(due-spent,available);
                    if(amount>0){
                        storage.removeItem(slot,amount);
                        used[row]+=amount;
                        spent+=amount;
                    }
                    if(available>amount)supplyLeft=true;
                    break;
                }
                if(supplyLeft)break;
            }
            if(!supplyLeft && spent==before)return false;
            if(!supplyLeft){
                // Stop on the tick of the last available item, including fractional intervals.
                target=Math.min(target,ticksCoveredBy(spent));
            }
            elapsed=Math.max(elapsed,target);
            return true;
        }

        CompoundTag save(){
            var t=new CompoundTag();
            t.putString("recipe",ResearchCatalog.JSON.toJson(recipe));t.putIntArray("used",used);
            if(workplace!=null)t.put("workplace",workplace.save());
            t.putInt("elapsed",elapsed);t.putBoolean("active",active);return t;
        }
        static Project load(CompoundTag t){
            var snapshot = JsonParser.parseString(t.getString("recipe")).getAsJsonObject();
            for (var entry : snapshot.getAsJsonArray("materials")) {
                var material = entry.getAsJsonObject();
                if (material.has("item") && !material.get("item").isJsonNull()
                        && material.get("item").getAsString().equals("createcityexpansioncore:steel_plate")) {
                    material.addProperty("item", "tfmg:heavy_plate");
                }
            }
            var p = new Project(ResearchCatalog.JSON.fromJson(snapshot, ResearchCatalog.Recipe.class));
            int[] used=t.getIntArray("used");
            System.arraycopy(used,0,p.used,0,p.used.length);
            if(t.contains("workplace"))p.workplace=Workplace.load(t.getCompound("workplace"));
            p.spent=Arrays.stream(used).sum();p.elapsed=t.getInt("elapsed");p.active=t.getBoolean("active");return p;
        }
    }
    record Workplace(String dimension,BlockPos computer,BlockPos cabinet,BlockPos bench,UUID owner){
        CompoundTag save(){
            var t=new CompoundTag();t.putString("dim",dimension);t.putLong("pc",computer.asLong());
            t.putLong("cab",cabinet.asLong());t.putLong("bench",bench.asLong());t.putUUID("npc",owner);return t;
        }
        static Workplace load(CompoundTag t){
            return new Workplace(t.getString("dim"),BlockPos.of(t.getLong("pc")),
                BlockPos.of(t.getLong("cab")),BlockPos.of(t.getLong("bench")),t.getUUID("npc"));
        }
    }
    // The block entity and the city scheduler use the same stacks, even across chunk unloads.
    final Map<String,SimpleContainer> cabinets=new HashMap<>();
    static String key(ServerLevel level,BlockPos pos){return level.dimension().location()+"/"+pos.asLong();}
    private long savedAt;
    private final Map<UUID,Map<String,Project>> cities=new HashMap<>();
    public static CityResearch get(ServerLevel level){
        return level.getServer().overworld().getDataStorage().computeIfAbsent(new Factory<>(CityResearch::new,CityResearch::load,null),"ccec_research");
    }
    Map<String,Project> projects(City city){return cities.getOrDefault(city.getId(),Map.of());}
    Project active(City city,String profession){
        for(var project:projects(city).values())if(project.active && project.recipe.profession().equals(profession))return project;
        return null;
    }
    void toggle(City city,String id,String profession){
        var p=projects(city).get(id);
        var recipe=p==null?ResearchCatalog.recipes.get(id):p.recipe;
        if(recipe==null || !recipe.profession().equals(profession) || city.getUnlockedBlueprintTier(recipe.structure())!=recipe.tier()-1)return;
        if(p==null){
            if(city.getLevel()<recipe.requiredCityLevel())return;
            p=new Project(recipe);
            cities.computeIfAbsent(city.getId(),ignored->new HashMap<>()).put(id,p);
        }
        boolean start=!p.active;
        var previous=active(city,profession);
        if(previous!=null)previous.active=false;
        p.active=start;setDirty();
    }
    static CompoundTag panel(ServerLevel level,CabinetPlate cabinet){
        var result=new CompoundTag();
        var owner=StaffComputers.get(level).cabinetOwner(level,cabinet.getBlockPos());
        if(owner==null || !(level.getEntity(owner) instanceof StaffNpc npc))return result;
        var info=npc.settings();
        if(!info.hasUUID("city"))return result;
        var city=CityManager.get(level.getServer().overworld()).getCity(info.getUUID("city"));
        if(city==null)return result;
        var project=get(level).active(city,info.getString("profession"));
        if(project==null)return result;
        project.writeTimes(result,cabinet);
        result.putString("title",project.recipe.displayTitle()+" "+project.recipe.structure().tierFromLevel(project.recipe.tier()).name());
        var rows=new ListTag();
        for(int i=0;i<project.used.length;i++){
            var ingredient=project.recipe.materials().get(i);
            var row=new CompoundTag();row.putString("item",ingredient.item());
            if(ingredient.tag()!=null)row.putString("label",ingredient.labelKey());
            row.putInt("need",ingredient.count());row.putInt("used",project.used[i]);row.putInt("stock",project.stock(cabinet,i));rows.add(row);
        }
        result.put("rows",rows);return result;
    }
    private void work(ServerLevel level,City city,String profession,Container cabinet,long ticks){
        var project=active(city,profession);
        if(project==null)return;
        var recipe=project.recipe;
        int limit=city.getUnlockedBlueprintTier(recipe.structure());
        if(limit>=recipe.tier()){clearOpened(city,recipe.structure());return;}
        if(limit!=recipe.tier()-1 || !project.advance(cabinet,ticks))return;
        setDirty();
        if(project.spent==project.total){
            CityManager.get(level.getServer().overworld()).unlockBlueprintTier(city.getId(),recipe.structure(),recipe.structure().tierFromLevel(recipe.tier()));
            clearOpened(city,recipe.structure());
            BlueprintAccessNetwork.syncCity(level.getServer(),city);
        }
    }
    void run(MinecraftServer server,long ticks){
        var manager=CityManager.get(server.overworld());
        for(var entry:cities.entrySet()){
            var city=manager.getCity(entry.getKey());
            if(city==null)continue;
            for(var p:List.copyOf(entry.getValue().values())){
                var station=p.workplace;
                if(!p.active || station==null)continue;
                var dimension=ResourceKey.create(Registries.DIMENSION,
                        ResourceLocation.parse(station.dimension()));
                var level=server.getLevel(dimension);
                if(level==null)continue;
                var claims=StaffComputers.get(level);
                if(!station.owner().equals(claims.cabinetOwner(level,station.cabinet()))
                        || !station.owner().equals(claims.computerOwner(level,station.computer())))continue;
                var stock=cabinets.get(key(level,station.cabinet()));
                if(stock==null)continue;
                if(level.hasChunkAt(station.bench()) && !level.getBlockState(station.bench()).is(
                        BuiltInRegistries.BLOCK.get(ResourceLocation.parse(p.recipe.workstation())))
                    || level.hasChunkAt(station.computer()) && !level.getBlockState(station.computer()).is(StaffWorkBlocks.COMPUTER.get())
                    || level.hasChunkAt(station.cabinet()) && !SampleCabinet.complete(level,station.cabinet())){
                    p.workplace=null;setDirty();continue;
                }
                int before=p.spent;
                work(level,city,p.recipe.profession(),stock,ticks);
                if(before!=p.spent && level.hasChunkAt(station.cabinet()) && level.getBlockEntity(station.cabinet()) instanceof CabinetPlate cabinet)
                    cabinet.setChanged();
            }
        }
    }

    @SubscribeEvent
    public static void started(ServerStartedEvent event){
        var server=event.getServer();
        get(server.overworld()).resumeOffline(server,System.currentTimeMillis());
    }
    void resumeOffline(MinecraftServer server,long now){
        if(savedAt>0 && now>savedAt)run(server,(now-savedAt)/50);
        savedAt=0;
        setDirty();
    }
    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event){
        get(event.getServer().overworld()).run(event.getServer(),1);
    }
    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event){
        get(event.getServer().overworld()).setDirty();
    }
    public void clearOpened(City city,Structure structure){
        var map=cities.get(city.getId());
        if(map!=null && map.values().removeIf(p->p.recipe.structure()==structure && p.recipe.tier()<=city.getUnlockedBlueprintTier(structure)))setDirty();
    }
    @Override public CompoundTag save(CompoundTag t,HolderLookup.Provider registries){
        var stores=new CompoundTag();
        cabinets.forEach((key,stock)->stores.put(key,ContainerHelper.saveAllItems(new CompoundTag(),stock.getItems(),registries)));
        t.put("cabinets",stores);t.putLong("savedAt",System.currentTimeMillis());
        cities.forEach((city,map)->{var rows=new CompoundTag();map.forEach((id,p)->rows.put(id,p.save()));t.put(city.toString(),rows);});return t;
    }
    static CityResearch load(CompoundTag t,HolderLookup.Provider registries){
        var data=new CityResearch();
        data.savedAt=t.getLong("savedAt");
        var stores=t.getCompound("cabinets");
        for(String key:stores.getAllKeys()){
            var stock=new SimpleContainer(54);
            ContainerHelper.loadAllItems(stores.getCompound(key),stock.getItems(),registries);
            data.cabinets.put(key,stock);
        }
        for(String city:t.getAllKeys()){
            if(city.equals("cabinets") || city.equals("savedAt"))continue;
            var map=new HashMap<String,Project>();var rows=t.getCompound(city);
            for(String id:rows.getAllKeys())map.put(id,Project.load(rows.getCompound(id)));
            data.cities.put(UUID.fromString(city),map);
        }
        return data;
    }
}
