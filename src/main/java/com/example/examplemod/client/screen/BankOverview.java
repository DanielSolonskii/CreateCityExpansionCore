package com.example.examplemod.client.screen;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Values from one full snapshot. The wallet already excludes savings and project reserves. */
record BankOverview(String savings, int incoming, List<Contact> recent) {
    record Contact(UUID id, String name) {}

    static BankOverview read(CompoundTag state) {
        BigInteger total = BigInteger.ZERO;
        for (Tag raw : state.getList("Accounts", 10)) {
            total = total.add(BigInteger.valueOf(((CompoundTag) raw).getLong("Balance")));
        }
        var peers = new LinkedHashMap<UUID, Contact>();
        int incoming = 0;
        for (Tag raw : state.getList("History", 10)) addPeer(peers, (CompoundTag) raw);
        for (Tag raw : state.getList("Requests", 10)) {
            var request = (CompoundTag) raw;
            addPeer(peers, request);
            if (request.getBoolean("Incoming") && request.getString("State").equals("OPEN")) incoming++;
        }
        return new BankOverview(String.format(Locale.US, "%,d", total).replace(',', ' '), incoming,
                List.copyOf(peers.values()));
    }

    private static void addPeer(LinkedHashMap<UUID, Contact> peers, CompoundTag entry) {
        if (entry.hasUUID("Peer")) {
            UUID id = entry.getUUID("Peer");
            peers.putIfAbsent(id, new Contact(id, ClientPlayerNames.display(id,entry.getString("Name"))));
        }
    }

    List<Contact> contacts(UUID owner, List<Contact> online, String query) {
        var peers = new LinkedHashMap<UUID, Contact>();
        for (var contact : recent) peers.put(contact.id(), contact);
        // Keep recent order but prefer the current player name.
        for (var contact : online) peers.put(contact.id(), contact);
        peers.remove(owner);
        String filter = query.strip().toLowerCase(Locale.ROOT);
        var matches = new ArrayList<Contact>();
        for (var contact : peers.values()) {
            if (contact.name().toLowerCase(Locale.ROOT).contains(filter)
                    || contact.id().toString().startsWith(filter)) matches.add(contact);
        }
        return matches;
    }

    static String error(long value, long maximum, long available, boolean request) {
        if (value <= 0) return "invalid";
        if (value > maximum) return "maximum";
        if (!request && value > available) return "funds";
        return "";
    }
}
