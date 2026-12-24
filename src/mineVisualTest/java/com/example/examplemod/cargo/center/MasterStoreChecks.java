package com.example.examplemod.cargo.center;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

/** Deterministic market and restart checks independent of a particular player's world. */
public final class MasterStoreChecks {
    private static void check(boolean valid,String message) {
        if (!valid) throw new AssertionError(message);
    }

    private static MasterCityTradeBook fixture() {
        return new MasterCityTradeBook(new MasterCityTradeBook.Accounts() {
            public long maximum() { return 1000000000; }
            public void dirty() {}
        });
    }

    private static void orderReferences() {
        UUID buyer = UUID.randomUUID();
        var orders = new java.util.ArrayList<CompoundTag>();
        var parcels = new ListTag();
        for (int i=0; i<3; i++) {
            var order = new CompoundTag();
            order.putUUID("Id",UUID.randomUUID());
            order.putUUID("Buyer",i==2 ? UUID.randomUUID() : buyer);
            order.putBoolean("Pickup",true);
            var line = new CompoundTag();
            line.putString("Id","minecraft:white_concrete");
            line.putInt("Quantity",64);
            var cart = new ListTag();
            cart.add(line);
            order.put("Cart",cart);
            var trips = new ListTag();
            for (int leg=0; leg<2; leg++) {
                var part = line.copy();
                part.putInt("Quantity",32);
                part.putUUID("Shipment",UUID.randomUUID());
                part.putBoolean("Done",true);
                trips.add(part);
                var row = new CompoundTag();
                row.putUUID("Order",part.getUUID("Shipment"));
                parcels.add(row);
            }
            order.put("Trips",trips);
            orders.add(order);
            var linked = MasterStoreDelivery.cartWithShipments(order).getCompound(0).getList("Shipments",Tag.TAG_INT_ARRAY);
            check(linked.size()==2 && NbtUtils.loadUUID(linked.get(0)).equals(trips.getCompound(0).getUUID("Shipment"))
                    && NbtUtils.loadUUID(linked.get(1)).equals(trips.getCompound(1).getUUID("Shipment")),
                    "completed shipments remain visible in order details");
            check(!line.contains("Shipments"),"presentation metadata stays out of stored carts");
        }
        parcels.add(parcels.getCompound(0).copy());
        MasterStore.linkPickupOrders(buyer,orders,parcels);
        for (int i=0; i<4; i++) check(parcels.getCompound(i).getUUID("StoreOrder").equals(orders.get(i/2).getUUID("Id")),
                "identical goods are linked by shipment ID, not by product");
        check(!parcels.getCompound(4).contains("StoreOrder"),"another buyer's orders are not exposed");
        check(parcels.getCompound(6).getUUID("StoreOrder").equals(orders.getFirst().getUUID("Id")),
                "all parcels from one shipment carry the same parent order");
    }

    private static void airdropChecks() {
        var trade = fixture();
        trade.time(1000,1);
        trade.chargeImport(null,"minecraft:stone",64);
        trade.releaseAirImport(1,null,"minecraft:stone",64);
        check(trade.store.used(1,"minecraft:stone")==0,"Failed landing restores quota");
        trade.time(2000,2);
        trade.chargeImport(null,"minecraft:stone",32);
        trade.releaseAirImport(1,null,"minecraft:stone",64);
        check(trade.store.used(2,"minecraft:stone")==32,"Refund leaves next day intact");
        check(AirdropRules.fee(1)==10 && AirdropRules.fee(100)==10
                && AirdropRules.fee(101)==11 && AirdropRules.fee(1200)==120,"Airdrop commission");
        check(AirdropRules.slots(256,64)==4 && AirdropRules.slots(257,64)>AirdropRules.CAPACITY
                && AirdropRules.slots(17,16)+AirdropRules.slots(2,1)==4,"Airdrop capacity");
        check(AirdropRules.COOLDOWN==600_000 && AirdropRules.ETA==60_000
                && AirdropRules.altitude(10_000)==80 && AirdropRules.altitude(5000)==40
                && AirdropRules.altitude(-1)==0,"Airdrop clock");
        var store = new MasterStoreBook();
        var order = new CompoundTag();
        var id = UUID.randomUUID();
        order.putUUID("Id",id);
        order.putUUID("Buyer",UUID.randomUUID());
        order.putBoolean("Air",true);
        order.putString("Dimension","minecraft:overworld");
        order.putLong("Origin",new BlockPos(10,70,-32).asLong());
        order.putLong("Created",System.currentTimeMillis());
        var cargo = new ListTag();
        var stack = new CompoundTag();
        stack.putString("id","minecraft:stone");
        stack.putInt("count",12);
        cargo.add(stack);
        order.put("Cargo",cargo);
        store.add(order);
        store.load(store.save());
        check(store.active.isEmpty() && store.airborne.contains(id) && order.equals(store.orders.get(id)),
                "Airdrop restored outside the rail queue");
        store.orders.get(id).remove("Cargo");
        store.finish(id);
        store.load(store.save());
        check(store.airborne.isEmpty() && store.orders.get(id).getBoolean("Closed"),"No duplicate crate after restart");
    }

