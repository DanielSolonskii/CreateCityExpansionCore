package com.example.examplemod.event;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

import java.util.Set;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class CannonSalvage {
    private static final Set<String> FINISHED = Set.of(
            "nethersteel_cannon_barrel", "built_up_nethersteel_cannon_barrel",
            "nethersteel_cannon_chamber", "built_up_nethersteel_cannon_chamber",
            "thick_nethersteel_cannon_chamber", "nethersteel_screw_breech");
    private static final ResourceLocation SCRAP = ResourceLocation.parse("createbigcannons:nethersteel_nugget");

    @SubscribeEvent
    public static void onDrops(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer player) || player.isFakePlayer() || player.isCreative()) return;
        var block = event.getState().getBlock();
        var id = BuiltInRegistries.BLOCK.getKey(block);
        if (!id.getNamespace().equals("createbigcannons") || !FINISHED.contains(id.getPath())
                || !event.getTool().isCorrectToolForDrops(event.getState())) return;
        // Replace CBC's scrap in place. Keep any contents and respect cancelled/empty loot.
        for (var drop : event.getDrops()) {
            if (SCRAP.equals(BuiltInRegistries.ITEM.getKey(drop.getItem().getItem()))) {
                drop.setItem(new ItemStack(block));
                return;
            }
        }
    }
}
