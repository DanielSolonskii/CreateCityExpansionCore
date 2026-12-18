package com.example.examplemod.wardrobe;

import net.minecraft.network.chat.Component;
import java.util.List;

public final class WardrobeItem {
    public static final WardrobeItem ALPHA_SUNGLASSES = new WardrobeItem("alpha_sunglasses", 1, Section.FACE, Rarity.SPECIAL);
    public static final WardrobeItem WATCH = new WardrobeItem("mechanical_watch", 2, Section.ACCESSORIES, Rarity.UNCOMMON);
    public static final WardrobeItem BAG = new WardrobeItem("botanist_satchel", 4, Section.ACCESSORIES, Rarity.COMMON);
    public static final List<WardrobeItem> CATALOG = List.of(ALPHA_SUNGLASSES, WATCH, BAG);

    public enum Section {
        ALL("all"), HEAD("head"), FACE("face"), CLOTHING("clothing"), BACK("backwear"), ACCESSORIES("accessories");

        private final String key;
        Section(String key) { this.key = key; }
        public Component label() { return text("slot." + key); }
        public List<WardrobeItem> items() {
            return this == ALL ? CATALOG : CATALOG.stream().filter(item -> item.section == this).toList();
        }
    }

    public enum Rarity {
        COMMON("common", 0xADB3BA),
        UNCOMMON("uncommon", 0x609EFF),
        RARE("rare", 0xFFA04B),
        SUPER_RARE("super_rare", 0xC08AFF),
        SPECIAL("special", 0xFF6868);

        public final int color;
        private final String key;
        Rarity(String key, int color) { this.key = key; this.color = color; }
        public Component label() { return text("rarity." + key).withColor(color); }
    }

    public final String id;
    public final int bit;
    private final Section section;
    public final Rarity rarity;

    WardrobeItem(String id, int bit, Section section, Rarity rarity) {
        this.id = id;
        this.bit = bit;
        this.section = section;
        this.rarity = rarity;
    }

    public Component name() { return text(id + ".name"); }
    public Component description() { return text(id + ".description"); }
    public Component unlockCondition() { return text(id + ".condition"); }
    public Component slot() { return section.label(); }

    public static net.minecraft.network.chat.MutableComponent text(String suffix) {
        return Component.translatable("gui.createcityexpansioncore.wardrobe." + suffix);
    }
}
