package com.example.examplemod.cargo.center;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import java.util.*;

import static com.example.examplemod.cargo.center.MasterCityTradeBook.*;
import static com.example.examplemod.cargo.center.MasterCityTradeService.stable;

/** Replenishment uses the existing export contract, budget and public train workflow. */
final class MasterStoreContracts {
    private MasterStoreContracts() {}

    static void refresh(MinecraftServer server,MasterCityTradeBook book) {
        if (!book.enabled()) return;
        var demand = book.store.demand(book.now());
        if (demand.isEmpty() && book.store.live.isEmpty()) return;
        var manual = new HashSet<String>();
        for (var p : book.allPolicies())
            if (!book.store.automatic.contains(p.id())) manual.add(p.item().getString("id"));
        var live = book.store.live;
        live.removeIf(id -> !book.hasOpen(id));
        // Continue through the ranked list, so an out-of-quota or fully stocked group cannot starve the next one.
        for (int i=0; i<Math.min(128,demand.size()) && live.size()<24; i++) {
            int position = book.store.demandCursor % demand.size();
            String id = demand.get(position);
            book.store.demandCursor = (position+1) % demand.size();
            if (manual.contains(id)) continue;
            var product = MasterCityCatalog.find(server,id);
            if (product == null || MasterCityCatalog.prohibited(product.stack())) continue;
            // Keep the *peak* +20% bid under the cheapest known conversion, even at full shortage.
            long bid = bid(product.basePrice(),product.recoveryCeiling());
            if (bid < 1 || bid > book.maximum()) continue;
            UUID key = stable("store-demand/"+id);
            if (book.hasOpen(key)) continue;
            int target = Math.min(256,book.store.netDemand(id,book.now()));
            if (target == 0 || book.quotaUsed(key) >= 4*target) continue;
            long freight = Math.min(book.dailyBudget()/100,Math.max(10,Math.multiplyExact(bid,target)/3));
            if (freight + bid > book.remainingBudget()) continue;
            String name = net.minecraft.util.StringUtil.truncateStringIfNecessary(product.name(),96,false);
            var p = new Policy(key,name,(CompoundTag)product.stack().save(server.registryAccess()),Direction.EXPORT,
                    target,Math.max(4096,target),target,Math.min(4096,4*target),bid,product.basePrice(),freight,
                    true,"Моржеград",0,3_600_000,20);
            book.generated(p);
        }
        book.changed();
    }

    static long bid(long base,long ceiling) {
        return Math.min(base*35/100,(ceiling*5+2)/6);
    }
}
