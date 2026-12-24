package com.example.examplemod.cargo.center;

import com.example.examplemod.economy.EconomyManager;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.*;

import static com.example.examplemod.cargo.center.MasterCityTradeService.*;
import static com.example.examplemod.cargo.center.MasterStoreBook.legs;
import static com.example.examplemod.cargo.center.CargoCommerceBook.State;

/** Private, paid consignments. The public offer board never sees an unclaimed imported stack. */
@EventBusSubscriber(modid="createcityexpansioncore")
final class MasterStoreDelivery {
    private MasterStoreDelivery() {}

    static void reserve(MinecraftServer s, CompoundTag order,List<CargoRoutePlanner.Route> routes) {
        var b = book(s);
        var economy = EconomyManager.get(s.overworld());
        var cargo = economy.cargo();
        var buyer = OwnerRef.player(order.getUUID("Buyer"));
        if (b.store.active.size() >= 128 || b.store.active.stream().map(b.store.orders::get)
                .filter(o -> o.getUUID("Buyer").equals(buyer.id())).count() >= 8)
            throw new IllegalArgumentException("master_store_busy");
        if (economy.accounts().balance(buyer) < order.getLong("Total")) throw new IllegalArgumentException("insufficient_cr");
        var reserved = new ArrayList<UUID>();
        economy.roadTolls().captureLegacy(cargo.orders());
        try {
            for (int i=0; i<routes.size(); i++) {
                var route = MasterStoreConvoy.assign(order,i,routes.get(i));
                var part = legs(order).getCompound(i);
                UUID id = MasterStoreConvoy.shipment(order,i);
                if (cargo.order(id).isPresent()) throw new IllegalArgumentException("delivery_quote_changed");
                part.putUUID("Shipment",id);
                int units = part.getInt("Quantity");
                cargo.reserve(id,buyer,payer(),id,null,units,Math.multiplyExact(part.getLong("Price"),units),
                        CargoFulfillment.fees(s,route));
                reserved.add(id);
                CargoFulfillment.configureDispatch(s,id,route);
                economy.roadTolls().reserveTrip(id,buyer,route.trip().getLong("Tolls"),route.trip());
            }
            b.store.add(order);
            b.note(buyer.id(),"STORE",order.getUUID("Id")+" / "+order.getLong("Total")+" CR");
        } catch (RuntimeException failed) {
            for (var id : reserved) {
                cargo.refundUnattempted(id);
                economy.roadTolls().finishTrip(id);
            }
            throw failed;
        }
    }

    static boolean owns(MasterCityTradeBook b,CargoCommerceBook.Order escrow,CargoWarehouseRegistry.Warehouse w,OwnerRef owner) {
        if (escrow.offer()!=null || !escrow.seller().equals(payer()) || b.binding()==null
                || !w.id().equals(b.binding().warehouse()) || !owner.equals(new OwnerRef(OwnerRef.Kind.CITY,b.binding().city()))) return false;
        for (var key : b.store.active) for (Tag tag : legs(b.store.orders.get(key)))
            if (((CompoundTag)tag).getUUID("Shipment").equals(escrow.id())) return true;
        return false;
    }

    static int reserved(MinecraftServer s,CargoWarehouseRegistry.Warehouse w,ItemStack item) {
        var b = book(s);
        if (b.binding()==null || !b.binding().warehouse().equals(w.id()) || b.store.active.isEmpty()) return 0;
        var type = item.copyWithCount(1).save(s.registryAccess());
        int count = 0;
        for (var key : b.store.active) for (Tag tag : legs(b.store.orders.get(key))) {
            var part = (CompoundTag)tag;
            if (!part.getBoolean("Done") && !part.getBoolean("Sent") && type.equals(part.get("Item")))
                count += part.getInt("Quantity");
        }
        return count;
    }

    static int free(MinecraftServer s,CargoWarehouseRegistry.Warehouse w,ItemStack item) {
        return Math.max(0,CargoFulfillment.available(s,w,item)-listed(s,w,item));
    }

    private static int listed(MinecraftServer s,CargoWarehouseRegistry.Warehouse w,ItemStack item) {
        long count = 0;
        var type = item.copyWithCount(1).save(s.registryAccess());
        for (var offer : EconomyManager.get(s.overworld()).cargo().mapCandidates(Integer.MAX_VALUE))
            if (offer.warehouse().equals(w.id()) && offer.item().equals(type)) count += offer.remaining();
        return (int)Math.min(count,Integer.MAX_VALUE);
    }

