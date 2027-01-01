package com.example.examplemod.city;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class ProductionReputationGameTest {
    @GameTest(template = "auger_empty")
    public static void zincByproductAndMilitaryStock(GameTestHelper test) {
        var registries = test.getLevel().registryAccess();
        var powder = new ItemStack(Items.GUNPOWDER, 64);
        var propellant = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("tfmg:thermite_powder")), 2);
        var cause = ReputationRules.Cause.PROPELLANT;
        test.assertTrue(ReputationProduction.classify(powder) == null, "Zinc washing must not incur a penalty");
        test.assertTrue(ReputationProduction.classify(propellant) == cause
                && ReputationProduction.artillery("powder_charge") == cause, "Military propellants still count");

        var inventory = new ListTag();
        inventory.add(powder.save(registries));
        inventory.add(propellant.save(registries));
        var player = new CompoundTag();
        player.put("Inventory", inventory);
        var total = new MilitaryInventory.Total();
        new MilitaryInventory(registries).player(player, total);
        test.assertTrue(total.count == 2 && total.points == 2 * ReputationRules.cost(cause),
                "Only military propellants count towards initial stock");

        var previous = ReputationRules.ITEMS.get();
        try {
            ReputationRules.ITEMS.set(List.of("minecraft:gunpowder=propellant"));
            test.assertTrue(ReputationProduction.classify(powder) == cause, "Explicit server override was ignored");
        } finally {
            ReputationRules.ITEMS.set(previous);
        }
        test.succeed();
    }
}
