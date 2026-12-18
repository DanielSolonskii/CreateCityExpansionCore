package com.example.examplemod.wardrobe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import static com.example.examplemod.wardrobe.WardrobeItem.Rarity.*;

/** Stable collection numbers 1..20. Zero leaves the player's own skin visible in that slot.
 * The order of slots is part of the v3 wire protocol. Saves use named slots. */
public record WardrobeStyle(List<Integer> choices) {
    public static final int COUNT = 20;
    public enum Slot {
        SKIN, HAT(3,4,5,7,9,11,13,14,15,16,17,18,20), EARS(1,2,3,4,5,6,8,10),
        MASK(2,4,10,12,19), NECK(1,3,4,6,7,8,9,12,15,16,17), TOP,
        CHEST(1,2,3,4,5,6,7,8,9,10,11,12,13,14,16,17,18,20),
        WAIST(1,2,6,9,17,19), LEGS, FEET, WINGS(6,7,8,12), BACK(4,9,11,12,13,15,20),
        TAIL(1,2,3,4,5,6,10);

        private final List<Integer> variants;
        Slot(Integer... variants) { this.variants = List.of(variants); }
        public boolean accepts(int n) {
            return n > 0 && n <= COUNT && (variants.isEmpty() || variants.contains(n));
        }
        public final String key = name().toLowerCase(Locale.ROOT);
        public Component label() { return WardrobeItem.text("style.slot." + key); }
    }

    public static final List<Slot> SLOTS = List.of(Slot.values());
    public static final WardrobeStyle EMPTY = new WardrobeStyle(Collections.nCopies(SLOTS.size(), 0));
    public static final List<Entry> CATALOG = catalog();

    /** A null slot denotes a complete outfit, never an additional equipped item. */
    public record Entry(Slot slot, int number) {
        public String key() {
            return (number < 10 ? "0" : "") + number + "_" + (slot == null ? "set" : slot.key);
        }
        public Component label() { return WardrobeItem.text("style." + key()); }
        public WardrobeItem.Rarity rarity() {
            var tier = switch (number) {
                case 2, 12 -> SPECIAL;
                case 7, 8, 10, 15 -> SUPER_RARE;
                case 1, 5, 6, 9, 11, 14 -> RARE;
                case 3, 4, 13, 16, 19 -> UNCOMMON;
                default -> COMMON;
            };
            if (slot == Slot.FEET || slot == Slot.LEGS) return COMMON;
            if (slot == Slot.TOP || slot == Slot.SKIN || slot == Slot.NECK) return tier == COMMON ? COMMON : UNCOMMON;
            return tier;
        }
    }

    private static List<Entry> catalog() {
        var entries = new ArrayList<Entry>();
        for (int n = 1; n <= COUNT; n++) entries.add(new Entry(null, n));
        for (var slot : SLOTS) for (int n = 1; n <= COUNT; n++) {
            if (slot.accepts(n)) entries.add(new Entry(slot, n));
        }
        return List.copyOf(entries);
    }

    public WardrobeStyle {
        choices = List.copyOf(choices);
        if (choices.size() != SLOTS.size()) throw new IllegalArgumentException("Invalid wardrobe slot count");
        for (var slot : SLOTS) {
            int value = choices.get(slot.ordinal());
            if (value != 0 && !slot.accepts(value)) throw new IllegalArgumentException("Invalid " + slot.key);
        }
    }

    public int get(Slot slot) { return choices.get(slot.ordinal()); }
    public boolean has(Entry entry) {
        if (entry.slot != null) return get(entry.slot) == entry.number;
        for (var slot : SLOTS) if (get(slot) != (slot.accepts(entry.number) ? entry.number : 0)) return false;
        return true;
    }

    public WardrobeStyle toggle(Entry entry) {
        var next = new ArrayList<>(choices);
        boolean remove = has(entry);
        for (var slot : SLOTS) {
            if (entry.slot == null || slot == entry.slot) {
                next.set(slot.ordinal(), !remove && slot.accepts(entry.number) ? entry.number : 0);
            }
        }
        return new WardrobeStyle(next);
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        for (var slot : SLOTS) if (get(slot) != 0) tag.putInt(slot.key, get(slot));
        return tag;
    }

    static WardrobeStyle load(CompoundTag tag) {
        var values = new ArrayList<Integer>();
        for (var slot : SLOTS) {
            int n = tag.getInt(slot.key);
            values.add(slot.accepts(n) ? n : 0);
        }
        return new WardrobeStyle(values);
    }

    void write(FriendlyByteBuf buf) { for (int value : choices) buf.writeByte(value); }
    static WardrobeStyle read(FriendlyByteBuf buf) {
        var values = new ArrayList<Integer>(SLOTS.size());
        for (var slot : SLOTS) values.add((int)buf.readUnsignedByte());
        return new WardrobeStyle(values);
    }
}
