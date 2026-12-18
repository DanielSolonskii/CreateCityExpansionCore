package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import com.simibubi.create.content.logistics.packagePort.postbox.PostboxBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class CargoEquipmentFeedback {
    private CargoEquipmentFeedback() {}

    private static Component message(String key, Object... args) {
        return Component.translatable("ccec.center.equipment." + key, args);
    }

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        if (stack.isEmpty()) return;
        String key;
        if (stack.is(CargoBlocks.ROUTER_ITEM.get())) key = "router";
        else if (stack.is(CargoBlocks.TICKER_ITEM.get())) key = "ticker";
        else if (stack.is(CargoBlocks.PICKUP_ITEM.get())) key = "pickup";
        else if (stack.is(CargoBlocks.CUSTOMS_BUFFER_ITEM.get())) key = "customs";
        else return;
        event.getToolTip().add(Component.translatable("ccec.center.equipment.tip." + key)
                .withStyle(ChatFormatting.GRAY));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void inspect(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getHand() != InteractionHand.MAIN_HAND
                || !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()
                || event.getUseBlock() == TriState.FALSE || player.isShiftKeyDown()
                || CenterEquipmentSelection.session(player) != null) return;
        var block = player.serverLevel().getBlockEntity(event.getPos());
        Component status;
        if (block instanceof CargoRouterBlockEntity router) status = router(player, router);
        else if (block instanceof CargoTickerBlockEntity ticker) status = ticker(player, ticker);
        else if (block instanceof MasterCityCustomsBufferBlockEntity buffer) status = customs(player, buffer);
        else return;
        player.sendSystemMessage(status);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private static Component router(ServerPlayer player, CargoRouterBlockEntity router) {
        var server = player.getServer();
        var point = CargoPointRegistry.get(server).pointForRouter(router.reference()).orElse(null);
        if (point == null) return message("router_unbound", Component.keybind("key.createcityexpansioncore.logistics"));
        if (!CenterView.visiblePoint(player, point.id())) return message("private");
        var pos = router.getBlockPos().above();
        var level = player.serverLevel();
        Component next;
        if (!(level.getBlockEntity(pos) instanceof PostboxBlockEntity box)) next = message("postbox_missing");
        else if (!box.acceptsPackages || !CargoAddress.postboxFilter(point.id()).equals(box.getFilterString()))
            next = message("postbox_filter");
        else if (CargoLineRegistry.get(server).stations().entrySet().stream()
                .filter(entry -> entry.getValue().equals(point.id()))
                .map(entry -> CargoRailConnections.station(server, entry.getKey()))
                .noneMatch(station -> station != null && CargoInfrastructure.stationPostbox(server, router.reference(), station.station()) != null))
            next = message("station_link");
        else next = message("rail_connected");
        int occupied = 0;
        for (int slot = 0; slot < CargoRouterBlockEntity.SLOTS; slot++) {
            if (!router.inputHandler().getStackInSlot(slot).isEmpty()) occupied++;
        }
        return message("router_status", point.name(), occupied, CargoRouterBlockEntity.SLOTS, next);
    }

    private static Component ticker(ServerPlayer player, CargoTickerBlockEntity ticker) {
        var server = player.getServer();
        var location = new CargoInfrastructure.Location(player.level().dimension().location(), ticker.getBlockPos());
        for (var warehouse : CargoWarehouseRegistry.get(server).all()) {
            if (!warehouse.ticker().equals(location)) continue;
            if (!CargoWarehouseRegistry.permits(player, warehouse)) return message("private");
            if (CargoWarehouseRegistry.ticker(server, warehouse) != ticker) return message("ticker_replaced", warehouse.name());
            if (!com.simibubi.create.Create.LOGISTICS.logisticsNetworks.containsKey(warehouse.network()))
                return Component.translatable("ccec.center.journey.check.network_pending");
            if (!CargoWarehouseRegistry.nativeAuthorized(server, warehouse)) return message("ticker_denied", warehouse.name());
            var point = CargoPointRegistry.find(server, warehouse.point()).orElse(null);
            return message("ticker_connected", warehouse.name(), point == null ? message("missing_point") : point.name(),
                    Component.keybind("key.createcityexpansioncore.logistics"));
        }
        return message("ticker_register", Component.keybind("key.createcityexpansioncore.logistics"));
    }

    private static Component customs(ServerPlayer player, MasterCityCustomsBufferBlockEntity buffer) {
        if (!player.hasPermissions(2)) return message("customs_public");
        var book = MasterCityTradeService.book(player.getServer());
        var binding = book.binding();
        if (binding == null || !buffer.instanceId().equals(binding.bufferInstance())) return message("customs_bind");
        if (buffer.buffer().locked()) return message("customs_locked");
        return message(book.enabled() ? "customs_ready" : "customs_paused");
    }
}
