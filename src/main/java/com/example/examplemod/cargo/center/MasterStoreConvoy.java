package com.example.examplemod.cargo.center;

import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import java.util.*;

import static com.example.examplemod.cargo.center.MasterStoreBook.legs;
import static com.example.examplemod.cargo.center.MasterCityTradeService.stable;

/** A single paid charter may carry several independently receipted consignments from one basket. */
final class MasterStoreConvoy {
    private MasterStoreConvoy() {}
    static boolean fits(MinecraftServer s,List<CargoRoutePlanner.Route> routes,CompoundTag order) {
        if (routes.size() < 2 || routes.size() != order.getList("Cart",Tag.TAG_COMPOUND).size()) return false;
        int boxes = 0, stacks = 0, slots = Integer.MAX_VALUE;
        var first = routes.getFirst().trip();
        first.remove("Capacity");
        for (int i=0; i<routes.size(); i++) {
            var trip = routes.get(i).trip();
            var row = legs(order).getCompound(i);
            int size = MasterCityCatalog.find(s,row.getString("Id")).stack().getMaxStackSize();
            slots = Math.min(slots,trip.getInt("Capacity")/(size*9));
            trip.remove("Capacity");
            if (trip.getInt("Cycles") != 1 || !first.equals(trip)) return false;
            int count = Math.ceilDiv(row.getInt("Quantity"),size);
            boxes += Math.ceilDiv(count,9);
            stacks += count;
        }
        // Never block customs waiting for a full basket which cannot fit before the train departs.
        return boxes <= slots && stacks <= MasterCityTradeService.buffer(s).buffer().getSlots();
    }

    static UUID shipment(CompoundTag order,int i) { return stable("store-trip/"+order.getUUID("Id")+"/"+i); }

    static CargoRoutePlanner.Route assign(CompoundTag order,int index,CargoRoutePlanner.Route route) {
        if (!order.getBoolean("Joint")) return route;
        var plan = route.trip();
        var group = new ListTag();
        for (int i=0; i<legs(order).size(); i++) group.add(NbtUtils.createUUID(shipment(order,i)));
        plan.put("BasketShipments",group);
        if (index==0) return new CargoRoutePlanner.Route(route.legs(),route.price(),plan);
        plan.putLong("CarrierCost",0); plan.putLong("Tolls",0);
        plan.remove("CarrierPhases");
        var leg = route.legs().getFirst();
        return new CargoRoutePlanner.Route(List.of(new CargoRoutePlanner.Leg(leg.line(),leg.from(),leg.next(),leg.train(),0)),0,plan);
    }

    static List<UUID> members(CompoundTag job) {
        var group = job.getCompound("Trip").getList("BasketShipments",Tag.TAG_INT_ARRAY);
        return group.isEmpty() ? List.of(job.getUUID("Shipment")) : group.stream().map(NbtUtils::loadUUID).toList();
    }

    static boolean carries(CompoundTag job,UUID shipment) {
        return job.getUUID("Shipment").equals(shipment) || members(job).contains(shipment);
    }

    record Load(int boarded,int unloaded,int total) {}

    /** Read actual box observations on this train and hop, never the number ordered as proof of loading. */
    static Load load(MinecraftServer s,CompoundTag job,UUID train) {
        int boarded=0, unloaded=0, total=0;
        var source = job.getCompound("Trip").getUUID("SourceStation");
        var registry = CargoShipmentRegistry.get(s);
        for (UUID id : members(job)) {
            var shipment = registry.find(id).orElseThrow(() -> new IllegalArgumentException("master_import_reconciliation_required"));
            if (shipment.stage()==CargoShipmentRegistry.Stage.CANCELLED) continue;
            boarded += shipment.boardedUnits(train,source,0);
            unloaded += shipment.hopUnits(0);
            total += shipment.quantity();
        }
        return new Load(boarded,unloaded,total);
    }
}
