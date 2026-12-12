package com.example.examplemod.climate;

import com.example.examplemod.city.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** World-owned climate decisions survive controller replacement and chunk unloads. */
public final class ClimateLedger extends SavedData {
    static final ResourceLocation WORLD = Level.OVERWORLD.location();
    static final TagKey<Biome> EXCLUDED = TagKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","climate_excluded"));
    final Map<UUID, Station> stations = new HashMap<>();
    final Map<CityPlot, ResourceLocation> committed = new HashMap<>();
    final ClimateSnow snow = new ClimateSnow();
    final Set<Long> queue = new LinkedHashSet<>();

    private int maxSeconds = ClimateRules.DEFAULT_MAX_SECONDS;

    int maxSeconds() {
        return maxSeconds;
    }

    void setMaxSeconds(int seconds) {
        if (seconds < 1) throw new IllegalArgumentException("Expected a positive duration");
        if (maxSeconds == seconds) return;
        maxSeconds = seconds;
        setDirty();
    }

    public static ClimateLedger get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(ClimateLedger::new, ClimateLedger::read), "ccec_climate_station");
    }

    static final class Station {
        BlockPos controller;
        ResourceLocation origin;
        int tier, distance, intensity;
        long remaining, duration;
        final Map<CityPlot, ResourceLocation> plan = new LinkedHashMap<>();
    }

    static ClimateRules.Category category(Holder<Biome> biome) {
        var settings = biome.value().getModifiedClimateSettings();
        return ClimateRules.categorize(settings.temperature(), settings.downfall());
    }

    static Map<ResourceLocation, Holder<Biome>> candidates(ServerLevel level) {
        Map<ResourceLocation, Holder<Biome>> result = new TreeMap<>();
        var source=level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
        level.registryAccess().registryOrThrow(Registries.BIOME).holders()
                .filter(holder->holder.is(net.minecraft.tags.BiomeTags.IS_OVERWORLD) || source.contains(holder))
                .filter(holder->!holder.is(EXCLUDED) && !holder.is(net.minecraft.tags.BiomeTags.IS_END) && !holder.is(net.minecraft.tags.BiomeTags.IS_NETHER))
                .forEach(holder->result.put(holder.key().location(),holder));
        return result;
    }

    public static Holder<Biome> productionBiome(ServerLevel level,BlockPos pos){
        if(level.dimension()==Level.OVERWORLD){
            var id=get(level).committed.get(CityPlot.at(WORLD,pos));
            if(id!=null){
                var target=level.registryAccess().registryOrThrow(Registries.BIOME).getHolder(ResourceKey.create(Registries.BIOME,id));
                if(target.isPresent())return target.get();
            }
        }
        return level.getBiome(pos);
    }

    String start(ServerLevel level, City city, Map<CityPlot,ResourceLocation> requested) {
        Station s = stations.get(city.getId());
        if (s == null || s.controller == null || !level.hasChunkAt(s.controller)
                || !(level.getBlockEntity(s.controller) instanceof ClimateMachine machine) || machine.inspect(level,city) == 0)
            return "Для запуска нужна собранная и загруженная станция";
        if (!s.plan.isEmpty()) return "У станции уже есть план";
        if (requested.isEmpty()) return "Выберите участки";
        var options = candidates(level);
        var original = options.get(s.origin);
        if (original == null) return "Исходный биом недоступен";
        var base = category(original);
        long weight = 0;
        int distance = 0;
        int intensity = 0;
        for (var entry : requested.entrySet()) {
            var target = options.get(entry.getValue());
            if (!city.hasClaim(entry.getKey()) || target == null || !entry.getKey().dimension().equals(WORLD)) return "Недоступный участок или биом";
            var climate = category(target);
            if (!ClimateRules.allowed(base,climate,s.tier)) return "Требуется более высокий тир станции";
            int plotWeight = ClimateRules.weight(base, climate);
            weight += plotWeight;
            intensity = Math.max(intensity, plotWeight - 1);
            distance = Math.max(distance,ClimateRules.distance(base,climate));
        }
        s.plan.putAll(requested);
        s.distance = distance;
        s.intensity = intensity;
        s.remaining = s.duration = ClimateRules.durationTicks(weight, maxSeconds);
        setDirty();
        return "План принят";
    }

    void finish(Station s) {
        committed.putAll(s.plan);
        for (var plot : s.plan.keySet()) {
            for (int x=plot.minChunkX(); x<=plot.maxChunkX(); x++)
                for (int z=plot.minChunkZ(); z<=plot.maxChunkZ(); z++)
                    queue.add(net.minecraft.world.level.ChunkPos.asLong(x,z));
        }
        cancel(s);
    }

    void cancel(Station s) {
        s.plan.clear();
        s.remaining = s.duration = 0;
        setDirty();
    }

    private static ListTag encode(Map<CityPlot,ResourceLocation> plots) {
        var list = new ListTag();
        plots.forEach((plot,id) -> {
            var tag = new CompoundTag();
            tag.putInt("x",plot.plotX()); tag.putInt("z",plot.plotZ()); tag.putString("biome",id.toString()); list.add(tag);
        });
        return list;
    }

    private static void decode(ListTag list, Map<CityPlot,ResourceLocation> out) {
        for (int i=0;i<list.size();i++) {
            var tag=list.getCompound(i);
            var id=ResourceLocation.tryParse(tag.getString("biome"));
            var plot=new CityPlot(WORLD,tag.getInt("x"),tag.getInt("z"));
            if (id!=null && plot.isValid()) out.put(plot,id);
        }
    }

    public CompoundTag save(CompoundTag root, HolderLookup.Provider registries) {
        snow.save(root);
        root.putInt("maxSeconds", maxSeconds);
        root.put("plots",encode(committed));
        var cities=new ListTag();
        stations.forEach((id,s)->{
            var t=new CompoundTag();
            t.putUUID("city",id);
            if(s.controller!=null)t.putLong("pos",s.controller.asLong());
            if(s.origin!=null)t.putString("origin",s.origin.toString());
            t.putInt("intensity",s.intensity);
            t.putInt("distance",s.distance); t.putLong("duration",s.duration); t.putLong("remaining",s.remaining);
            t.put("plan",encode(s.plan)); cities.add(t);
        });
        root.put("cities",cities);
        return root;
    }

    private static int restoredIntensity(Station s, HolderLookup.Provider registries) {
        if (s.origin == null || s.plan.isEmpty()) return 0;
        var biomes = registries.lookupOrThrow(Registries.BIOME);
        var origin = biomes.get(ResourceKey.create(Registries.BIOME, s.origin));
        if (origin.isEmpty()) return s.distance;
        var base = category(origin.get());
        int intensity = s.distance;
        for (var target : new HashSet<>(s.plan.values())) {
            var biome = biomes.get(ResourceKey.create(Registries.BIOME, target));
            if (biome.isPresent()) intensity = Math.max(intensity, ClimateRules.weight(base, category(biome.get())) - 1);
        }
        return intensity;
    }

    static ClimateLedger read(CompoundTag root, HolderLookup.Provider registries) {
        var data=new ClimateLedger();
        data.snow.read(root);
        if (root.getInt("maxSeconds") > 0) data.maxSeconds = root.getInt("maxSeconds");
        decode(root.getList("plots",Tag.TAG_COMPOUND),data.committed);
        var cities=root.getList("cities",Tag.TAG_COMPOUND);
        for(int i=0;i<cities.size();i++){
            var t=cities.getCompound(i); var s=new Station();
            if(t.contains("pos"))s.controller=BlockPos.of(t.getLong("pos"));
            s.origin=ResourceLocation.tryParse(t.getString("origin"));
            s.distance=Math.clamp(t.getInt("distance"),0,4); s.duration=t.getLong("duration"); s.remaining=t.getLong("remaining");
            decode(t.getList("plan",Tag.TAG_COMPOUND),s.plan); s.intensity = t.contains("intensity") ? Math.clamp(t.getInt("intensity"), 0, 8)
                    : restoredIntensity(s, registries);
            data.stations.put(t.getUUID("city"),s);
        }
        return data;
    }
}
