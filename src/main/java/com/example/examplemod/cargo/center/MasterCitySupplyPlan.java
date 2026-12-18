package com.example.examplemod.cargo.center;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Read model for one selected contract. Only a fresh server quote can authorize a delivery. */
final class MasterCitySupplyPlan {
    private MasterCitySupplyPlan() {}

    record Source(UUID id, String warehouse, OwnerRef.Kind kind, String account, int maximum) {
        CompoundTag option() {
            var value = new CompoundTag();
            value.putString("Value", id.toString());
            value.putString("Name", warehouse + " · ×" + maximum + " · " + account);
            value.putString("AccountName", account);
            value.putString("AccountKind", kind.name());
            value.putInt("Maximum", maximum);
            return value;
        }
    }

    static int limit(int remaining, int maximumStock, int onHand, int inbound, long budget, long price) {
        if (price <= 0 || remaining <= 0 || budget < price) return 0;
        long space = (long) maximumStock - onHand - inbound;
        return (int) Math.max(0, Math.min(Math.min(remaining, 4096), Math.min(space, budget / price)));
    }

    static boolean external(MasterCityTradeBook.Binding binding, UUID warehouse, OwnerRef owner) {
        return binding != null && !binding.warehouse().equals(warehouse)
                && owner.kind() != OwnerRef.Kind.FOREIGN_TRADE
                && !(owner.kind() == OwnerRef.Kind.CITY && owner.id().equals(binding.city()));
    }

    static String account(OwnerRef.Kind kind, String name) {
        return switch (kind) {
            case PLAYER -> "Личный счёт · " + name;
            case CITY -> "Казна · " + name;
            case COMPANY -> "Компания · " + name;
            case FOREIGN_TRADE -> throw new IllegalArgumentException("master_supplier_denied");
        };
    }

    static void prepare(ServerPlayer actor, MasterCityTradeBook book, CompoundTag row,
                        CompoundTag choices, ListTag forms) {
        var server = actor.getServer();
        var contract = book.contract(row.getUUID("Id")).orElseThrow();
        var policy = book.policy(contract.policy()).orElseThrow();
        var item = ItemStack.parseOptional(server.registryAccess(), policy.item());
        if (MasterCityCatalog.prohibited(item)) {
            row.putString("BlockedReason", "master_item_unknown");
            return;
        }
        CargoWarehouseRegistry.Warehouse destination;
        try {
            destination = MasterCityTradeService.warehouse(server);
        } catch (IllegalArgumentException unavailable) {
            row.putString("BlockedReason", "master_destination_unavailable");
            return;
        }
        int room = limit(row.getInt("Remaining"), policy.maximumStock(),
                MasterCityTradeService.stock(server, destination, item), book.inbound(policy.id()),
                book.contractAvailable(contract), contract.price());
        if (room == 0) {
            row.putString("BlockedReason", book.contractAvailable(contract) < contract.price()
                    ? "master_contract_budget" : "master_stock_limit");
            return;
        }

        var ready = new ArrayList<Source>();
        boolean eligible = false;
        for (var source : CargoWarehouseRegistry.get(server).all()) {
            var owner = CargoWarehouseRegistry.access(server, source).owner();
            if (source.point().equals(destination.point()) || !external(book.binding(), source.id(), owner) || !MasterCityTradeService.maySupply(actor, source)) continue;
            eligible = true;
            // Same exact components, native permissions and unshipped reservations as at purchase.
            int amount = Math.min(room, CargoFulfillment.available(server, source, item));
            if (amount > 0) {
                ready.add(new Source(source.id(), source.name(), owner.kind(),
                        account(owner.kind(), owner.name(server)), amount));
            }
        }
        if (ready.isEmpty()) {
            row.putString("BlockedReason", eligible ? "master_stock_needed" : "master_source_needed");
            return;
        }
        configure(ready, row, choices, forms);
    }

    static void configure(List<Source> ready, CompoundTag row, CompoundTag choices, ListTag forms) {
        // Prefer a personal account. Never silently replace a chosen warehouse at checkout.
        var options = new ListTag();
        ready.stream().sorted(Comparator.comparing((Source s) -> s.kind() != OwnerRef.Kind.PLAYER)
                        .thenComparing(Comparator.comparingInt(Source::maximum).reversed())
                        .thenComparing(Source::warehouse, String.CASE_INSENSITIVE_ORDER).thenComparing(Source::id))
                .limit(256).map(Source::option).forEach(options::add);
        choices.put("Warehouses", options);
        var first = options.getCompound(0);
        String source = first.getString("Value");
        int maximum = first.getInt("Maximum");
        row.putString("Source", source);
        row.putInt("Maximum", maximum);
        row.putInt("Quantity", maximum);
        row.putString("SupplierName", first.getString("AccountName"));
        CenterForms.add(forms, "CONTRACT_SUPPLY", true, "Source@Warehouses", "Quantity#" + maximum);
        var fields = forms.getCompound(forms.size() - 1).getList("Fields", Tag.TAG_COMPOUND);
        fields.getCompound(0).putString("Default", source);
        var amount = fields.getCompound(1);
        amount.putString("Default", Integer.toString(maximum));
        amount.putLong("Min", 1);
        amount.putLong("Max", options.stream().mapToInt(tag -> ((CompoundTag)tag).getInt("Maximum")).max().orElseThrow());
    }
}
