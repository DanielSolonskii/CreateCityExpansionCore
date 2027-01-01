package com.example.examplemod.shop;

import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

/** An optional server-side allowlist. Removing a listing never revokes earlier purchases. */
public record RrCatalog(Map<RrProduct, Offer> offers) {
    public record Offer(int price, int quantity) {
        public Offer {
            if (price < 1 || price > RrStore.LIMIT || quantity < 1 || quantity > RrStore.STOCK_LIMIT)
                throw new IllegalArgumentException("Invalid price or bundle size");
        }
    }

    public RrCatalog {
        offers = Map.copyOf(offers);
        offers.forEach((product, offer) -> {
            if (!product.consumable() && offer.quantity != 1)
                throw new IllegalArgumentException("Permanent items are sold individually");
        });
    }

    public static final RrCatalog DEFAULT = defaults();
    private static RrCatalog defaults() {
        var entries = new EnumMap<RrProduct, Offer>(RrProduct.class);
        for (var item : RrProduct.CATALOG) entries.put(item, new Offer(item.price, item.quantity));
        return new RrCatalog(entries);
    }

    static RrCatalog load(Path path) {
        if (Files.notExists(path)) return DEFAULT;
        try (var reader = Files.newBufferedReader(path)) {
            return read(reader);
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().error("RR listings disabled, check {}", path, e);
            return new RrCatalog(Map.of());
        }
    }

    static RrCatalog read(Reader reader) {
        var entries = new EnumMap<RrProduct, Offer>(RrProduct.class);
        var rows = JsonParser.parseReader(reader).getAsJsonObject();
        for (var entry : rows.entrySet()) {
            if ("goggles".equals(entry.getKey())) continue; // Retired trial listing in older allowlists.
            var item = RrProduct.find(entry.getKey());
            if (item == null) throw new IllegalArgumentException("Unknown RR item " + entry.getKey());
            var row = entry.getValue().getAsJsonObject();
            int price = row.get("price").getAsBigDecimal().intValueExact();
            int quantity = row.has("quantity") ? row.get("quantity").getAsBigDecimal().intValueExact() : item.quantity;
            entries.put(item, new Offer(price, quantity));
        }
        return new RrCatalog(entries);
    }
}
