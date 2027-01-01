package com.example.examplemod.event;

import com.example.examplemod.mixin.disc.WornBackpackAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class WardenBackpackHealth {
    private static final ResourceLocation HEALTH = ResourceLocation.parse("travelersbackpack:warden_backpack_max_health");
    private static final ResourceLocation WARDEN = ResourceLocation.parse("travelersbackpack:warden");
    private static final ResourceLocation ENABLED = ResourceLocation.parse("travelersbackpack:ability_enabled");

    // The backpack mod's removal flag is shared by all players and can miss direct swaps.
    // Run before its normal removal so we can also clamp current health on unequip.
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void afterEquipment(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var health = player.getAttribute(Attributes.MAX_HEALTH);
        if (health == null || !health.hasModifier(HEALTH)) return;
        if (ModList.get().isLoaded("travelersbackpack")) {
            var worn = WornBackpackAccess.ccec$worn(player);
            var enabled = BuiltInRegistries.DATA_COMPONENT_TYPE.get(ENABLED);
            if (WARDEN.equals(BuiltInRegistries.ITEM.getKey(worn.getItem()))
                    && (enabled == null || !Boolean.FALSE.equals(worn.get(enabled)))) return;
        }
        health.removeModifier(HEALTH);
        if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
    }
}
