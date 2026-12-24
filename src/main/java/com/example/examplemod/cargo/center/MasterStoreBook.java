package com.example.examplemod.cargo.center;

import net.minecraft.nbt.*;
import java.util.*;

/** Part of the economy save. A basket, its escrow and the volume behind prices commit together. */
final class MasterStoreBook {
    static final int MAX_LINES = 12;
    static final int MAX_TRIPS = 32;
    final LinkedHashMap<UUID,CompoundTag> orders = new LinkedHashMap<>();
    final LinkedHashSet<UUID> active = new LinkedHashSet<>();
    final Set<UUID> airborne = new LinkedHashSet<>();
    private final Map<String,CompoundTag> market = new HashMap<>();
    private final Map<String,Integer> imported = new HashMap<>();
    private long day = Long.MIN_VALUE;
    final Set<UUID> automatic = new LinkedHashSet<>();
    final Set<UUID> live = new LinkedHashSet<>();
    int demandCursor;
    int netDemand(String id,long now) {
        int units = 0;
        for (Tag tag : history(id)) {
            long[] trade = ((LongArrayTag)tag).getAsLongArray();
            if (trade[0] > now - 86_400_000L) units += (int)(trade[3]-trade[4]);
        }
        return Math.max(0,units);
    }
    List<String> demand(long now) {
        return market.keySet().stream().filter(k -> pressure(k,now) > 0 && market.get(k).getLong("Time") > now - 86_400_000)
                .sorted(Comparator.<String>comparingDouble(k -> pressure(k,now)).reversed().thenComparing(k -> k))
                .toList();
    }

    static ListTag legs(CompoundTag order) { return order.getList("Trips",Tag.TAG_COMPOUND); }

    void add(CompoundTag order) {
        UUID id = order.getUUID("Id");
        if (orders.putIfAbsent(id, order) != null) throw new IllegalArgumentException("master_order_unknown");
        if (!order.getBoolean("Closed")) {
            if (order.getBoolean("Air")) airborne.add(id);
            else active.add(id);
        }
    }

    void finish(UUID id) {
        active.remove(id);
        airborne.remove(id);
        orders.get(id).remove("Problem");
        orders.get(id).putBoolean("Closed",true);
        // Keep all outstanding liabilities. Older closed trips retain their unique ID in CargoCommerceBook.
        if (orders.size() > 1024) {
            var it = orders.values().iterator();
            while (orders.size() > 1024 && it.hasNext()) {
                var row = it.next();
                if (row.getBoolean("Closed") && (!row.getBoolean("Air")
                        || System.currentTimeMillis()-row.getLong("Created")>=AirdropRules.COOLDOWN)) it.remove();
            }
        }
    }

    int used(long period,String id) { return day == period ? imported.getOrDefault(id,0) : 0; }

    void consume(long period,String id,int units) {
        if (day != period) { imported.clear(); day = period; }
        imported.merge(id,units,Math::addExact);
    }

    /** Only proven deliveries affect the market. Half the imbalance dissipates every six hours. */
    double pressure(String id,long now) {
        var t = market.get(id);
        if (t == null) return 0;
        return t.getDouble("Pressure") * Math.pow(.5, Math.max(0, now - t.getLong("Time")) / 21_600_000d);
    }

    void volume(String id,int net,long now,long price,long bid) {
        if (net == 0 || id.isBlank()) return;
        var t = market.computeIfAbsent(id,k -> new CompoundTag());
        // Expensive machines trade in smaller lots. Clamp impact even on a single very large delivery.
        t.putDouble("Pressure",Math.clamp(pressure(id,now) + net / Math.clamp(1280d / Math.sqrt(Math.max(1,price)/10d),32,1280), -.30, .30));
        t.putLong("Time",now);
        var history = t.getList("History",Tag.TAG_LONG_ARRAY);
        history.add(new LongArrayTag(new long[]{now,bid,price,Math.max(net,0),Math.max(-net,0)}));
        if (history.size() > 48) history.removeFirst();
        t.put("History",history);
    }

