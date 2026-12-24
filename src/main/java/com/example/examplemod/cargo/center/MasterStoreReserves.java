package com.example.examplemod.cargo.center;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.RecipeManager;

import java.io.IOException;
import java.util.*;

/** Datapacks may amend the city's stocking list without touching saved trade rules. */
record MasterStoreReserves(int slots, int budgetPercent, Map<String,Integer> targets) {
    private static final ResourceLocation FILE = ResourceLocation.parse("createcityexpansioncore:master_city/procurement.json");
    private static final Map<RecipeManager, MasterStoreReserves> CACHE = new WeakHashMap<>();

    static synchronized MasterStoreReserves get(MinecraftServer server) {
        return CACHE.computeIfAbsent(server.getRecipeManager(), ignored -> {
            var plan = new MasterStoreReserves(0,0,Map.of());
            for (var resource : server.getResourceManager().getResourceStack(FILE)) {
                try (var reader = resource.openAsReader()) {
                    plan = plan.merge(JsonParser.parseReader(reader).getAsJsonObject());
                } catch (IOException | RuntimeException e) {
                    LogUtils.getLogger().warn("Invalid {} in pack {}", FILE, resource.sourcePackId(), e);
                }
            }
            return plan;
        });
    }

    MasterStoreReserves merge(JsonObject config) {
        var next = new LinkedHashMap<>(targets);
        if (config.has("replace") && config.get("replace").getAsBoolean()) next.clear();
        if (config.has("targets")) config.getAsJsonObject("targets").entrySet().forEach(entry -> {
            String id = ResourceLocation.parse(entry.getKey()).toString();
            int amount = bounded(entry.getValue().getAsBigDecimal().intValueExact(),4096);
            if (amount == 0) next.remove(id);
            else next.put(id,amount);
        });
        bounded(next.size(),256);
        return new MasterStoreReserves(
                config.has("slots") ? bounded(config.get("slots").getAsBigDecimal().intValueExact(),24) : slots,
                config.has("budgetPercent") ? bounded(config.get("budgetPercent").getAsBigDecimal().intValueExact(),100) : budgetPercent,
                Collections.unmodifiableMap(next));
    }

    private static int bounded(int number,int limit) {
        if (number < 0 || number > limit) throw new IllegalArgumentException("Expected 0.." + limit);
        return number;
    }
}