    private static int physical(MinecraftServer s,CargoWarehouseRegistry.Warehouse w,ItemStack item,CompoundTag basket) {
        ensureSourceReady(s,w);
        long stock = (long)stock(s,w,item) - listed(s,w,item);
        for (var shipment : CargoShipmentRegistry.get(s).active())
            if (shipment.sourceWarehouse().equals(w.id()) && shipment.matchesItem(item))
                stock -= CargoFulfillment.outstanding(s,shipment);
        // A later order must not take the previous customer's unlocked but still unpackaged import.
        var type = item.copyWithCount(1).save(s.registryAccess());
        var store = book(s).store;
        for (var older : store.orders.values()) {
            if (older == basket) break;
            if (older.getBoolean("Closed")) continue;
            for (Tag tag : legs(older)) {
                var previous = (CompoundTag)tag;
                if (!previous.getBoolean("Done") && !previous.getBoolean("Sent") && type.equals(previous.get("Item")))
                    stock -= previous.getInt("Quantity");
            }
        }
        return (int)Math.max(0,stock);
    }

    @SubscribeEvent public static void onTick(ServerTickEvent.Post event) {
        var s = event.getServer();
        if (s.overworld().getGameTime()%10 != 0) return;
        var b = book(s);
        if (b.store.active.isEmpty()) return;
        // Limit inventory scans, routing and disk work. Rotate pending baskets so a busy train never stops the queue.
        var id = b.store.active.removeFirst();
        b.store.active.add(id);
        var order = b.store.orders.get(id);
        try {
            advance(s,order);
            if (order.contains("Problem")) { order.remove("Problem"); b.changed(); }
        } catch (IllegalArgumentException | NoSuchElementException | ArithmeticException problem) {
            String message = Objects.toString(problem.getMessage(),"master_import_wait");
            if (!order.getString("Problem").equals(message)) {
                order.putString("Problem",message);
                b.changed();
                // Once dispatched the shipment registry reports its own failures.
                if (!message.equals("master_train_busy") && !message.equals("master_import_wait")) {
                    for (Tag raw : legs(order)) {
                        var part = (CompoundTag)raw;
                        if (part.getBoolean("Done")) continue;
                        if (!part.getBoolean("Sent"))
                            CargoShipmentRegistry.get(s).alerts.storeProblem(order);
                        break;
                    }
                }
            }
        }
    }

    private record Dispatch(CompoundTag part, CargoWarehouseRegistry.Warehouse source, CargoWarehouseRegistry.Warehouse target,
                            OwnerRef buyer, ItemStack type, CargoRoutePlanner.Route route) {}

