package com.example.examplemod.cargo.center;

import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Only one series crosses the wire. Viewing a chart never scans inventories or plans routes. */
final class MasterExchangeView {
    private MasterExchangeView() {}

    static CompoundTag view(ServerPlayer actor, MasterCityTradeBook book, CompoundTag request, boolean admin) {
        if (admin) MasterCityTradeService.requireOp(actor);
        var server = actor.getServer();
        var data = new CompoundTag();
        var forms = new ListTag();
        var choices = new CompoundTag();
        var rows = new ListTag();
        data.putBoolean("Enabled", book.enabled());
        data.putInt("Page", 0);
        data.put("Forms", forms);
        data.put("Choices", choices);
        data.put("Rows", rows);
        var binding = book.binding();
        if (binding != null) {
            var owner = new OwnerRef(OwnerRef.Kind.CITY, binding.city());
            if (owner.available(server)) {
                data.putString("Shop", "CITY/" + binding.city());
                data.putString("CityName", owner.name(server));
            }
            var store = counter(server, book, book.storefront());
            if (store != null) {
                data.putString("Store", store.name());
                data.putString("Counter", store.id().toString());
                var pos = CargoWarehouseRegistry.get(server).pickupLocation(store);
                if (pos != null) data.put("Address", pos.save());
            }
        }
        if (admin && "MARKET_CONFIG".equals(request.getString("Focus"))) {
            settings(actor, book, data, choices, forms);
            return data;
        }

        UUID focus = request.hasUUID("Selected") ? request.getUUID("Selected") : null;
        MasterCityTradeBook.Policy selected = null;
        var policies = book.policies().stream()
                .filter(p -> admin || p.direction() != MasterCityTradeBook.Direction.OFF
                        && !MasterCityCatalog.prohibited(net.minecraft.world.item.ItemStack.parseOptional(server.registryAccess(),p.item())))
                .sorted(Comparator.comparing(MasterCityTradeBook.Policy::name, String.CASE_INSENSITIVE_ORDER)).toList();
        if (!policies.isEmpty()) selected = policies.stream().filter(p -> p.id().equals(focus)).findFirst().orElse(policies.getFirst());
        for (var p : policies) {
            var row = new CompoundTag();
            row.putUUID("Id", p.id());
            row.putString("Kind","master_policy");
            row.putString("Name", p.name());
            row.putString("Item", p.item().getString("id"));
            row.putString("Direction", p.direction().name());
            book.market(p.id()).ifPresent(sample -> {
                row.putLong("Bid", sample.bid());
                row.putLong("Ask", sample.ask());
            });
            rows.add(row);
        }
        data.putInt("Total", rows.size());
        if (selected != null) {
            data.put("Instrument", instrument(book, selected, admin));
            if (admin) data.put("SelectedRow", editor(selected));
        }
        if (admin) {
            data.putLong("TransactionLimit",com.example.examplemod.Config.ECONOMY_MAX_TRANSACTION.get());
            data.putString("Held", actor.getMainHandItem().isEmpty() ? "" :
                    net.minecraft.util.StringUtil.truncateStringIfNecessary(actor.getMainHandItem().getHoverName().getString(), 64, false));
            data.putLong("Budget", book.remainingBudget());
        }
        return data;
    }

    static CompoundTag instrument(MasterCityTradeBook book, MasterCityTradeBook.Policy policy, boolean admin) {
        var row = new CompoundTag();
        row.putUUID("Id", policy.id());
        row.putString("Name", policy.name());
        row.putString("Direction", policy.direction().name());
        var history = new ListTag();
        for (var sample : book.history(policy.id())) {
            // Packed tuples: server epoch, bid, ask, demand, available public supply.
            history.add(new LongArrayTag(new long[]{sample.time(),sample.bid(),sample.ask(),sample.demand(),sample.supply()}));
        }
        row.put("History", history);
        if (admin) {
            row.putInt("Used", book.quotaUsed(policy.id()));
            row.putInt("Quota", policy.dailyQuota());
            row.putInt("Target", policy.target());
            book.market(policy.id()).ifPresent(s -> {
                row.putInt("Stock",s.stock());
                row.putInt("Inbound",s.inbound());
            });
        }
        if (admin) {
            var sample=book.market(policy.id()).orElse(null);
            String reason = !book.enabled() ? "paused"
                    : policy.direction()==MasterCityTradeBook.Direction.OFF ? "OFF"
                    : sample==null ? "warming" : sample.demand()==0 ? "enough"
                    : book.quotaUsed(policy.id())>=policy.dailyQuota() ? "limited"
                    : policy.direction()==MasterCityTradeBook.Direction.IMPORT ? "importing"
                    : book.remainingBudget()-policy.maximumFreight()<sample.bid() ? "funds" : "checking";
            row.putString("Signal",reason);
        }
        for (var c : book.mapCandidates(128)) {
            if (!c.policy().equals(policy.id()) || c.expires() <= book.now()) continue;
            int left = book.contractRemaining(c);
            if (left > 0) {
                if(admin&&book.enabled())row.putString("Signal","open");
                row.putUUID("Contract", c.id());
                row.putInt("Remaining", left);
                row.putLong("ContractPrice", c.price());
            }
            break;
        }
        return row;
    }

