package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.CargoTrainRegistry;
import com.example.examplemod.economy.EconomyManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** One server-thread sweep. Index only live listings once, then recheck them at each sample. */
final class MasterCityPriceRound {
    record Seller(CargoCommerceBook.Offer offer, CargoWarehouseRegistry.Warehouse warehouse, int available) {}
    record Supply(int quantity, long cityAsk, List<Seller> sellers) {}

    final UUID actor;
    final MasterCityTradeBook.Binding binding;
    final Deque<UUID> todo = new ArrayDeque<>();
    private final Map<CompoundTag,List<UUID>> listings = new HashMap<>();

    MasterCityPriceRound(MasterCityTradeBook book, CargoCommerceBook commerce, UUID actor) {
        this.actor = actor;
        this.binding = book.binding();
        for (var policy : book.policies()) {
            if (policy.direction() != MasterCityTradeBook.Direction.OFF || book.hasOpen(policy.id())) {
                todo.add(policy.id());
                listings.put(key(policy.item()), new ArrayList<>());
            }
        }
        // Rotate access to the shared customs buffer when several commodities are short.
        if (!todo.isEmpty()) {
            int offset = (int) ((book.now() / 60_000) % todo.size());
            for (int i = 0; i < offset; i++) todo.addLast(todo.removeFirst());
        }
        for (var offer : commerce.mapCandidates(Integer.MAX_VALUE)) {
            var matches = listings.get(key(offer.item()));
            if (matches != null) matches.add(offer.id());
        }
    }

    private static CompoundTag key(CompoundTag item) {
        // Policy and offer getters both return copies. Count is not an item component.
        item.remove("count");
        return item;
    }

    List<UUID> matches(MasterCityTradeBook.Policy policy) {
        return listings.getOrDefault(key(policy.item()), List.of());
    }

    Supply observe(MinecraftServer server, MasterCityTradeBook.Policy policy, ItemStack type) {
        var book = MasterCityTradeService.book(server);
        var commerce = EconomyManager.get(server.overworld()).cargo();
        var stocks = new HashMap<UUID, Integer>();
        var sellers = new ArrayList<Seller>();
        long highestBid = book.bidCeiling(policy);
        long cityAsk = 0;
        long quantity = 0;
        var active = matches(policy).stream().map(id -> commerce.offer(id).orElse(null))
                .filter(o -> o != null && o.active() && o.remaining() > 0)
                .sorted(Comparator.comparingLong(CargoCommerceBook.Offer::unitPrice)
                        .thenComparing(CargoCommerceBook.Offer::id)).toList();
        var open = book.open(policy.id());
        long offerLimit = Math.max(highestBid, open.map(MasterCityTradeBook.Contract::price).orElse(0L));
        for (var offer : active) {
            if (book.isImportOffer(offer.id()) || !MasterCitySupplyPlan.external(binding, offer.warehouse(), offer.owner())) {
                if (cityAsk == 0) cityAsk = offer.unitPrice();
                continue;
            }
            if (offer.unitPrice() > offerLimit) continue;
            var permissions = CargoOwners.get(server).access("offer/" + offer.id(), offer.creator(),
                    CargoTrainRegistry.AccessMode.PUBLIC);
            if (!CargoOwners.permits(server, MasterCityTradeService.payer(), permissions)) continue;
            var source = CargoWarehouseRegistry.get(server).find(offer.warehouse()).orElse(null);
            if (source == null || !CargoWarehouseRegistry.access(server, source).owner().equals(offer.owner())) continue;
            int stock = stocks.computeIfAbsent(source.id(), id -> CargoFulfillment.available(server, source, type));
            int usable = Math.min(stock, offer.remaining());
            if (usable == 0) continue;
            // Two listings from one warehouse can never count the same physical item twice.
            stocks.put(source.id(), stock - usable);
            quantity += usable;
            sellers.add(new Seller(offer, source, usable));
        }
        return new Supply((int) Math.min(Integer.MAX_VALUE, quantity), cityAsk, sellers);
    }
}
