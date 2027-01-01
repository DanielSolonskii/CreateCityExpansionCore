package com.example.examplemod.shop;

import com.example.examplemod.wardrobe.WardrobeStyle.Slot;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Stable product IDs, independent of display order, translation and the client's selected tab. */
public enum RrProduct {
    BEETLE("beetle", Category.COMPANIONS, Delivery.COMPANION, 240, 1),
    WINGS("wings", Category.ORNAMENTS, Delivery.WINGS, 320, 1),
    RAINBOW("rainbow", Category.TRAILS, Delivery.TRAIL, 140, 1),
    ORBIT("orbit", Category.AURAS, Delivery.AURA, 180, 1),
    CONFETTI("confetti", Category.PARTY, Delivery.CHARGE, 60, 5),
    MOTH("moth", Category.COMPANIONS, Delivery.COMPANION, 280, 1),
    HALO("halo", Category.ORNAMENTS, Delivery.HAT, 180, 1),
    HELIX("helix", Category.TRAILS, Delivery.TRAIL, 160, 1),
    FIREFLIES("fireflies", Category.AURAS, Delivery.AURA, 160, 1),
    STAR("star", Category.ORNAMENTS, Delivery.NECK, 90, 1),
    HEARTS("hearts", Category.PARTY, Delivery.CHARGE, 40, 3),
    GAUGE("gauge", Category.ORNAMENTS, Delivery.CHEST, 130, 1),
    CLOCK("clock", Category.AURAS, Delivery.AURA, 200, 1),
    BLOSSOM("blossom", Category.TRAILS, Delivery.TRAIL, 120, 1),
    SPARKS("sparks", Category.TRAILS, Delivery.TRAIL, 80, 1),
    FROST("frost", Category.TRAILS, Delivery.TRAIL, 120, 1),
    STEAM("steam", Category.TRAILS, Delivery.TRAIL, 100, 1);

    public enum Category { ORNAMENTS, TRAILS, AURAS, COMPANIONS, PARTY }
    public enum Delivery {
        COMPANION, TRAIL, CHARGE, AURA,
        HAT(Slot.HAT, 7), NECK(Slot.NECK, 7),
        CHEST(Slot.CHEST, 13), WINGS(Slot.WINGS, 12);

        public final Slot slot;
        public final int variant;
        Delivery() { this(null, 0); }
        Delivery(Slot slot, int variant) {
            this.slot = slot;
            this.variant = variant;
        }
    }
    public static final List<RrProduct> CATALOG = List.of(values());
    public final String key;
    public final Category category;
    public final Delivery delivery;
    public final int price;
    public final int quantity;

    RrProduct(String key, Category category, Delivery delivery, int price, int quantity) {
        this.key = key;
        this.category = category;
        this.delivery = delivery;
        this.price = price;
        this.quantity = quantity;
    }

    public boolean consumable() { return delivery == Delivery.CHARGE; }

    public static RrProduct find(String key) {
        for (var product : CATALOG) if (product.key.equals(key)) return product;
        return null;
    }

    public Component label() { return text(key); }
    public static Component text(String key, Object... args) {
        return Component.translatable("gui.createcityexpansioncore.rr." + key, args);
    }
    public static Component categoryName(Category category) {
        return text(category.name().toLowerCase(Locale.ROOT));
    }
}
