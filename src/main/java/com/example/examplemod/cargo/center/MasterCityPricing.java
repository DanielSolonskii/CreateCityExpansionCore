package com.example.examplemod.cargo.center;

import com.example.examplemod.Config;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import org.slf4j.Logger;
import rbasamoyai.createbigcannons.crafting.BlockRecipesManager;

import java.io.IOException;
import java.util.*;

/** Recomputed on data reload. All prices are whole CR per item, before market pressure and freight. */
final class MasterCityPricing {
    private MasterCityPricing() {}
    private static final Logger LOG = LogUtils.getLogger();
    private static final ResourceLocation PRICES = ResourceLocation.parse("createcityexpansioncore:master_city/prices.json");
    private static final long LIMIT = 1_000_000_000L;
    record Price(long cr, String source, long recoveryCeiling) {
        Price(long cr, String source) { this(cr, source, 0); }
    }

    record Input(Item[] choices, int thousandths) {
        Input(Item... choices) { this(choices, 1000); }
    }

    record Rule(String id, Item result, int count, List<Input> inputs, long fluidCost, int fee, double chance) {
        long cost(Map<Item, Price> prices, boolean recovery) {
            // A player can supply bulk fluid without buying a bucket from the city.
            long total = recovery ? 0 : fluidCost;
            for (var input : inputs) {
                long cheapest = Long.MAX_VALUE;
                for (Item choice : input.choices()) {
                    Price price = prices.get(choice);
                    if (price != null) cheapest = Math.min(cheapest, price.cr());
                }
                if (cheapest == Long.MAX_VALUE) return Long.MAX_VALUE;
                total += recovery ? minimumAsk(cheapest) * input.thousandths() / 1000
                        : Math.ceilDiv(cheapest * input.thousandths(), 1000);
            }
            if (recovery) return Math.max(0, total - 1) / count;
            // Charge for the expected number of attempts. Buyback must be safe even on the first attempt.
            return Math.clamp((long) Math.ceil(total * (100d + fee) / (100d * count * chance)), 2, LIMIT);
        }
    }

    static Map<String, Price> calculate(MinecraftServer server, Map<String, Item> products) {
        var known = new IdentityHashMap<Item, Price>();
        var overrides = new LinkedHashMap<Item, Price>();
        var fluids = new HashMap<ResourceLocation, Long>();
        int fee = load(server, overrides, fluids);
        known.putAll(overrides);
        var rules = recipes(server, fee, fluids);
        var crafted = new HashSet<Item>();
        for (var rule : rules) crafted.add(rule.result());
        for (Item item : BuiltInRegistries.ITEM) {
            if (!crafted.contains(item)) known.putIfAbsent(item, fallback(item));
        }
        // Freeze a whole production tier at once. Reverse recipes cannot feed a result back into its own cost.
        // Choose the cheapest complete route at that tier, including alternatives in ingredient tags.
        for (int tier = 0; tier < 32; tier++) {
            var next = new IdentityHashMap<Item, Price>();
            for (Rule rule : rules) {
                if (known.containsKey(rule.result())) continue;
                long cost = rule.cost(known, false);
                Price candidate = next.get(rule.result());
                if (cost != Long.MAX_VALUE && (candidate == null || candidate.cr() > cost))
                    next.put(rule.result(), new Price(cost, "recipe " + rule.id()));
            }
            if (next.isEmpty()) break;
            known.putAll(next);
        }
        long cap = Config.ECONOMY_MAX_TRANSACTION.get();
        for (Item item : BuiltInRegistries.ITEM) known.computeIfAbsent(item, MasterCityPricing::fallback);
        known.replaceAll((item, price) -> price.cr() <= cap ? price : new Price(cap, "cap " + price.source()));
        // A sale of a complete recipe output must pay less than its cheapest inputs at maximum depression.
        // No processing premium or freight is assumed. A zero ceiling disables automatic purchasing.
        var ceilings = new IdentityHashMap<Item, Long>();
        for (Rule rule : rules) ceilings.merge(rule.result(), rule.cost(known, true), Math::min);
        var result = new TreeMap<String, Price>();
        products.forEach((id, item) -> {
            Price price = known.get(item);
            long ceiling = Math.min(minimumAsk(price.cr()) - 1, ceilings.getOrDefault(item, Long.MAX_VALUE));
            result.put(id, new Price(price.cr(), price.source(), ceiling));
        });
        return Collections.unmodifiableMap(result);
    }

    private static long minimumAsk(long cr) { return Math.max(1, cr * 70 / 100); }