    private static void advance(MinecraftServer s,CompoundTag order) {
        var b = book(s);
        var economy = EconomyManager.get(s.overworld());
        var registry = CargoShipmentRegistry.get(s);
        var pending = new ArrayList<Dispatch>();
        int index = -1;
        for (Tag raw : legs(order)) {
            index++;
            var part = (CompoundTag)raw;
            if (part.getBoolean("Done")) continue;
            var id = part.getUUID("Shipment");
            var escrow = economy.cargo().order(id).orElseThrow();
            var shipment = registry.find(id).orElse(null);
            if (escrow.state()==State.REFUNDED || escrow.state()==State.CANCELLED || escrow.state()==State.SETTLED) {
                if (!economy.roadTolls().tripClosed(id)) return;
                int delivered = shipment == null ? 0 : shipment.delivered();
                if (escrow.state()==State.SETTLED && delivered != part.getInt("Quantity"))
                    throw new IllegalArgumentException("master_import_reconciliation_required");
                // Complete all checks that can fail before applying the volume exactly once.
                if (part.getBoolean("Released")) buffer(s).buffer().retire(part.getUUID("Receipt"));
                if (delivered>0) {
                    b.store.volume(part.getString("Id"),delivered,b.now(),part.getLong("Price"),0);
                    part.putInt("Delivered",delivered);
                }
                part.putBoolean("Done",true);
                b.changed();
                continue;
            }
            if (shipment != null) {
                if (!part.getBoolean("Sent")) { part.putBoolean("Sent",true); b.changed(); }
                if (shipment.stage()==CargoShipmentRegistry.Stage.BLOCKED || escrow.state()==State.BLOCKED)
                    throw new IllegalArgumentException(shipment.problem());
                return;
            }
            if (part.getBoolean("Sent") || escrow.state()!=State.HELD)
                throw new IllegalArgumentException("master_import_reconciliation_required");
            var source = warehouse(s);
            var target = CargoWarehouseRegistry.get(s).find(order.getUUID("Target")).orElseThrow();
            validate(s,order,source,target,escrow.payer());
            var item = ItemStack.parseOptional(s.registryAccess(),part.getCompound("Item"));
            if (MasterCityCatalog.prohibited(item)) throw new IllegalArgumentException("master_item_forbidden");
            int quantity = part.getInt("Quantity");
            int lack = quantity-physical(s,source,item,order);
            if (!part.getBoolean("Released") && (part.hasUUID("Receipt") || lack>0)) {
                receive(s,part,item,lack);
                return;
            }
            if (lack>0) throw new IllegalArgumentException("master_import_wait");
            var plan = economy.roadTolls().trip(id).orElseThrow().getCompound("Plan");
            var route = CargoRoutePlanner.plan(s,escrow.payer(),source.point(),target.point(),
                    CargoRoutePlanner.Preference.CHEAPEST,"CHARTER",quantity,item)
                    .orElseThrow(() -> new IllegalArgumentException("master_train_busy"));
            var now = route.trip();
            if (order.getBoolean("Pickup")) {
                now.putBoolean("Pickup",true); now.put("Counter",order.getCompound("Inventory").copy());
                route = new CargoRoutePlanner.Route(route.legs(),route.price(),now);
            }
            route = MasterStoreConvoy.assign(order,index,route);
            if (!plan.equals(route.trip())) throw new IllegalArgumentException("delivery_quote_changed");
            if (part.hasUUID("Receipt") && !buffer(s).buffer().durable(part.getUUID("Receipt")))
                throw new IllegalArgumentException("master_import_reconciliation_required");
            pending.add(new Dispatch(part,source,target,escrow.payer(),item,route));
            if (!order.getBoolean("Joint")) break;
        }
        if (!pending.isEmpty()) {
            var created = new ArrayList<CargoShipmentRegistry.Shipment>();
            try {
                for (var dispatch : pending) {
                    var part = dispatch.part();
                    var value = registry.create(s,part.getUUID("Shipment"),order.getUUID("Buyer"),dispatch.buyer(),
                            dispatch.source(),dispatch.target(),dispatch.type(),part.getInt("Quantity"),dispatch.route());
                    created.add(value);
                    part.putBoolean("Sent",true);
                }
                CargoFulfillment.prepareDispatch(s,created.getFirst());
            } catch (RuntimeException failed) {
                for (var value : created) registry.rejectBeforeDispatch(value,"charter_dispatch_blocked");
                for (var dispatch : pending) if (!dispatch.part().getBoolean("Sent")) {
                    var absent = dispatch.part().getUUID("Shipment");
                    economy.cargo().refundUnattempted(absent);
                    economy.roadTolls().finishTrip(absent);
                }
                throw new IllegalArgumentException("delivery_quote_changed",failed);
            } finally { b.changed(); }
            return;
        }
        b.store.finish(order.getUUID("Id"));
        b.changed();
    }

    private static void validate(MinecraftServer s,CompoundTag order,CargoWarehouseRegistry.Warehouse source,
                                 CargoWarehouseRegistry.Warehouse target,OwnerRef payer) {
        var binding = book(s).binding();
        var access = CargoWarehouseRegistry.access(s,target);
        var receiver = CargoWarehouseRegistry.receivingInventory(s,target);
        boolean pickup = order.getBoolean("Pickup");
        if (!binding.bufferInstance().equals(order.getUUID("Buffer")) || !binding.city().equals(order.getUUID("City"))
                || !source.id().equals(order.getUUID("Source")) || source.point().equals(target.point())
                || target.receiver()==null || !target.receiver().save().equals(order.get("Receiver"))
                || receiver==null || !receiver.save().equals(order.get("Inventory"))
                || pickup != CargoWarehouseRegistry.isPickup(s,receiver) || !access.owner().save().equals(order.get("Owner"))
                || (pickup ? !CargoWarehouseRegistry.get(s).publishedPickup(target.id()) : !CargoOwners.permits(s,payer,access)))
            throw new IllegalArgumentException("master_receiving_changed");
    }

