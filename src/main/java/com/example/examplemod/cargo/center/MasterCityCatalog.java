package com.example.examplemod.cargo.center;

import com.example.examplemod.policy.GameplayRestrictions;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.simibubi.create.AllDataComponents;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.GameMasterBlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Server-side index of orderable block items. The index never owns stock or opens an offer. */
@EventBusSubscriber(modid = "createcityexpansioncore")
public final class MasterCityCatalog {
    private MasterCityCatalog() {}
    private static final Logger LOG = LogUtils.getLogger();
    private static final TagKey<Item> DENIED = TagKey.create(Registries.ITEM,
            ResourceLocation.parse("createcityexpansioncore:master_city/prohibited"));
    private static final TagKey<Item> EXTRAS = TagKey.create(Registries.ITEM,
            ResourceLocation.parse("createcityexpansioncore:master_city/extra_blocks"));
    // Keep resources earned through gameplay off the city shelf without blocking player-owned offers.
    private static final TagKey<Item> NOT_FOR_SALE = TagKey.create(Registries.ITEM,
            ResourceLocation.parse("createcityexpansioncore:master_city/not_for_sale"));
    private static final TagKey<Block> DENIED_BLOCKS = TagKey.create(Registries.BLOCK, DENIED.location());
    private static final Set<String> TECHNICAL = Set.of(
            "minecraft:barrier", "minecraft:bedrock", "minecraft:light", "minecraft:structure_void",
            "minecraft:command_block_minecart", "minecraft:debug_stick", "minecraft:knowledge_book",
            "minecraft:spawner", "minecraft:trial_spawner", "minecraft:vault", "minecraft:end_portal_frame",
            "minecraft:reinforced_deepslate", "minecraft:petrified_oak_slab",
            "minecraft:farmland", "minecraft:dirt_path", "minecraft:frogspawn", "minecraft:chorus_plant",
            "minecraft:suspicious_gravel", "minecraft:suspicious_sand", "minecraft:player_head",
            "create:handheld_worldshaper", "create:copycat_base", "bits_n_bobs:test_rope",
            "create:netherite_backtank_placeable", "create:copper_backtank_placeable",
            "createcityexpansioncore:example_block", "azimuth:ponder_coordinate");

    private static boolean technical(ResourceLocation id) {
        String path = id.getPath();
        return path.startsWith("creative_") || path.endsWith("_creative") || path.contains("_creative_")
                || path.startsWith("debug_") || path.endsWith("_spawn_egg") || path.endsWith("_elytra")
                || path.startsWith("infested_") && id.getNamespace().equals("minecraft")
                || TECHNICAL.contains(id.toString());
    }

    /** Common gate for custom rules, ordinary offers and existing stacks, including nested packages. */
    public static boolean prohibited(ItemStack stack) {
        return prohibited(stack, 0);
    }

