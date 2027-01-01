package com.example.examplemod.client;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.block.CityPylonBlockEntity;
import com.example.examplemod.city.CityPylonItemData;
import com.example.examplemod.city.CityRelocation;
import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.onboarding.FoundingPlan;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Client observations only. An inactive pylon is a reason to check its form, never a claim. */
public final class FoundingInventory {
    private FoundingInventory() {}
    private static BlockPos lastPylon;

    public static Item ingredient(char code) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(FoundingPlan.INGREDIENTS.get(code)));
    }

    static void reset() { lastPylon = null; }

    static void observe(Minecraft mc) {
        if (mc.player.containerMenu instanceof CityPylonMenu menu && !menu.hasCity()) {
            lastPylon = menu.getPylonPos();
        } else if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && mc.level.getBlockState(hit.getBlockPos()).is(CreateCityExpansionCore.CITY_PYLON.get())) {
            lastPylon = hit.getBlockPos();
        }
    }

    static boolean placed(Minecraft mc) {
        return lastPylon != null && mc.player.distanceToSqr(lastPylon.getCenter()) <= 64
                && mc.level.getBlockEntity(lastPylon) instanceof CityPylonBlockEntity pylon && !pylon.isActive();
    }

    static boolean hasPylon(Minecraft mc) {
        var inventory = mc.player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            if (stack.is(CreateCityExpansionCore.CITY_PYLON_ITEM.get())
                    && !CityRelocation.containsTicket(stack) && CityPylonItemData.read(stack).isEmpty()) return true;
        }
        return false;
    }

    public static FoundingPlan read(Minecraft mc) {
        var inventory = mc.player.getInventory();
        return new FoundingPlan(inventory.countItem(Items.IRON_INGOT), inventory.countItem(Items.REDSTONE),
                inventory.countItem(Items.QUARTZ), inventory.countItem(ingredient('I')), inventory.countItem(ingredient('Q')),
                hasPylon(mc), placed(mc), OnboardingClient.hasCity());
    }
}
