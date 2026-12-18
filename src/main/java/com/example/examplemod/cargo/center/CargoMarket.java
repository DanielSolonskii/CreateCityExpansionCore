package com.example.examplemod.cargo.center;

import com.example.examplemod.economy.EconomyManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.*;

final class CargoMarket {
    private static final int PRODUCTS_PER_PAGE = 24, QUOTES_PER_BATCH = 4;

    private record Listing(CargoCommerceBook.Offer offer, ItemStack item, OwnerRef owner) {}

    static CompoundTag view(ServerPlayer actor, CompoundTag request) {
        var server = actor.getServer();
        var buyer = OwnerRef.player(actor.getUUID());
        var reply = new CompoundTag();
        String shop = request.getString("Shop");
        var shops = new TreeMap<String, CompoundTag>();
        var warehouses = new ListTag();
        var pickupPoints = new ListTag();
        var registry = CargoWarehouseRegistry.get(server);
        for (var warehouse : registry.all()) {
            if (registry.publishedPickup(warehouse.id())) {
                var host = CargoWarehouseRegistry.access(server, warehouse).owner();
                String key = host.kind() + "/" + host.id();
                if ((!shop.isEmpty() && !shop.equals(key)) || pickupPoints.size() >= 256) continue;
                var inventory = CargoWarehouseRegistry.receivingInventory(server, warehouse);
                boolean available = CargoWarehouseRegistry.isPickup(server, inventory);
                if (available) registry.rememberPickupLocation(warehouse.id(),inventory);
                var location = registry.pickupLocation(warehouse);
                if (location == null) continue;
                var row = new CompoundTag();
                row.putString("Value", warehouse.id().toString());
                row.putString("Name", warehouse.name());
                row.putString("Owner", host.name(server));
                row.putString("Shop", key);
                row.put("Location", location.save());
                row.putBoolean("Unavailable", !available);
                pickupPoints.add(row);
            } else if (warehouse.receiver() != null && CargoWarehouseRegistry.permits(actor, warehouse)) {
                var inventory = CargoWarehouseRegistry.receivingInventory(server, warehouse);
                if (inventory == null || CargoWarehouseRegistry.isPickup(server, inventory)) continue;
                CenterView.option(warehouses, warehouse.id().toString(), warehouse.name());
            }
        }
        reply.put("Warehouses", warehouses);
        reply.put("PickupPoints", pickupPoints);
        String product = request.getString("Product");
        String search = request.getString("Search").strip().toLowerCase(Locale.ROOT);
        var products = new LinkedHashMap<String, List<Listing>>();
        for (var offer : EconomyManager.get(actor.serverLevel()).cargo().mapCandidates(Integer.MAX_VALUE)) {
            var access = CenterOperations.access(actor, "offer", offer.id());
            if (!CargoOwners.permits(server, buyer, access)) continue;
            var item = ItemStack.parseOptional(server.registryAccess(), offer.item());
            if (MasterCityCatalog.prohibited(item)) continue;
            // Public listings belong to the seller paid at settlement, not the publishing employee.
            var owner = offer.owner();
            String seller = owner.kind() + "/" + owner.id();
            var card = shops.computeIfAbsent(seller, ignored -> {
                var tag = new CompoundTag();
                tag.putString("Value", seller);
                tag.putString("Name", owner.name(server));
                tag.putString("OwnerKind", owner.kind().name());
                return tag;
            });
            card.putInt("Offers", card.getInt("Offers") + 1);
            if (!shop.isEmpty() && !shop.equals(seller)) continue;
            String key = CargoFulfillment.stockKey(server, item);
            if (!product.isEmpty() && !product.equals(key)) continue;
            if (!offer.itemName().toLowerCase(Locale.ROOT).contains(search)
                    && !item.getDescriptionId().toLowerCase(Locale.ROOT).contains(search)) continue;
            products.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Listing(offer, item, owner));
        }
        var directory = new ListTag();
        shops.values().stream().sorted(Comparator.comparing(t -> t.getString("Name"), String.CASE_INSENSITIVE_ORDER))
                .limit(256).forEach(directory::add);
        reply.put("Shops", directory);
        reply.putString("Shop", shop);
        var rows = new ListTag();
        reply.put("Rows", rows);
        if (product.isEmpty()) {
            var entries = new ArrayList<>(products.entrySet());
            entries.sort(Comparator.comparing((Map.Entry<String,List<Listing>> entry) ->
                    entry.getValue().getFirst().offer().itemName(), String.CASE_INSENSITIVE_ORDER).thenComparing(Map.Entry::getKey));
            int page = Math.clamp(request.getInt("Page"), 0, Math.max(0, (entries.size() - 1) / PRODUCTS_PER_PAGE));
            reply.putInt("Page", page);
            reply.putBoolean("More", (page + 1) * PRODUCTS_PER_PAGE < entries.size());
            for (int i = page * PRODUCTS_PER_PAGE; i < Math.min(entries.size(), (page + 1) * PRODUCTS_PER_PAGE); i++) {
                var entry = entries.get(i);
                var first = entry.getValue().getFirst();
                var row = new CompoundTag();
                row.putString("Product", entry.getKey());
                row.putString("Name", first.offer().itemName());
                row.put("Item", first.item().copyWithCount(1).save(server.registryAccess()));
                row.putInt("Offers", entry.getValue().size());
                row.putLong("Price", entry.getValue().stream().mapToLong(l -> l.offer().unitPrice()).min().orElseThrow());
                rows.add(row);
            }
            return reply;
        }
        var listings = new ArrayList<>(products.getOrDefault(product, List.of()));
        listings.sort(Comparator.comparing(l -> l.offer().id()));
        var values = request.getCompound("Values").copy();
        values.putString("Owner", "PLAYER/" + actor.getUUID());
        values.putString("Preference", "CHEAPEST");
        values.putString("Service", "ANY");
        // A counter may disappear or change hands between browsing a shop and checking out.
        // The unfiltered market still allows a shared public counter.
        if (!shop.isEmpty() && "true".equals(values.getString("Pickup"))
                && !values.getString("Destination").isBlank()
                && pickupPoints.stream().map(CompoundTag.class::cast).noneMatch(point ->
                        point.getString("Value").equals(values.getString("Destination")) && !point.getBoolean("Unavailable"))) {
            return reply;
        }
        if (request.hasUUID("Checkout")) {
            var id = request.getUUID("Checkout");
            if (listings.stream().noneMatch(l -> l.offer().id().equals(id))) return reply;
            var selected = new CompoundTag();
            selected.putString("Section", "trade");
            selected.putUUID("Selected", id);
            var snapshot = CenterView.snapshot(actor, selected);
            reply.put("Checkout", snapshot);
            reply.put("Values", values);
            return reply;
        }
        boolean compare = !values.getString("Destination").isBlank();
        UUID after = request.hasUUID("After") ? request.getUUID("After") : null;
        int offset = 0;
        while (after != null && offset < listings.size() && listings.get(offset).offer().id().compareTo(after) <= 0) offset++;
        int end = Math.min(listings.size(), offset + (compare ? QUOTES_PER_BATCH : PRODUCTS_PER_PAGE));
        for (var listing : listings.subList(offset, end)) {
            var offer = listing.offer();
            var row = new CompoundTag();
            row.putUUID("Id", offer.id());
            row.putString("Seller", listing.owner().name(server));
            row.putInt("Remaining", offer.remaining());
            row.putLong("Price", offer.unitPrice());
            if (compare) CargoFulfillment.marketPrice(actor, offer.id(), values, row);
            rows.add(row);
        }
        if (end > offset) reply.putUUID("After", listings.get(end - 1).offer().id());
        reply.putBoolean("More", end < listings.size());
        return reply;
    }
}
