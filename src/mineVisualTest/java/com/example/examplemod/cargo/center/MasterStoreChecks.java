package com.example.examplemod.cargo.center;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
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

    public static void main(String[] args) {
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
