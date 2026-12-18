package com.example.examplemod.cargo.center;

import com.simibubi.create.AllDataComponents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.HashSet;
import java.util.List;

/** Uses the running server's registries, recipes and tags, including optional mods. */
public final class MasterCityCatalogCheck {
    private MasterCityCatalogCheck() {}

    public static void verify(MinecraftServer server) {
        var catalog = MasterCityCatalog.entries(server);
        var coverage = MasterCityCatalog.coverage(server);
        require(coverage.size() == BuiltInRegistries.BLOCK.size(), "incomplete block audit");
        require(catalog.size() > 800, "catalogue too small: " + catalog.size());
        var ids = new HashSet<String>();
        for (var entry : catalog) {
            require(ids.add(entry.id()), "duplicate " + entry.id());
            require(entry.basePrice() > 0, "missing price " + entry.id());
            require(entry.recoveryCeiling() >= 0 && entry.recoveryCeiling() < entry.basePrice(),
                    "invalid recovery price " + entry.id());
            require(entry == MasterCityCatalog.find(server, entry.id()), "unreachable " + entry.id());
            ItemStack stack = entry.stack();
            require(!MasterCityCatalog.prohibited(stack), "restricted " + entry.id());
            require(entry.id().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()), "mismatched id");
            stack.shrink(1);
            require(entry.stack().getCount() == 1, "shared item stack");
        }
        coverage.forEach((key, result) -> {
            var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(key));
            if (result.equals("no_item")) require(block.asItem() == Items.AIR, "skipped item " + key);
            else if (!result.equals("prohibited") && !result.equals("disabled"))
                require(ids.contains(result), "missing listing " + key);
        });
        for (String id : List.of("minecraft:stone", "minecraft:oak_door", "minecraft:oak_sign", "minecraft:torch",
                "minecraft:water_bucket", "minecraft:powder_snow_bucket", "minecraft:red_bed", "minecraft:diamond_block",
                "minecraft:budding_amethyst", "create:shaft", "create:track", "create:belt_connector", "create:copper_backtank",
                "create:chocolate_bucket", "create:honey_bucket", "createcityexpansioncore:cargo_router",
                "createcityexpansioncore:city_pylon")) require(ids.contains(id), "missing " + id);
        for (String id : List.of("minecraft:bedrock", "minecraft:barrier", "minecraft:command_block", "minecraft:light",
                "minecraft:elytra", "minecraft:shulker_box", "minecraft:red_shulker_box", "minecraft:spawner",
                "create:creative_motor", "create:creative_fluid_tank", "create:creative_crate", "create:handheld_worldshaper",
                "electroenergetics:creative_battery", "tfmg:creative_generator", "tfmg:debug_cinderblock",
                "azimuth:ponder_coordinate", "createcityexpansioncore:example_block", "create:copper_backtank_placeable")) {
            require(!ids.contains(id), "forbidden listing " + id);
            BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).ifPresent(item ->
                    require(MasterCityCatalog.prohibited(new ItemStack(item)), "trade gate bypass " + id));
        }
        var chest = new ItemStack(Items.CHEST);
        require(!MasterCityCatalog.prohibited(chest), "empty chest refused");
        chest.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.ELYTRA))));
        require(MasterCityCatalog.prohibited(chest), "concealed elytra");
        var parcel = new ItemStack(Items.PAPER);
        parcel.set(AllDataComponents.PACKAGE_CONTENTS, ItemContainerContents.fromItems(List.of(chest)));
        require(MasterCityCatalog.prohibited(parcel), "nested Create box");
        var diamond = MasterCityCatalog.find(server, "minecraft:diamond_block");
        require(diamond.matches("алмазный блок") && diamond.matches("DIAMOND block"), "localized search");
        require(diamond.basePrice() >= 9 * 128, "diamond block underpriced: " + diamond.basePrice());
        require(MasterCityCatalog.find(server, "minecraft:stone").basePrice() == 3, "missing price file");
        require(MasterCityCatalog.find(server, "minecraft:iron_block").basePrice() == 99, "recipe pricing");
        require(MasterCityCatalog.find(server, "minecraft:iron_block").recoveryCeiling() <= 62, "iron resale");
        require(MasterCityCatalog.find(server, "minecraft:oak_planks").recoveryCeiling() == 0, "log conversion");
        require(MasterCityCatalog.find(server, "createcityexpansioncore:mine_controller").basePrice() >= 900,
                "mechanical crafting excluded");
        System.out.println("MASTER_CATALOG_CHECK blocks=" + coverage.size() + " products=" + catalog.size()
                + " prohibited=" + coverage.values().stream().filter("prohibited"::equals).count()
                + " no_item=" + coverage.values().stream().filter("no_item"::equals).count());
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
