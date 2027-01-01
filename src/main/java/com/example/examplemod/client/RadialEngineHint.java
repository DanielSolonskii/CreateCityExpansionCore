package com.example.examplemod.client;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

@EventBusSubscriber(modid="createcityexpansioncore", value=Dist.CLIENT)
public final class RadialEngineHint {
    private static final ResourceKey<Item> ENGINE = ResourceKey.create(Registries.ITEM,
            ResourceLocation.parse("tfmg:radial_engine"));

    @SubscribeEvent public static void tooltip(ItemTooltipEvent event) {
        if (!event.getItemStack().getItemHolder().is(ENGINE)) return;
        event.getToolTip().add(Component.translatable("ccec.radial.fuel").withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.translatable("ccec.radial.air").withStyle(ChatFormatting.AQUA));
    }
}