    public static void main(String[] args) {
        airdropChecks();
        orderReferences();
        var b = fixture();
        var binding = new MasterCityTradeBook.Binding(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),
                new CargoInfrastructure.Location(ResourceLocation.parse("minecraft:overworld"),BlockPos.ZERO),UUID.randomUUID());
        b.time(1_000_000L,1); b.bind(binding,null); b.configureBudget(1_000_000,null); b.enabled(true,null);
        check(b.enabled() && b.policies().isEmpty(),"Catalogue does not require placeholder policies");
        String id = "minecraft:diamond_block";
        var type = new CompoundTag(); type.putString("id",id);
        var p = new MasterCityTradeBook.Policy(UUID.randomUUID(),"Diamond",type,MasterCityTradeBook.Direction.BOTH,
                100,400,64,1000,400,900,60,false,"City",0,3_600_000,20);
        b.policy(p,null);
        var neutral = b.measure(p,100,0,0,0);
        b.store.volume(id,16,b.now(),900,400);
        var peak = b.measure(p,100,0,0,0);
        check(peak.ask()>neutral.ask() && peak.bid()>neutral.bid(),"Trade changes both sides at equal stock");
        check(peak.ask()<=1080 && peak.bid()<=480 && peak.ask()>peak.bid(),"Operator band and spread respected");
        var c = b.createContract(UUID.randomUUID(),p.id(),10,"export",b.now()+1_000_000L,null);
        var supplier = b.beginSupply(UUID.randomUUID(),c.id(),UUID.randomUUID(),10,b.now());
        b.resolved(supplier.id(),10,0,false);
        var relief = b.measure(p,100,0,0,0);
        check(relief.ask()<peak.ask() && b.contract(c.id()).orElseThrow().price()==peak.bid(),
                "Delivery lowers future ask but never rewrites an agreed contract");
        double after = b.store.pressure(id,b.now());
        b.resolved(supplier.id(),10,0,false);
        check(after==b.store.pressure(id,b.now()),"Reconciliation cannot duplicate volume");
        b.store.consume(b.period(),id,65);
        var cart = new CompoundTag();
        var key = UUID.randomUUID();
        cart.putUUID("Id",key); cart.putUUID("Buyer",UUID.randomUUID());
        cart.putUUID("Source",binding.warehouse()); cart.putUUID("Target",UUID.randomUUID());
        var trips = new ListTag();
        var part = new CompoundTag();
        part.putUUID("Shipment",UUID.randomUUID()); part.putString("Id",id);
        part.putInt("Quantity",64); part.putLong("Price",900);
        part.putUUID("Receipt",UUID.randomUUID()); part.putInt("Import",64);
        trips.add(part); cart.put("Trips",trips); b.store.add(cart);
        var saved = b.save();
        var restored = fixture(); restored.load(saved);
        check(restored.store.active.contains(key) && cart.equals(restored.store.orders.get(key)),
                "Unfinished import survives restart with its original receipt and shipment ID");
        check(restored.store.history(id).size()==2 && restored.store.pressure(id,restored.now())==after,
                "Price history and volume survive restart");
        check(restored.store.used(1,id)==65 && restored.store.used(2,id)==0,"Daily quota");
        restored.time(restored.now()+21_600_000L,1);
        check(Math.abs(restored.store.pressure(id,restored.now())-after/2)<.000001,"Six-hour decay");
        restored.store.finish(key);
        for (int i=0;i<100;i++) restored.store.volume(id,4096,restored.now(),900,400);
        check(restored.store.pressure(id,restored.now())==.3 && restored.store.history(id).size()==48,"Bounded demand");
        var legacy = fixture(); saved.remove("Store"); legacy.load(saved);
        check(legacy.store.active.isEmpty() && legacy.hasOpen(p.id()),"Older worlds load with existing contracts");
        for (int value=1;value<10000;value++) {
            long max = value/3;
            long bid = MasterStoreContracts.bid(value,max);
            check(Math.round(bid*1.2)<=max && bid<value,"Automatic export capped after adjustment");
        }
        System.out.println("PASS: city store prices, volume, spread, supply, history, quota, replay, recovery and legacy saves");
    }
}