    /** Persist the intent before materialising a stack. On recovery only the original receipt can unlock it. */
    private static void receive(MinecraftServer s,CompoundTag part,ItemStack item,int lack) {
        var b = book(s);
        var be = buffer(s);
        var customs = be.buffer();
        if (!part.hasUUID("Receipt")) {
            var rule = MasterStorePrices.rules(b).get(part.getString("Id"));
            String key = part.getString("Id");
            if (customs.capacity(item.copyWithCount(lack)) != lack)
                throw new IllegalArgumentException("master_buffer_full_or_locked");
            var id = stable("store-import/"+part.getUUID("Shipment"));
            b.chargeImport(rule,key,lack);
            part.putUUID("Receipt",id); part.putInt("Import",lack);
            s.overworld().getDataStorage().save();
            net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
            customs.create(id,item.copyWithCount(lack),part.getCompound("Item"));
        }
        var id = part.getUUID("Receipt");
        if (!MasterCityImportReceipts.matches(customs.receipt(id),id,part.getCompound("Item"),part.getInt("Import")))
            throw new IllegalArgumentException("master_import_reconciliation_required");
        if (!customs.durable(id)) {
            customs.durable(id,true); be.setChanged();
            try {
                ((net.minecraft.server.level.ServerLevel)be.getLevel()).getChunkSource().save(true);
                net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
            } catch (RuntimeException failure) { customs.durable(id,false); throw failure; }
        }
        customs.release(id);
        part.putBoolean("Released",true);
        b.imported(part.getInt("Import"));
    }

    static void cancel(ServerPlayer actor,UUID key) {
        var s = actor.serverLevel().getServer();
        var b = book(s);
        var order = b.store.orders.get(key);
        if (order!=null && order.getBoolean("Air")) throw new IllegalArgumentException("shipment_not_cancellable");
        if (order==null || !order.getUUID("Buyer").equals(actor.getUUID())) throw new IllegalArgumentException("master_order_unknown");
        var economy = EconomyManager.get(s.overworld());
        if (order.getBoolean("Joint") && legs(order).stream().anyMatch(t -> ((CompoundTag)t).getBoolean("Sent")))
            throw new IllegalArgumentException("shipment_not_cancellable");
        // Check the whole basket first. An intent saved just before a crash can have no matching physical receipt.
        // Return only untouched escrow: no shipment exists, no parcel has left, and the intent is never replayed.
        for (Tag raw : legs(order)) {
            var part = (CompoundTag)raw;
            if (part.getBoolean("Done") || !part.hasUUID("Receipt") || part.getBoolean("Released")) continue;
            var id = part.getUUID("Receipt");
            var customs = buffer(s).buffer();
            if (customs.locked() || !customs.receipt(id).isEmpty() || part.getBoolean("Sent")
                    || CargoShipmentRegistry.get(s).find(part.getUUID("Shipment")).isPresent())
                throw new IllegalArgumentException("master_import_reconciliation_required");
            b.note(actor.getUUID(),"STORE_INTENT_CANCEL",id.toString());
        }
        for (Tag raw : legs(order)) {
            var part = (CompoundTag)raw;
            if (part.getBoolean("Done")) continue;
            var id = part.getUUID("Shipment");
            var state = economy.cargo().order(id).orElseThrow().state();
            if (state==State.CANCELLED || state==State.REFUNDED || state==State.SETTLED) continue;
            if (CargoShipmentRegistry.get(s).find(id).isPresent()) CargoFulfillment.cancel(actor,id);
            else {
                if (part.getBoolean("Sent") || !economy.cargo().refundUnattempted(id))
                    throw new IllegalArgumentException("shipment_not_cancellable");
                economy.roadTolls().finishTrip(id);
            }
        }
        advance(s,order);
    }

