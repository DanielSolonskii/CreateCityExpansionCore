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
        var reserves = MasterStoreReserves.get(server);
        if (demand.isEmpty() && book.store.live.isEmpty() && reserves.slots() == 0) return;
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
        replenish(server,book,reserves,manual,new HashSet<>(demand));
        book.changed();
    }

    private static void replenish(MinecraftServer server, MasterCityTradeBook book, MasterStoreReserves plan,
                                  Set<String> manual, Set<String> demand) {
        if (plan.slots() == 0 || plan.budgetPercent() == 0 || plan.targets().isEmpty()
                || book.store.live.size() >= 24 || book.remainingBudget() == 0) return;
        // Share identity with sales-driven replenishment, including its stock in transit and daily quota.
        var keys = new LinkedHashMap<String,UUID>();
        plan.targets().keySet().forEach(id -> keys.put(id,stable("store-demand/"+id)));
        var managed = new HashSet<>(keys.values());
        managed.retainAll(book.store.automatic);
        int free = plan.slots();
        for (var key : book.store.live) if (managed.contains(key)) free--;
        long limit = book.dailyBudget()/100 * plan.budgetPercent()
                + book.dailyBudget()%100 * plan.budgetPercent()/100;
        long left = limit;
        // Count closed contracts too. The trade book keeps their allocation until the next period.
        for (var contract : book.contracts())
            if (contract.period() == book.period() && managed.contains(contract.policy())) left -= contract.budget();
        left = Math.min(left, book.remainingBudget());
        var ids = List.copyOf(keys.keySet());
        int start = Math.floorMod(book.now()/60_000 + book.now()/3_600_000,ids.size());
        for (int i=0; i<ids.size() && free>0 && left>0 && book.store.live.size()<24; i++) {
            String id = ids.get((start+i)%ids.size());
            UUID key = keys.get(id);
            if (manual.contains(id) || demand.contains(id) || book.hasOpen(key)) continue;
            var product = MasterCityCatalog.find(server,id);
            if (product == null || MasterCityCatalog.prohibited(product.stack())) continue;
            long bid = bid(product.basePrice(), product.recoveryCeiling());
            int target = plan.targets().get(id);
            int quota = 2*target;
            int batch = Math.min(target,quota-book.quotaUsed(key));
            if (bid < 1 || bid > book.maximum() || batch < 1) continue;
            long allowance = Math.min(left,Math.max(1,limit/plan.slots()));
            long freight = Math.min(allowance/4,Math.min(book.dailyBudget()/100,Math.max(10,bid*batch/3)));
            long peak = Math.round(bid*1.2);
            batch = (int)Math.min(batch,(allowance-freight)/peak);
            if (batch < 1) continue;
            var p = new Policy(key,net.minecraft.util.StringUtil.truncateStringIfNecessary(product.name(),96,false),
                    (CompoundTag)product.stack().save(server.registryAccess()),Direction.EXPORT,
                    target,4096,batch,quota,bid,product.basePrice(),freight,true,"Моржеград",0,3_600_000,20);
            book.generated(p);
            left -= freight + batch*peak;
            free--;
        }
    }

    static long bid(long base,long ceiling) {
        return Math.min(base*35/100,(ceiling*5+2)/6);
    }
}
