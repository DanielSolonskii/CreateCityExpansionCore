package com.example.examplemod.crystal;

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

record CrystalRecipe(Map<Item,Integer> materials, int seconds, int water, int minVoltage, int maxVoltage, int amps) {
    static volatile Map<CrystalMineral,CrystalRecipe> recipes = Map.of();
    CrystalRecipe {
        if (materials.isEmpty() || seconds < 1 || seconds > Integer.MAX_VALUE / 20 || water < 1
                || minVoltage < 1 || maxVoltage < minVoltage || amps < 1)
            throw new IllegalArgumentException("Invalid crystal process");
        materials = Collections.unmodifiableMap(new LinkedHashMap<>(materials));
    }

    @EventBusSubscriber(modid = Crystallizer.ID)
    public static final class Loader extends SimpleJsonResourceReloadListener {
        Loader() { super(new Gson(), "crystallization"); }
        @SubscribeEvent public static void reload(AddReloadListenerEvent event) { event.addListener(new Loader()); }
        protected void apply(Map<ResourceLocation,JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
            var next = new EnumMap<CrystalMineral,CrystalRecipe>(CrystalMineral.class);
            for (var mineral : CrystalMineral.ALL) {
                var id = ResourceLocation.fromNamespaceAndPath(Crystallizer.ID, mineral.key);
                next.put(mineral, parse(Objects.requireNonNull(files.get(id), id.toString()).getAsJsonObject()));
            }
            recipes = Map.copyOf(next);
        }

        private static CrystalRecipe parse(JsonObject config) {
            var costs = new LinkedHashMap<Item,Integer>();
            config.getAsJsonObject("materials").entrySet().forEach(entry -> {
                var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(entry.getKey())).orElseThrow();
                int count = entry.getValue().getAsInt();
                if (item == Items.AIR || count < 1 || count > com.example.examplemod.mine.GatewayInventory.CAPACITY || costs.put(item,count) != null)
                    throw new IllegalArgumentException("Invalid crystal ingredient " + entry);
            });
            return new CrystalRecipe(costs, config.get("seconds").getAsInt(), config.get("water_mb").getAsInt(),
                    config.get("min_voltage").getAsInt(), config.get("max_voltage").getAsInt(), config.get("amps").getAsInt());
        }
    }
}
