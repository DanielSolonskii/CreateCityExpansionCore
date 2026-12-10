package com.example.examplemod.sawmill;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.tags.BiomeTags;
import java.util.*;

record DomeCrop(ResourceLocation item, int rate) {
    private static final Map<String,List<DomeCrop>> habitats = new HashMap<>();

    private static void add(String biomes, String products) {
        var crops = new ArrayList<DomeCrop>();
        for (String token : products.split(" ")) {
            String[] pair = token.split(":");
            var id = ResourceLocation.withDefaultNamespace(pair[0]);
            if (!BuiltInRegistries.ITEM.containsKey(id)) throw new IllegalArgumentException(token);
            crops.add(new DomeCrop(id,Integer.parseInt(pair[1])));
        }
        for (String biome : biomes.split(" ")) habitats.put(biome,List.copyOf(crops));
    }

    static {
        add("plains", "oak_sapling:16 apple:12 dandelion:24 poppy:24 oxeye_daisy:16 cornflower:16");
        add("sunflower_plains", "sunflower:16 apple:12 oak_sapling:16 dandelion:24");
        add("forest", "oak_sapling:16 apple:16 oak_leaves:64 lily_of_the_valley:12 lilac:12 rose_bush:12");
        add("flower_forest", "dandelion:24 poppy:24 blue_orchid:24 allium:24 azure_bluet:24 red_tulip:24 orange_tulip:24 white_tulip:24 pink_tulip:24 oxeye_daisy:24 cornflower:24 lily_of_the_valley:24 sunflower:12 lilac:12 rose_bush:12 peony:12 azalea:8 flowering_azalea:4");
        add("birch_forest", "birch_sapling:16 birch_leaves:64 lily_of_the_valley:16 peony:12 lilac:12");
        add("old_growth_birch_forest", "birch_sapling:24 birch_leaves:64 peony:16 moss_block:16");
        add("dark_forest", "dark_oak_sapling:32 apple:12 red_mushroom:16 brown_mushroom:16 red_mushroom_block:8 brown_mushroom_block:8");
        add("meadow", "blue_orchid:8 cornflower:24 oxeye_daisy:24 dandelion:24 allium:16");
        add("cherry_grove", "cherry_sapling:16 pink_petals:32 cherry_leaves:64 peony:12");
        add("taiga", "spruce_sapling:24 sweet_berries:32 fern:24 large_fern:12 spruce_leaves:64");
        add("snowy_taiga", "spruce_sapling:24 sweet_berries:16 spruce_leaves:64 fern:16");
        add("old_growth_spruce_taiga old_growth_pine_taiga", "spruce_sapling:32 moss_block:32 moss_carpet:32 red_mushroom:16 brown_mushroom:16 large_fern:16");
        add("grove", "spruce_sapling:16 spruce_leaves:64 sweet_berries:16");
        add("jungle", "jungle_sapling:32 cocoa_beans:32 vine:32 melon:12 bamboo:64");
        add("bamboo_jungle", "bamboo:128 cocoa_beans:24 vine:32 jungle_sapling:24");
        add("sparse_jungle", "melon:16 cocoa_beans:24 bamboo:48 vine:24");
        add("savanna savanna_plateau windswept_savanna", "acacia_sapling:16 acacia_leaves:64 tall_grass:24 wheat_seeds:32");
        add("swamp", "lily_pad:16 blue_orchid:16 vine:32 sugar_cane:48 brown_mushroom:16 red_mushroom:16");
        add("mangrove_swamp", "mangrove_propagule:16 mangrove_roots:24 muddy_mangrove_roots:16 vine:32 sugar_cane:48");
        StringBuilder reef = new StringBuilder("sea_pickle:16 seagrass:32");
        for (String color : List.of("tube","brain","bubble","fire","horn"))
            reef.append(" "+color+"_coral:12 "+color+"_coral_fan:12 "+color+"_coral_block:4");
        add("warm_ocean",reef.toString());
        add("lukewarm_ocean deep_lukewarm_ocean", "kelp:64 seagrass:48 sea_pickle:12");
        add("ocean", "kelp:64 seagrass:48");
        add("deep_ocean cold_ocean", "kelp:96 seagrass:32");
        add("deep_cold_ocean", "kelp:128 seagrass:24");
        add("frozen_ocean deep_frozen_ocean", "kelp:32 seagrass:16");
        add("river frozen_river", "sugar_cane:64 seagrass:32 lily_pad:8");
        add("desert", "cactus:64 dead_bush:16 sugar_cane:24");
        add("badlands wooded_badlands eroded_badlands", "cactus:32 dead_bush:32");
        add("mushroom_fields", "red_mushroom:32 brown_mushroom:32 red_mushroom_block:16 brown_mushroom_block:16 mushroom_stem:16");
        add("beach snowy_beach", "sugar_cane:48 seagrass:24");
        add("stony_shore", "seagrass:24 kelp:32");
    }

    static List<DomeCrop> options(Holder<Biome> biome) {
        var key = biome.unwrapKey().orElseThrow().location();
        var exact = habitats.get(key.getPath());
        if (exact != null && key.getNamespace().equals("minecraft")) return exact;
        if (biome.is(BiomeTags.IS_OCEAN)) return habitats.get("ocean");
        var wood = Timber.at(biome);
        if (wood == null) return List.of();
        return habitats.get(switch (wood) {
            case SPRUCE -> "taiga";
            case DARK_OAK -> "dark_forest";
            case BIRCH -> "birch_forest";
            case OAK -> "forest";
            case ACACIA -> "savanna";
            case MANGROVE -> "mangrove_swamp";
            case CHERRY -> "cherry_grove";
            case JUNGLE -> "jungle";
        });
    }
}
