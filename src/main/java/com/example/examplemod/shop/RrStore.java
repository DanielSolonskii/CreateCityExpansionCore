package com.example.examplemod.shop;

import com.example.examplemod.shop.RrProduct.Delivery;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Trial wallet and purchases live together. Only the server thread writes to this world save. */
public final class RrStore extends SavedData {
    public enum Action { VIEW, BUY, WEAR, REMOVE, USE }
    public enum Result { OK, PURCHASED, USED, OWNED, SHORT, LOCKED, INVALID, STALE, FULL, WAIT }
    static final int LIMIT = 9_999_999;
    static final int STOCK_LIMIT = 999;
    static final Account EMPTY = new Account(0, 0, Map.of(), Map.of());
    private final Map<UUID, Account> accounts = new HashMap<>();
    RrCatalog catalog = RrCatalog.DEFAULT;

    public record Account(long revision, int balance, Map<String, Integer> stock, Map<Delivery, String> equipped) {
        public Account {
            stock = Map.copyOf(stock);
            equipped = Map.copyOf(equipped);
        }
        public int count(RrProduct product) { return stock.getOrDefault(product.key, 0); }
        public boolean wearing(RrProduct product) { return product.key.equals(equipped.get(product.delivery)); }
    }

    static RrStore get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(RrStore::new, RrStore::load, null), "ccec_rr_trial");
    }

    Account account(UUID id) { return accounts.getOrDefault(id, EMPTY); }

    private void update(UUID id, int balance, Map<String, Integer> stock, Map<Delivery, String> equipped) {
        accounts.put(id, new Account(account(id).revision + 1, balance, stock, equipped));
        setDirty();
    }

    boolean grant(UUID id, int amount) {
        var current = account(id);
        if (amount <= 0 || amount > LIMIT - current.balance) return false;
        update(id, current.balance + amount, current.stock, current.equipped);
        return true;
    }

    Result apply(UUID id, RrNetwork.Request request) {
        if (request.action() == Action.VIEW) return Result.OK;
        var item = RrProduct.find(request.product());
        if (item == null) return Result.INVALID;
        var current = account(id);
        // Any accepted mutation invalidates older orders, even for repeatable bundles.
        if (current.revision != request.revision()) return Result.STALE;
        int count = current.count(item);
        if (request.action() == Action.BUY) {
            var offer = catalog.offers().get(item);
            if (offer == null) return Result.INVALID;
            if (request.quote() != offer.price() || request.quantity() != offer.quantity()) return Result.STALE;
            if (!item.consumable() && count > 0) return Result.OWNED;
            if (current.balance < offer.price()) return Result.SHORT;
            if (count > STOCK_LIMIT - offer.quantity()) return Result.FULL;
            var stock = new HashMap<>(current.stock);
            stock.put(item.key, count + offer.quantity());
            update(id, current.balance - offer.price(), stock, current.equipped);
            return Result.PURCHASED;
        }
        if (count == 0) return Result.LOCKED;
        if (request.action() == Action.USE) {
            if (!item.consumable()) return Result.INVALID;
            var stock = new HashMap<>(current.stock);
            if (count == 1) stock.remove(item.key);
            else stock.put(item.key, count - 1);
            update(id, current.balance, stock, current.equipped);
            return Result.USED;
        }
        if (item.consumable()) return Result.INVALID;
        var equipped = new HashMap<>(current.equipped);
        if (request.action() == Action.WEAR) equipped.put(item.delivery, item.key);
        else if (request.action() == Action.REMOVE) equipped.remove(item.delivery, item.key);
        else return Result.INVALID;
        if (!equipped.equals(current.equipped)) update(id, current.balance, current.stock, equipped);
        return Result.OK;
    }

    static RrStore load(CompoundTag root, HolderLookup.Provider lookup) {
        var data = new RrStore();
        for (var entry : root.getList("Accounts", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            if (!row.hasUUID("Player")) continue;
            int balance = row.getInt("Balance");
            var items = row.getCompound("Stock");
            var stock = new HashMap<String, Integer>();
            var equipped = new HashMap<Delivery, String>();
            for (var key : items.getAllKeys()) {
                int count = items.getInt(key);
                if (count <= 0 || count > STOCK_LIMIT) continue;
                stock.put(key, count);
                var item = RrProduct.find(key);
                if (item != null && !item.consumable() && row.getCompound("Equipped").getBoolean(key)) {
                    equipped.put(item.delivery, key);
                }
            }
            data.accounts.put(row.getUUID("Player"), new Account(row.getLong("Revision"),
                    balance >= 0 && balance <= LIMIT ? balance : 0, stock, equipped));
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        var list = new ListTag();
        accounts.forEach((id, account) -> {
            var row = new CompoundTag();
            row.putUUID("Player", id);
            row.putLong("Revision", account.revision);
            row.putInt("Balance", account.balance);
            var items = new CompoundTag();
            account.stock.forEach(items::putInt);
            row.put("Stock", items);
            var equipped = new CompoundTag();
            account.equipped.values().forEach(key -> equipped.putBoolean(key, true));
            row.put("Equipped", equipped);
            list.add(row);
        });
        root.put("Accounts", list);
        return root;
    }
}