    ListTag history(String id) {
        return market.containsKey(id) ? market.get(id).getList("History",Tag.TAG_LONG_ARRAY).copy() : new ListTag();
    }

    CompoundTag save() {
        var result = new CompoundTag();
        var rows = new ListTag();
        orders.values().forEach(order -> rows.add(order.copy()));
        result.put("Orders",rows);
        var generated = new ListTag();
        for (UUID id : automatic) generated.add(NbtUtils.createUUID(id));
        result.put("Automatic",generated);
        var current = new ListTag();
        for (UUID id : live) current.add(NbtUtils.createUUID(id));
        result.put("Live",current);
        result.putInt("DemandCursor",demandCursor);
        var rates = new CompoundTag();
        market.forEach((key,value) -> rates.put(key,value.copy()));
        result.put("Market",rates);
        result.putLong("Day",day);
        var quotas = new CompoundTag();
        imported.forEach(quotas::putInt);
        result.put("Imported",quotas);
        return result;
    }

    void load(CompoundTag root) {
        orders.clear(); active.clear(); airborne.clear(); market.clear(); imported.clear();
        day = root.getLong("Day");
        demandCursor = Math.max(0,root.getInt("DemandCursor"));
        automatic.clear(); live.clear();
        for (Tag id : root.getList("Automatic",Tag.TAG_INT_ARRAY)) automatic.add(NbtUtils.loadUUID(id));
        for (Tag id : root.getList("Live",Tag.TAG_INT_ARRAY)) if (automatic.contains(NbtUtils.loadUUID(id))) live.add(NbtUtils.loadUUID(id));
        var quotas = root.getCompound("Imported");
        for (String id : quotas.getAllKeys()) imported.put(id,quotas.getInt(id));
        var rates = root.getCompound("Market");
        for (String id : rates.getAllKeys()) {
            var rate = rates.getCompound(id);
            if (!Double.isFinite(rate.getDouble("Pressure")) || Math.abs(rate.getDouble("Pressure")) > .30
                    || rate.getList("History",Tag.TAG_LONG_ARRAY).size() > 48)
                throw new IllegalArgumentException("Invalid city market sample");
            for (Tag raw : rate.getList("History",Tag.TAG_LONG_ARRAY)) {
                var sample = ((LongArrayTag)raw).getAsLongArray();
                if (sample.length != 5 || sample[3] < 0 || sample[4] < 0)
                    throw new IllegalArgumentException("Invalid city trade history");
            }
            market.put(id,rate.copy());
        }
        var shipments = new HashSet<UUID>();
        for (Tag tag : root.getList("Orders",Tag.TAG_COMPOUND)) {
            var order = ((CompoundTag)tag).copy();
            if (order.getBoolean("Air")) {
                int size = order.getList("Cargo",Tag.TAG_COMPOUND).size();
                if (!order.hasUUID("Buyer") || !order.contains("Origin",Tag.TAG_LONG)
                        || net.minecraft.resources.ResourceLocation.tryParse(order.getString("Dimension"))==null
                        || size>AirdropRules.CAPACITY || (size==0)!=order.getBoolean("Closed"))
                    throw new IllegalArgumentException("Invalid airdrop");
                add(order);
                continue;
            }
            if (!order.hasUUID("Buyer") || !order.hasUUID("Source") || !order.hasUUID("Target")
                    || legs(order).isEmpty() || legs(order).size() > MAX_TRIPS)
                throw new IllegalArgumentException("Invalid city basket");
            for (Tag raw : legs(order)) {
                var trip = (CompoundTag)raw;
                if (!shipments.add(trip.getUUID("Shipment")) || trip.getInt("Quantity") < 1
                        || trip.getInt("Quantity") > 4096 || trip.getLong("Price") < 1 || trip.getString("Id").isBlank())
                    throw new IllegalArgumentException("Invalid city consignment");
            }
            add(order);
        }
    }
}
