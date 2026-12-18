package com.example.examplemod.community;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Server-thread replay protection. Repeated polls must not recreate a revoked invitation or republish a notice. */
final class MayorDeskReceipts extends SavedData {
    private static final int LIMIT = 4096;
    private record Receipt(String fingerprint, String result) {}
    private final LinkedHashMap<UUID, Receipt> recent = new LinkedHashMap<>();

    static MayorDeskReceipts get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(MayorDeskReceipts::new, MayorDeskReceipts::load, null), "ccec_mayor_receipts");
    }

    String once(UUID request, UUID actor, UUID city, String kind, JsonObject args, Supplier<String> action) {
        String fingerprint = fingerprint(actor, city, kind, args);
        var previous = recent.get(request);
        if (previous != null) return previous.fingerprint.equals(fingerprint) ? previous.result : "stale";
        String result = action.get();
        recent.put(request, new Receipt(fingerprint, result));
        if (recent.size() > LIMIT) recent.pollFirstEntry();
        setDirty();
        return result;
    }

    private static String fingerprint(UUID actor, UUID city, String kind, JsonObject args) {
        // Field order can change between HTTP retries. Keep no private text in receipts.
        var sorted = new JsonObject();
        for (String key : new TreeSet<>(args.keySet())) sorted.add(key, args.get(key));
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(hash.digest((actor + "/" + city + "/" + kind + "/" + sorted)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static MayorDeskReceipts load(CompoundTag root, HolderLookup.Provider lookup) {
        var data = new MayorDeskReceipts();
        for (Tag raw : root.getList("Recent", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            if (data.recent.size() == LIMIT) break;
            if (row.hasUUID("Id") && row.getString("Fingerprint").length() == 64)
                data.recent.put(row.getUUID("Id"), new Receipt(row.getString("Fingerprint"), row.getString("Result")));
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        var rows = new ListTag();
        recent.forEach((request, receipt) -> {
            var row = new CompoundTag();
            row.putUUID("Id", request);
            row.putString("Fingerprint", receipt.fingerprint);
            row.putString("Result", receipt.result);
            rows.add(row);
        });
        root.put("Recent", rows);
        return root;
    }
}