    private static boolean prohibited(ItemStack stack, int depth) {
        if (depth > 16 || stack == null || stack.isEmpty() || stack.is(DENIED)
                || GameplayRestrictions.isElytra(stack) || GameplayRestrictions.isShulkerBoxItem(stack)
                || stack.getItem() instanceof GameMasterBlockItem
                || technical(BuiltInRegistries.ITEM.getKey(stack.getItem()))) return true;
        if (stack.getItem() instanceof BlockItem bi && (bi.getBlock().defaultBlockState().is(DENIED_BLOCKS)
                || technical(BuiltInRegistries.BLOCK.getKey(bi.getBlock())))) return true;
        var contents = stack.get(DataComponents.CONTAINER);
        if (contents != null)
            for (var member : contents.nonEmptyItems()) if (prohibited(member, depth + 1)) return true;
        var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null)
            for (var member : bundle.items()) if (prohibited(member, depth + 1)) return true;
        var parcel = stack.get(AllDataComponents.PACKAGE_CONTENTS);
        if (parcel != null)
            for (var member : parcel.nonEmptyItems()) if (prohibited(member, depth + 1)) return true;
        var toolbox = stack.get(AllDataComponents.TOOLBOX_INVENTORY);
        if (toolbox != null) {
            for (int i = 0; i < toolbox.getSlots(); i++) {
                var member = toolbox.getStackInSlot(i);
                if (!member.isEmpty() && prohibited(member, depth + 1)) return true;
            }
        }
        return false;
    }

    public static final class Entry {
        private final Item item;
        private final String id, name, category, keywords;
        private final long basePrice, recoveryCeiling;

        private Entry(Item item, String name, String category, String aliases, MasterCityPricing.Price price) {
            this.item = item;
            this.id = BuiltInRegistries.ITEM.getKey(item).toString();
            this.name = name;
            this.category = category;
            this.basePrice = price.cr();
            this.recoveryCeiling = price.recoveryCeiling();
            this.keywords = normalize(id + " " + id.replace('_', ' ') + " " + name + " " + category + " " + aliases);
        }

        public String id() { return id; }
        public String name() { return name; }
        public String category() { return category; }
        public long basePrice() { return basePrice; }
        public long recoveryCeiling() { return recoveryCeiling; }
        public ItemStack stack() { return new ItemStack(item); }
        public boolean matches(String search) {
            if (search == null || search.isBlank()) return true;
            for (String token : normalize(search).split("\\s+")) if (!keywords.contains(token)) return false;
            return true;
        }
    }

    private static String normalize(String text) {
        return text.strip().toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    private record Index(List<Entry> entries, Map<String, Entry> byId, Map<String, String> blocks,
                         Map<String, MasterCityPricing.Price> prices) {}

    // A data reload replaces RecipeManager. Nothing in Index retains the server or its recipe manager.
    private static final Map<RecipeManager, Index> CACHE = new WeakHashMap<>();
    private static synchronized Index index(MinecraftServer server) {
        return CACHE.computeIfAbsent(server.getRecipeManager(), ignored -> build(server));
    }

    public static List<Entry> entries(MinecraftServer server) { return index(server).entries(); }

    public static Entry find(MinecraftServer server, String id) {
        return id == null ? null : index(server).byId().get(id);
    }

    /** Block registry id -> unique item id or a reason for omission. Wall variants share a listing. */
    public static Map<String,String> coverage(MinecraftServer server) { return index(server).blocks(); }

    @SubscribeEvent
    public static void warmUp(ServerStartedEvent event) { index(event.getServer()); }

    private static Index build(MinecraftServer server) {
        var features = server.getWorldData().enabledFeatures();
        // Keep the registry's familiar vanilla building materials on page one.
        var products = new LinkedHashMap<String, Item>();
        var coverage = new TreeMap<String, String>();
        var aliases = new HashMap<Item, StringJoiner>();
        for (Block block : BuiltInRegistries.BLOCK) {
            ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
            Item item = placementItem(block, key);
            String result;
            if (item == Items.AIR) result = "no_item";
            else if (!block.isEnabled(features) || !item.isEnabled(features)) result = "disabled";
            else if (technical(key) || block.defaultBlockState().is(DENIED_BLOCKS) || !forSale(new ItemStack(item)))
                result = "prohibited";
            else {
                result = BuiltInRegistries.ITEM.getKey(item).toString();
                products.put(result, item);
                var words = aliases.computeIfAbsent(item, k -> new StringJoiner(" "));
                words.add(key.toString());
                if (!result.equals(key.toString()))
                    words.add(key.getPath().replace('_', ' ')).add(searchAliases(key));
            }
            coverage.put(key.toString(), result);
        }
        for (Item item : BuiltInRegistries.ITEM) {
            if (!item.isEnabled(features) || aliases.containsKey(item)) continue;
            ItemStack stack = new ItemStack(item);
            if (item instanceof BlockItem bi ? bi.getBlock().isEnabled(features) : stack.is(EXTRAS)) {
                if (forSale(stack)) products.put(BuiltInRegistries.ITEM.getKey(item).toString(), item);
            }
        }
        var rates = MasterCityPricing.calculate(server, products);
        var names = new HashMap<String, Map<String, String>>();
        var entries = new LinkedHashMap<String, Entry>();
        products.forEach((id, item) -> {
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
            var ru = names.computeIfAbsent(key.getNamespace(), MasterCityCatalog::translations);
            String english = new ItemStack(item).getHoverName().getString();
            String name = ru.getOrDefault(item.getDescriptionId(), english);
            String words = english + " " + Objects.toString(aliases.get(item), "") + " " + searchAliases(key);
            String category = MasterCityPricing.category(key);
            if (category.equals("Прочее") && new ItemStack(item).is(EXTRAS))
                category = key.getPath().contains("minecart") ? "Логистика" : "Ресурсы";
            entries.put(id, new Entry(item, name, category, words, rates.get(id)));
        });
        LOG.info("Моржеград: {} товаров, {} блоков в реестре, {} цен по рецептам",
                entries.size(), coverage.size(), rates.values().stream().filter(p -> p.source().startsWith("recipe ")).count());
        return new Index(List.copyOf(entries.values()), Map.copyOf(entries), Collections.unmodifiableMap(coverage), rates);
    }

    private static boolean forSale(ItemStack stack) {
        return !stack.is(NOT_FOR_SALE) && !prohibited(stack);
    }

    private static Item placementItem(Block block, ResourceLocation key) {
        var item = block.asItem();
        if (block instanceof LiquidBlock && item == Items.AIR) {
            var fluid = block.defaultBlockState().getFluidState();
            if (!fluid.isEmpty() && fluid.getType().getBucket() != null) item = fluid.getType().getBucket();
        }
        if (item != Items.AIR && !BuiltInRegistries.ITEM.getKey(item).getPath().endsWith("_backtank_placeable"))
            return item;
        // Some mods register placement tools separately, e.g. Create's wearable backtank.
        String path = key.getPath();
        String mapped = switch (key.toString()) {
            case "minecraft:powder_snow" -> "powder_snow_bucket";
            case "minecraft:attached_melon_stem" -> "melon_seeds";
            case "minecraft:attached_pumpkin_stem" -> "pumpkin_seeds";
            case "minecraft:bamboo_sapling" -> "bamboo";
            case "minecraft:cave_vines_plant" -> "glow_berries";
            case "minecraft:kelp_plant" -> "kelp";
            case "minecraft:tall_seagrass" -> "seagrass";
            case "minecraft:twisting_vines_plant" -> "twisting_vines";
            case "minecraft:weeping_vines_plant" -> "weeping_vines";
            case "minecraft:potted_azalea_bush" -> "azalea";
            case "minecraft:potted_flowering_azalea_bush" -> "flowering_azalea";
            case "create:glass_fluid_pipe", "create:encased_fluid_pipe" -> "fluid_pipe";
            case "create:metal_girder_encased_shaft" -> "metal_girder";
            case "bits_n_bobs:weathered_metal_girder_encased_shaft" -> "weathered_metal_girder";
            case "tfmg:concrete_encased_cable_tube", "tfmg:concrete_encased_industrial_pipe",
                    "tfmg:concrete_encased_electric_post" -> path.substring("concrete_encased_".length());
            case "create:belt" -> "belt_connector";
            case "create:andesite_belt_funnel" -> "andesite_funnel";
            case "create:brass_belt_funnel" -> "brass_funnel";
            default -> key.getNamespace().equals("minecraft") && path.startsWith("potted_") ? path.substring(7)
                    : key.getNamespace().equals("minecraft") && path.endsWith("candle_cake") ? path.substring(0,path.length()-5)
                    : key.getNamespace().equals("tfmg") && path.endsWith("_pipe")
                       && (path.startsWith("glass_") || path.startsWith("encased_")) ? path.substring(path.indexOf('_')+1)
                    : path.endsWith("_large_nixie_tube") ? "large_nixie_tube"
                    : path.endsWith("_nixie_tube") ? "nixie_tube" : path.endsWith("_nixie_board") ? "nixie_board" : path;
        };
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(key.getNamespace(), mapped))
                .orElse(Items.AIR);
    }

    private static Map<String, String> translations(String namespace) {
        var names = new HashMap<String, String>();
        String path = "/assets/" + namespace + "/lang/ru_ru.json";
        try (var stream = MasterCityCatalog.class.getResourceAsStream(path)) {
            if (stream != null) {
                var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                json.entrySet().forEach(e -> {
                    if (e.getValue().isJsonPrimitive()) names.put(e.getKey(), e.getValue().getAsString());
                });
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("Моржеград: не удалось прочитать {}", path, e);
        }
        return names;
    }

    // Dedicated vanilla servers ship English text only. Search by common Russian material families too.
    private static String searchAliases(ResourceLocation id) {
        StringJoiner words = new StringJoiner(" ");
        for (String token : id.getPath().split("_")) words.add(switch (token) {
            case "oak" -> "дуб дубовые дубовое дубовая дубовый";
            case "birch" -> "береза березовые березовое березовая березовый";
            case "spruce" -> "ель еловые еловое еловая еловый";
            case "cherry" -> "вишня вишневые вишневое вишневая вишневый";
            case "planks" -> "доски"; case "log" -> "бревно"; case "leaves" -> "листва";
            case "wood" -> "древесина"; case "sapling" -> "саженец"; case "bamboo" -> "бамбук";
            case "door" -> "дверь"; case "trapdoor" -> "люк"; case "fence" -> "забор";
            case "stone" -> "камень каменная каменные каменный";
            case "cobblestone" -> "булыжник"; case "smooth" -> "гладкий гладкая";
            case "brick", "bricks" -> "кирпич кирпичи кирпичные кирпичный";
            case "granite" -> "гранит"; case "andesite" -> "андезит"; case "diorite" -> "диорит";
            case "dirt" -> "земля"; case "grass" -> "дерн трава"; case "gravel" -> "гравий";
            case "sand" -> "песок"; case "sandstone" -> "песчаник"; case "clay" -> "глина";
            case "glass" -> "стекло стеклянная"; case "pane" -> "панель";
            case "wool" -> "шерсть"; case "concrete" -> "бетон"; case "terracotta" -> "керамика";
            case "white" -> "белый белая белое"; case "black" -> "черный черная черное";
            case "red" -> "красный красная красное"; case "blue" -> "синий синяя синее";
            case "green" -> "зеленый зеленая зеленое"; case "yellow" -> "желтый желтая желтое";
            case "slab" -> "плита полублок"; case "stairs" -> "ступеньки"; case "wall" -> "ограда";
            case "block" -> "блок"; case "ore" -> "руда"; case "raw" -> "необработанный рудное";
            case "iron" -> "железо железный железная железные железного";
            case "gold", "golden" -> "золото золотой золотая золотые";
            case "copper" -> "медь медный медная медные"; case "diamond" -> "алмаз алмазный алмазная";
            case "emerald" -> "изумруд изумрудный изумрудная"; case "netherite" -> "незерит незеритовый";
            case "coal" -> "уголь угольный угольная"; case "quartz" -> "кварц кварцевый";
            case "redstone" -> "редстоун красный камень"; case "obsidian" -> "обсидиан";
            case "piston" -> "поршень"; case "rail", "track" -> "рельсы путь"; case "hopper" -> "воронка";
            case "chest" -> "сундук"; case "barrel" -> "бочка"; case "furnace" -> "печь";
            case "crafting" -> "верстак"; case "beacon" -> "маяк"; case "torch" -> "факел";
            case "lantern" -> "фонарь"; case "water" -> "вода"; case "lava" -> "лава";
            case "ingot" -> "слиток слитки"; case "sheet" -> "лист пластина";
            case "steel" -> "сталь стальной стальная"; case "brass" -> "латунь латунный латунная";
            case "zinc" -> "цинк цинковый"; case "wire" -> "провод проволока кабель";
            case "pipe" -> "труба трубы"; case "alloy" -> "сплав";
            case "shaft" -> "вал"; case "cogwheel" -> "шестерня шестерёнка";
            case "mechanism" -> "механизм"; case "precision" -> "точный прецизионный";
            case "candle" -> "свеча"; case "potted" -> "горшок в горшке";
            default -> "";
        });
        return words.toString();
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("mastercatalog").requires(s -> s.hasPermission(2))
                .then(Commands.literal("report").executes(context -> {
                    var source = context.getSource();
                    var server = source.getServer();
                    var data = index(server);
                    var path = server.getWorldPath(LevelResource.ROOT).resolve("master-catalog.json");
                    try (var writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                        new GsonBuilder().setPrettyPrinting().create().toJson(
                                Map.of("blocks", data.blocks(), "products", data.prices()), writer);
                    } catch (IOException e) {
                        source.sendFailure(Component.literal("Не удалось записать отчёт Моржеграда: " + e.getMessage()));
                        return 0;
                    }
                    source.sendSuccess(() -> Component.literal("Моржеград · " + data.entries().size()
                            + " товаров. Отчёт в папке мира: master-catalog.json"), false);
                    return data.entries().size();
                })));
    }
}
