package com.example.examplemod.cargo.center;

import com.simibubi.create.AllDataComponents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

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
                "minecraft:amethyst_shard", "minecraft:lapis_lazuli", "minecraft:redstone", "minecraft:quartz",
                "create:shaft", "create:track", "create:belt_connector", "create:copper_backtank",
                "create:chocolate_bucket", "create:honey_bucket", "createcityexpansioncore:cargo_router",
                "createcityexpansioncore:city_pylon")) require(ids.contains(id), "missing " + id);
        var excluded = new HashSet<String>();
        excluded.add("tfmg:oil_deposit");
        for (String mineral : List.of("amethyst", "quartz", "lapis", "redstone")) {
            String mod = mineral.equals("amethyst") ? "minecraft:" : "createcityexpansioncore:";
            excluded.add(mod + "budding_" + mineral);
            excluded.add(mod + mineral + "_cluster");
            for (String stage : List.of("small", "medium", "large")) excluded.add(mod + stage + "_" + mineral + "_bud");
        }
        for (String id : excluded) {
            require(!ids.contains(id) && MasterCityCatalog.find(server, id) == null, "store still offers " + id);
            if (coverage.containsKey(id)) require("prohibited".equals(coverage.get(id)), "wrong exclusion " + id);
        }
        require(!MasterCityCatalog.prohibited(new ItemStack(Items.BUDDING_AMETHYST)), "player trade blocked");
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
        require("create:fluid_pipe".equals(coverage.get("create:glass_fluid_pipe")), "missing pipe alias");
        require(MasterCityCatalog.find(server,"minecraft:iron_ingot").matches("железный слиток"), "ingot search");
        require(MasterCityCatalog.find(server,"create:cardboard").basePrice() < 20, "cardboard fallback");
        require(MasterCityCatalog.find(server,"minecraft:damaged_anvil").basePrice() > 100, "anvil too cheap");
        recipePrices(server);
        procurement(server);
        System.out.println("MASTER_CATALOG_CHECK blocks=" + coverage.size() + " products=" + catalog.size()
                + " prohibited=" + coverage.values().stream().filter("prohibited"::equals).count()
                + " no_item=" + coverage.values().stream().filter("no_item"::equals).count());
    }

    private static long price(MinecraftServer server, String id) {
        var product = MasterCityCatalog.find(server, id);
        require(product != null, "missing " + id);
        return product.basePrice();
    }

    private static void recipePrices(MinecraftServer server) {
        long mushroom = price(server, "minecraft:red_mushroom");
        require(mushroom == 3 && price(server, "minecraft:brown_mushroom") == mushroom, "mushroom price");
        long sheet = price(server, "create:iron_sheet");
        require(sheet == 11, "pressing");
        long beam = price(server, "createcityexpansioncore:structural_beam");
        require(price(server, "createcityexpansioncore:rail_profile") == Math.ceilDiv(beam * 110, 200), "batch yield");
        long belt = price(server, "create:belt_connector") + 4 * price(server, "tfmg:heavy_plate");
        require(price(server, "createcityexpansioncore:shelf_belt") == Math.ceilDiv(belt * 140, 100), "assembly loops");
        require(price(server, "create:sturdy_sheet") == Math.ceilDiv((price(server, "create:powdered_obsidian") + 5) * 110, 100),
                "half bucket of lava");
        require(price(server, "createbigcannons:steel_cannon_chamber") > price(server, "createbigcannons:steel_cannon_barrel"),
                "cannon layer costs");
        for (var color : DyeColor.values()) {
            require(price(server, "create:" + color.getName() + "_toolbox") == price(server, "create:brown_toolbox"),
                    "toolbox colour discount");
        }
        if (BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("simulated:red_portable_engine"))) {
            long assembly = Math.ceilDiv(sheet * 180 * 2, 100); // Eight loops at 50% success.
            long engine = Math.ceilDiv((price(server, "minecraft:blast_furnace") + sheet + assembly) * 110, 100);
            for (var color : DyeColor.values())
                require(price(server, "simulated:" + color.getName() + "_portable_engine") == engine, "engine " + color);
        }
        if (BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("travelersbackpack:warden"))) {
            long copy = Math.ceilDiv((7 * price(server, "minecraft:diamond") + price(server, "minecraft:cobbled_deepslate")) * 110, 100);
            long warden = price(server, "travelersbackpack:standard") + 7 * 120 + copy;
            require(price(server, "travelersbackpack:warden") == Math.ceilDiv(warden * 110, 100), "template duplication");
            require(price(server, "travelersbackpack:netherite") > price(server, "travelersbackpack:diamond")
                    + price(server, "minecraft:netherite_ingot"), "smithing upgrade");
        }
    }

    private static void procurement(MinecraftServer server) {
        var b = new MasterCityTradeBook(new MasterCityTradeBook.Accounts() {
            public long maximum() { return 1_000_000; }
            public void dirty() {}
        });
        b.time(1_000_000L,1);
        b.bind(new MasterCityTradeBook.Binding(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),
                new CargoInfrastructure.Location(ResourceLocation.parse("minecraft:overworld"),net.minecraft.core.BlockPos.ZERO),
                UUID.randomUUID()),null);
        b.configureBudget(4000,null);
        MasterStoreContracts.refresh(server,b);
        require(b.policies().isEmpty(),"disabled trade");
        b.enabled(true,null);
        MasterStoreContracts.refresh(server,b);
        var plan = MasterStoreReserves.get(server);
        require(b.policies().size() == 8 && b.store.demand(b.now()).isEmpty(),"cold start procurement");
        long reserved = 0;
        for (var p : b.policies()) {
            var e = MasterCityCatalog.find(server,p.item().getString("id"));
            require(plan.targets().containsKey(e.id()) && b.bidCeiling(p) <= e.recoveryCeiling(), "unsafe bid");
            require(p.demand(p.target()-1,1,0) == 0 && p.demand(0,0,p.dailyQuota()) == 0, "overstock");
            reserved += b.bidCeiling(p)*p.batch()+p.maximumFreight();
        }
        require(reserved <= 1000,"reserve budget");
        var first = b.policies().getFirst();
        b.policy(first,null);
        var second = b.policies().get(1);
        var contract = b.createContract(UUID.randomUUID(),second.id(),second.batch(),"test",b.now()+60000,null);
        b.store.volume("minecraft:diamond",10,b.now(),128,0);
        MasterStoreContracts.refresh(server,b);
        require(!b.store.automatic.contains(first.id()) && b.policy(first.id()).orElseThrow().equals(first),"manual rule replaced");
        require(b.open(second.id()).orElseThrow().equals(contract),"active contract replaced");
        require(b.policies().stream().anyMatch(p -> "minecraft:diamond".equals(p.item().getString("id"))),
                "sale-driven demand lost");
        var q = new CompoundTag();
        q.putBoolean("Wanted",true);
        q.putString("Product","minecraft:iron_ingot");
        var cart = new ListTag();
        var line = new CompoundTag();
        line.putString("Id","minecraft:stone");
        line.putLong("Price",9999);
        cart.add(line);
        for (String id : List.of("tfmg:oil_deposit", "minecraft:budding_amethyst", "createcityexpansioncore:quartz_cluster")) {
            var stale = new CompoundTag();
            stale.putString("Id", id);
            cart.add(stale);
        }
        q.put("Cart",cart);
        var response = new CompoundTag();
        MasterStorePrices.list(server,b,q,response);
        require(response.getList("CartPrices",10).size() == 1, "price returned for excluded product");
        require(response.getInt("Total")==1 && response.getList("Rows",10).getCompound(0).getUUID("Contract").equals(contract.id()),
                "wrong procurement filter");
        require(response.getCompound("ProductRow").getLong("Price")==10
                && response.getList("CartPrices",10).getCompound(0).getLong("Price")==3,"off-page cart prices");
        var override = plan.merge(com.google.gson.JsonParser.parseString(
                "{\"slots\":0,\"targets\":{\"minecraft:iron_ingot\":0}}").getAsJsonObject());
        require(override.slots()==0 && !override.targets().containsKey("minecraft:iron_ingot"),"datapack override");
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