    static CompoundTag editor(MasterCityTradeBook.Policy p) {
        var row = new CompoundTag();
        row.putUUID("Id", p.id());
        row.putString("Kind","master_policy");
        row.putString("Name",p.name());
        row.putString("Item",p.item().getString("id"));
        row.putString("Direction",p.direction().name());
        row.putString("Target",Integer.toString(p.target()));
        row.putString("Maximum",Integer.toString(p.maximumStock()));
        row.putString("Batch",Integer.toString(p.batch()));
        row.putString("Quota",Integer.toString(p.dailyQuota()));
        row.putString("Price",Long.toString(p.buyPrice()));
        row.putString("SellPrice",Long.toString(p.sellPrice()));
        row.putString("DispatchFee",Long.toString(p.maximumFreight()));
        row.putString("Automatic",Boolean.toString(p.automatic()));
        row.putString("Partner",p.partner());
        row.putString("DelayMinutes",Long.toString(p.delayMillis()/60_000));
        row.putString("DurationHours",Long.toString(Math.max(1,p.durationMillis()/3_600_000)));
        row.putString("Sensitivity",Integer.toString(p.sensitivity()));
        row.putString("Revision", Integer.toString(p.hashCode()));
        return row;
    }

    private static void settings(ServerPlayer actor, MasterCityTradeBook book, CompoundTag data, CompoundTag choices, ListTag forms) {
        var server = actor.getServer();
        var warehouses = new ListTag();
        var counters = new ListTag();
        var registry = CargoWarehouseRegistry.get(server);
        var binding = book.binding();
        for (var w : registry.all()) {
            var owner = CargoWarehouseRegistry.access(server, w).owner();
            if (owner.kind() != OwnerRef.Kind.CITY || !owner.available(server)) continue;
            if (registry.publishedPickup(w.id())) {
                if (binding != null && owner.id().equals(binding.city()) && !binding.warehouse().equals(w.id()))
                    option(counters, w.id().toString(), w.name());
            } else option(warehouses, owner.id() + "/" + w.id(), owner.name(server) + " · " + w.name());
        }
        if (book.storefront()!=null) option(counters, "none", null);
        choices.put("MasterWarehouses",warehouses);
        choices.put("Counters",counters);
        data.putLong("Daily",book.dailyBudget());
        data.putLong("Budget",book.remainingBudget());
        data.putInt("Count",book.policies().size());
        data.putBoolean("Bound",binding!=null);
        if (binding != null) {
            data.putString("WarehouseName",registry.find(binding.warehouse()).map(CargoWarehouseRegistry.Warehouse::name).orElse(""));
            try {
                MasterCityTradeService.warehouse(server);
                if (MasterCityTradeService.buffer(server).buffer().locked()) data.putString("Reason","master_buffer_full_or_locked");
            } catch (IllegalArgumentException ex) { data.putString("Reason", Objects.toString(ex.getMessage(),"master_infrastructure_unavailable")); }
        }
        CenterForms.add(forms,"MASTER_BIND",false,"Warehouse@MasterWarehouses");
        CenterForms.add(forms,"MASTER_STOREFRONT",false,"Counter@Counters");
        var field = forms.getCompound(1).getList("Fields",10).getCompound(0);
        if (book.storefront()!=null) field.putString("Default",book.storefront().toString());
        CenterForms.add(forms,"MASTER_BUDGET",false,"Budget#"+book.dailyBudget());
        CenterForms.add(forms,"MASTER_TOGGLE",false,book.enabled()?"Enabled=false|true":"Enabled=true|false");
        forms.getCompound(3).getList("Fields",10).getCompound(0).putString("Default",Boolean.toString(!book.enabled()));
        CenterForms.add(forms,"MASTER_RUN",false);
    }

    private static void option(ListTag list, String value, String name) {
        if (list.size()>=256) return;
        var row = new CompoundTag();
        row.putString("Value",value);
        if (name == null) row.putString("NameKey","ccec.center.exchange.unlink");
        else row.putString("Name",name);
        list.add(row);
    }

    private static CargoWarehouseRegistry.Warehouse counter(MinecraftServer server, MasterCityTradeBook book, UUID id) {
        var binding = book.binding();
        if (binding == null || id == null || binding.warehouse().equals(id)) return null;
        var registry = CargoWarehouseRegistry.get(server);
        if (!registry.publishedPickup(id)) return null;
        var warehouse = registry.find(id).orElse(null);
        if (warehouse == null) return null;
        var owner = CargoWarehouseRegistry.access(server,warehouse).owner();
        return owner.kind() == OwnerRef.Kind.CITY && binding.city().equals(owner.id()) && owner.available(server) ? warehouse : null;
    }

    static void link(ServerPlayer actor, MasterCityTradeBook book, String value) {
        MasterCityTradeService.requireOp(actor);
        if ("none".equals(value)) { book.storefront(null, actor.getUUID()); return; }
        var server = actor.getServer();
        var warehouse = counter(server,book,UUID.fromString(value));
        if (warehouse == null || !CargoWarehouseRegistry.isPickup(server,CargoWarehouseRegistry.receivingInventory(server,warehouse)))
            throw new IllegalArgumentException("master_counter_invalid");
        book.storefront(warehouse.id(),actor.getUUID());
    }
}
