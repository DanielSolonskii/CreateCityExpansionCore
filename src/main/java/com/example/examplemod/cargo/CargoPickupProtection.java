package com.example.examplemod.cargo;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class CargoPickupProtection {
    private CargoPickupProtection() {}

    public static boolean locked(ServerLevel level, BlockPos pos) {
        if (!level.getBlockState(pos).is(CargoBlocks.PICKUP.get())) return false;
        var dimension = level.dimension().location();
        return CargoDeliveryReceipts.get(level.getServer()).hasWaiting(dimension, pos, false)
                || com.example.examplemod.cargo.center.CargoShipmentRegistry.get(level.getServer()).hasActivePickup(dimension, pos);
    }

    @SubscribeEvent public static void breaking(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !locked(level, event.getPos())) return;
        event.setCanceled(true);
        if (event.getPlayer() instanceof ServerPlayer player) {
            player.displayClientMessage(Component.translatable("ccec.center.error.pickup_waiting_orders"), true);
        }
    }

    @SubscribeEvent public static void exploding(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level) {
            event.getAffectedBlocks().removeIf(pos -> locked(level, pos));
        }
    }
}
