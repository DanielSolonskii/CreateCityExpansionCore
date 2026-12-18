package com.example.examplemod.city;

import com.example.examplemod.economy.StateTreasuries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Small delivery record for a charge that leaves the recent-war list before the next load.
 * The economy owns the permanent deduplication receipt and the current debt balance. */
record WarInvoice(UUID id,UUID debtor,UUID payee,long award,Map<UUID,Long> rebuilding,boolean limited) {
    WarInvoice(UUID id,UUID debtor,UUID payee,long award,Map<UUID,Long> rebuilding) {
        this(id,debtor,payee,award,rebuilding,false);
    }
    WarInvoice {
        rebuilding=Map.copyOf(rebuilding);
        if (debtor.equals(payee) || award<0 || !limited && award==0 || award>WarSettlement.MAX_AMOUNT)
            throw new IllegalArgumentException("Invalid war invoice");
        long total=award;
        for (long amount:rebuilding.values()) {
            if (amount<=0 || !limited && amount%1000!=0) throw new IllegalArgumentException("Invalid reconstruction fund");
            total=Math.addExact(total,amount);
        }
        if (total-award>award/2) throw new IllegalArgumentException("Invalid reconstruction total");
    }

    void deliver(StateTreasuries accounts) {
        if (limited) accounts.payDefence(id,debtor,payee,award,rebuilding);
        else if (!accounts.warProcessed(id)) accounts.settleWar(id,debtor,payee,award,0,rebuilding);
    }

    CompoundTag save() {
        var t=new CompoundTag();
        t.putUUID("War",id);
        t.putUUID("Debtor",debtor);
        t.putUUID("Payee",payee);
        t.putLong("Award",award);
        if (limited) t.putBoolean("Limited",true);
        var list=new ListTag();
        rebuilding.forEach((city,amount)->{
            var entry=new CompoundTag();
            entry.putUUID("City",city);
            entry.putLong("Amount",amount);
            list.add(entry);
        });
        t.put("Rebuild",list);
        return t;
    }

    static WarInvoice load(CompoundTag t) {
        if (!(t.get("Rebuild") instanceof ListTag list)) throw new IllegalArgumentException("Missing reconstruction");
        var rebuild=new TreeMap<UUID,Long>();
        for (Tag item:list) {
            var entry=(CompoundTag)item;
            if (rebuild.putIfAbsent(entry.getUUID("City"),entry.getLong("Amount"))!=null)
                throw new IllegalArgumentException("Duplicate reconstruction");
        }
        return new WarInvoice(t.getUUID("War"),t.getUUID("Debtor"),t.getUUID("Payee"),t.getLong("Award"),rebuild,t.getBoolean("Limited"));
    }
}