    private static List<Rule> recipes(MinecraftServer server, int fee, Map<ResourceLocation, Long> fluids) {
        var rules = new ArrayList<Rule>();
        var reader = new MasterCityRecipes(server, fee, fluids);
        for (var holder : server.getRecipeManager().getRecipes()) {
            try {
                Rule rule = reader.read(holder);
                if (rule != null) rules.add(rule);
            } catch (RuntimeException e) {
                LOG.warn("Моржеград: не удалось оценить рецепт {}", holder.id(), e);
            }
        }
        for (var recipe : BlockRecipesManager.getRecipes()) {
            try {
                Rule rule = reader.blockRecipe(recipe);
                if (rule != null) rules.add(rule);
            } catch (RuntimeException e) {
                LOG.warn("Моржеград: не удалось оценить блочный рецепт {}", recipe, e);
            }
        }
        reader.addAssemblyParts(rules);
        reader.addVariants(rules);
        rules.sort(Comparator.comparing(Rule::id));
        return rules;
    }

    static String category(ResourceLocation key) {
        String path = key.getPath();
        if (path.endsWith("_bucket")) return "Жидкости";
        if (path.contains("track") || path.contains("rail") || path.contains("train") || path.contains("cargo")
                || path.contains("packager") || path.contains("conveyor") || path.contains("station")) return "Логистика";
        if (path.endsWith("_ore") || path.endsWith("_block") || path.startsWith("raw_")
                || path.endsWith("_ingot") || path.endsWith("_sheet")) return "Ресурсы";
        if (path.endsWith("_leaves") || path.endsWith("_sapling") || path.endsWith("_log")
                || path.endsWith("_stem") || path.endsWith("_wood") || path.endsWith("_planks")) return "Дерево";
        if (path.contains("redstone") || path.contains("piston") || path.contains("hopper") || path.contains("observer")
                || path.contains("repeater") || path.contains("lever") || path.contains("comparator")) return "Механизмы";
        if (path.endsWith("_slab") || path.endsWith("_stairs") || path.endsWith("_wall") || path.contains("glass")
                || path.contains("brick") || path.contains("concrete") || path.contains("stone")) return "Строительство";
        return switch (key.getNamespace()) {
            case "create", "tfmg", "createcityexpansioncore", "electroenergetics", "bits_n_bobs" -> "Промышленность";
            case "createbigcannons", "cbc_at" -> "Артиллерия";
            case "farmersdelight", "sliceanddice" -> "Фермерство";
            default -> "Прочее";
        };
    }

    private static Price fallback(Item item) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        String category = category(id);
        long cr = switch (category) {
            case "Строительство", "Дерево", "Фермерство" -> 4;
            case "Ресурсы" -> 24;
            case "Жидкости" -> 80;
            case "Логистика", "Механизмы" -> 32;
            case "Промышленность", "Артиллерия" -> 160;
            default -> 8;
        };
        return new Price(cr, "fallback " + category);
    }

    private static int load(MinecraftServer server, Map<Item, Price> overrides, Map<ResourceLocation, Long> fluids) {
        int fee = 10;
        for (var resource : server.getResourceManager().getResourceStack(PRICES)) {
            try (var reader = resource.openAsReader()) {
                JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                int nextFee = json.has("processingPercent")
                        ? json.get("processingPercent").getAsBigDecimal().intValueExact() : fee;
                if (nextFee < 0 || nextFee > 100) throw new IllegalArgumentException("processingPercent: 0..100");
                var layer = new LinkedHashMap<Item, Price>();
                var liquidLayer = new HashMap<ResourceLocation, Long>();
                if (json.has("fluids")) json.getAsJsonObject("fluids").entrySet().forEach(pair ->
                        liquidLayer.put(ResourceLocation.parse(pair.getKey()), amount(pair.getValue())));
                if (json.has("tags")) read(json.getAsJsonObject("tags"), true, layer);
                if (json.has("items")) read(json.getAsJsonObject("items"), false, layer);
                overrides.putAll(layer);
                fluids.putAll(liquidLayer);
                fee = nextFee;
            } catch (IOException | RuntimeException e) {
                LOG.error("Моржеград: пропущен файл цен из пакета {}", resource.sourcePackId(), e);
            }
        }
        return fee;
    }

    private static long amount(com.google.gson.JsonElement value) {
        long cr = value.getAsBigDecimal().longValueExact();
        if (cr < 1 || cr > LIMIT) throw new IllegalArgumentException("Invalid price: " + cr);
        return cr;
    }

    private static void read(JsonObject values, boolean tag, Map<Item, Price> target) {
        for (var pair : values.entrySet()) {
            var key = ResourceLocation.parse(pair.getKey());
            long cr = amount(pair.getValue());
            var rate = new Price(cr, (tag ? "tag " : "item ") + key);
            if (tag) {
                BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, key))
                        .ifPresent(items -> items.forEach(item -> target.put(item.value(), rate)));
            } else {
                BuiltInRegistries.ITEM.getOptional(key).ifPresent(item -> target.put(item, rate));
            }
        }
    }
}
