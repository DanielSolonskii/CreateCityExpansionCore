package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.CargoDeliveryReceipts;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Per-world, session-only reminders. Read current evidence when the recipient is online. */
@EventBusSubscriber(modid="createcityexpansioncore")
final class CargoAlerts {
    private record Pending(UUID id, boolean store) {}
    private final Map<UUID,LinkedHashSet<Pending>> inbox = new HashMap<>();

    void changed(CargoShipmentRegistry.Shipment shipment) {
        switch (shipment.stage()) {
            case DELIVERED, BLOCKED, FAILED -> enqueue(shipment.creator(),new Pending(shipment.id(),false));
            default -> { }
        }
    }

    void storeProblem(CompoundTag order) {
        enqueue(order.getUUID("Buyer"),new Pending(order.getUUID("Id"),true));
    }

    private void enqueue(UUID owner, Pending notice) {
        var queue = inbox.computeIfAbsent(owner, ignored -> new LinkedHashSet<>());
        queue.add(notice);
        if (queue.size() > 64) queue.removeFirst();
    }

    @SubscribeEvent public static void flush(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() % 20 != 0 || server.getPlayerCount() == 0) return;
        var registry = CargoShipmentRegistry.get(server);
        var alerts = registry.alerts;
        if (alerts.inbox.isEmpty()) return;
        for (var player : server.getPlayerList().getPlayers()) {
            var queue = alerts.inbox.get(player.getUUID());
            if (queue == null) continue;
            var notice = queue.removeFirst();
            if (queue.isEmpty()) alerts.inbox.remove(player.getUUID());
            deliver(player,registry,notice);
        }
    }

    private static void deliver(ServerPlayer player, CargoShipmentRegistry registry, Pending notice) {
        var server = player.getServer();
        String number = notice.id.toString().substring(0,8);
        if (notice.store) {
            var order = MasterCityTradeService.book(server).store.orders.get(notice.id);
            if (order == null || !player.getUUID().equals(order.getUUID("Buyer")) || !order.contains("Problem")
                    || Set.of("master_train_busy","master_import_wait").contains(order.getString("Problem"))) return;
            player.sendSystemMessage(Component.translatable("ccec.center.alert.order",number,order.getString("Destination"))
                    .withStyle(ChatFormatting.GOLD));
            return;
        }
        var shipment = registry.find(notice.id).orElse(null);
        if (shipment == null || !player.getUUID().equals(shipment.creator())) return;
        boolean failed = switch (shipment.stage()) {
            case FAILED, BLOCKED -> true;
            default -> false;
        };
        if (!failed && shipment.stage()!=CargoShipmentRegistry.Stage.DELIVERED
                && shipment.stage()!=CargoShipmentRegistry.Stage.COMPLETED) return;
        int units = !failed && shipment.pickup()
                ? CargoDeliveryReceipts.get(server).waitingUnits(player.getUUID(),notice.id) : shipment.quantity();
        if (units <= 0) return;
        String key = failed ? "failed" : shipment.pickup() ? "pickup" : "delivered";
        player.sendSystemMessage(Component.translatable("ccec.center.alert."+key,number,
                shipment.type().getHoverName(),units).withStyle(failed ? ChatFormatting.GOLD : ChatFormatting.GREEN));
    }
}