    /** Include completed legs, too. The active Shipment marker alone is only for tracking on the map. */
    static ListTag cartWithShipments(CompoundTag order) {
        var cart = order.getList("Cart",Tag.TAG_COMPOUND).copy();
        for (Tag raw : cart) {
            var line = (CompoundTag)raw;
            var shipments = new ListTag();
            for (Tag leg : legs(order)) {
                var part = (CompoundTag)leg;
                if (line.getString("Id").equals(part.getString("Id")))
                    shipments.add(NbtUtils.createUUID(part.getUUID("Shipment")));
            }
            if (!shipments.isEmpty()) line.put("Shipments",shipments);
        }
        return cart;
    }

    static void list(MinecraftServer s,UUID actor,CompoundTag request,CompoundTag reply) {
        var b = book(s);
        var mine = b.store.orders.sequencedValues().reversed().stream().filter(o -> actor.equals(o.getUUID("Buyer"))).toList();
        var receipts = com.example.examplemod.cargo.CargoDeliveryReceipts.get(s);
        var waiting = receipts.waitingOrders(actor);
        int page = Math.clamp(request.getInt("Page"),0,Math.max(0,(mine.size()-1)/12));
        var rows = new ListTag();
        for (var order : mine.subList(page*12,Math.min(mine.size(),page*12+12))) {
            var row = new CompoundTag();
            for (String key : List.of("Id","Total","Created","Destination","Problem","Joint","Pickup"))
                if (order.contains(key)) row.put(key,order.get(key).copy());
            row.put("Cart",cartWithShipments(order));
            if (order.getBoolean("Air")) {
                row.putBoolean("Air",true);
                row.putInt("Delivered",order.getInt("Delivered"));
                row.putString("Status",order.getBoolean("Refunded") ? "CANCELLED" :
                        order.getBoolean("Closed") ? "DELIVERED" : order.getBoolean("Landed") ? "AIR_READY" : "AIR_TRAVEL");
                rows.add(row);
                continue;
            }
            int received = 0;
            for (Tag raw : legs(order)) {
                var part = (CompoundTag)raw;
                UUID shipment = part.getUUID("Shipment");
                if (waiting.contains(shipment)) row.putBoolean("Waiting",true);
                received += part.getBoolean("Done") ? part.getInt("Delivered")
                        : CargoShipmentRegistry.get(s).find(shipment).map(CargoShipmentRegistry.Shipment::delivered).orElse(0);
            }
            row.putInt("Delivered",received);
            row.putBoolean("CounterKnown",receipts.available());
            String status = "DELIVERED";
            boolean cancelled = false, delivered = false;
            for (Tag raw : legs(order)) {
                var part = (CompoundTag)raw;
                if (part.getBoolean("Done")) {
                    cancelled |= part.getInt("Delivered") < part.getInt("Quantity");
                    delivered |= part.getInt("Delivered") > 0;
                    continue;
                }
                var shipment = part.getUUID("Shipment");
                var record = CargoShipmentRegistry.get(s).find(shipment).orElse(null);
                var escrow = EconomyManager.get(s.overworld()).cargo().order(shipment).orElseThrow();
                if (record!=null) row.putUUID("Shipment",shipment);
                status = record == null ? part.hasUUID("Receipt") ? "IMPORTING" : "QUEUED" : switch (record.stage()) {
                    case REQUESTED -> "PACKING";
                    case PACKAGED -> "LOADING";
                    case ARRIVED -> "UNLOADING";
                    case DELIVERED, COMPLETED -> "SETTLING";
                    case CANCELLED -> "CANCELLED";
                    case BLOCKED, FAILED -> "BLOCKED";
                    default -> "IN_TRANSIT";
                };
                if (escrow.state()==State.CANCELLING) status="CANCELLING";
                if (order.contains("Problem")) status = "master_train_busy".equals(order.getString("Problem"))
                        ? "WAITING_TRAIN" : "BLOCKED";
                row.putBoolean("CanCancel",record==null ? !part.getBoolean("Sent") && escrow.state()==State.HELD
                        : !order.getBoolean("Joint") && record.canCancel(escrow,true));
                break;
            }
            if (status.equals("DELIVERED") && cancelled) status=delivered ? "PARTIAL" : "CANCELLED";
            row.putString("Status",status);
            rows.add(row);
        }
        reply.put("Rows",rows); reply.putInt("Page",page); reply.putBoolean("More",(page+1)*12 < mine.size());
    }
}
