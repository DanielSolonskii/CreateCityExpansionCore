package com.example.examplemod.presentation;

import com.example.examplemod.noticeboard.NoticeBoardLayoutCheck;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public final class PresentationCheck {
    public static void main(String[] args) throws IOException {
        NoticeBoardLayoutCheck.main(args);
        CitySlidesCheck.main(args);
        BlockPos center = new BlockPos(-16, 104, 31);
        for (Direction face : Direction.Plane.HORIZONTAL) {
            var layout = new DisplayLayout(center, face);
            var positions = new HashSet<BlockPos>();
            for (int slot = 0; slot < DisplayLayout.COUNT; slot++) {
                BlockPos pos = layout.position(slot);
                check(positions.add(pos), "overlapping panel tiles");
                check(layout.equals(DisplayLayout.fromTile(pos, face, slot)), "interaction at " + pos);
            }
            check(positions.size() == 25 && center.equals(layout.position(DisplayLayout.MIDDLE)), "5 × 5 centre");
            check(positions.contains(center.above(2).relative(face.getCounterClockWise(), 2)), "top right");
        }

        var poster = PresentationDeck.initial(true);
        var all = PresentationDeck.initial(false);
        String cover = CitySlides.COVER.id();
        check(poster.slides().size() == 1 && poster.slide() == CitySlides.ALL.getFirst(), "poster has no title");
        check(all.slides().size() == CitySlides.ALL.size() + 1 && all.slide() == CitySlides.COVER, "cover first");
        check("BIG CITY LIFE".equals(all.slide().title().getString()), "server name");
        check(all.step(false).slide() == poster.slide(), "cover to first structure");
        check(all.step(false).step(true).equals(all), "back to cover");
        check(all.step(true).current() == all.slides().size() - 1, "wrap to last");
        check(all.step(true).step(false).equals(all), "wrap to first");
        String a = poster.slides().getFirst();
        String b = all.slides().getLast();
        var ordered = List.of(cover, b, a, b);
        var deck = PresentationDeck.fromEditor(false, ordered, 2);
        check(deck != null && deck.slide().id().equals(a), "starting slide");
        var tag = new CompoundTag();
        deck.save(tag);
        check(deck.equals(PresentationDeck.load(tag, false)), "order, repeats and position after reload");
        check(PresentationDeck.load(tag, true).slides().equals(List.of(b)), "single poster image");
        var old = new ListTag();
        old.add(StringTag.valueOf("removed_1"));
        old.add(StringTag.valueOf(a));
        tag.put("Slides", old);
        check(PresentationDeck.load(tag, false).slides().equals(List.of(cover, a)), "retired ID migration");
        old.clear();
        for (int i = 0; i < 64; i++) old.add(StringTag.valueOf(i % 2 == 0 ? a : b));
        tag.putInt("Current", 0);
        var migrated = PresentationDeck.load(tag, false);
        check(migrated.slide() == CitySlides.COVER && migrated.slides().size() == 65, "full legacy deck");
        tag.putInt("Current", 63);
        migrated = PresentationDeck.load(tag, false);
        check(migrated.current() == 64 && migrated.slide().id().equals(b), "legacy position");
        migrated.save(tag);
        check(migrated.equals(PresentationDeck.load(tag, false)), "no duplicate title after migration");
        var cleared = PresentationDeck.fromEditor(false, List.of(cover), 0);
        check(cleared != null && cleared.step(true).equals(cleared), "title remains after clearing");
        cleared.save(tag);
        check(cleared.equals(PresentationDeck.load(tag, false)), "cover-only reload");
        check(PresentationDeck.fromEditor(true, List.of(cover), 0) == null, "title as poster");
        check(PresentationDeck.fromEditor(true, List.of(a), 0).equals(poster), "ordinary poster");
        check(PresentationDeck.fromEditor(true, ordered, 0) == null, "multiple poster images");
        check(PresentationDeck.fromEditor(false, List.of(), 0) == null, "empty deck");
        check(PresentationDeck.fromEditor(false, List.of(a), 0) == null, "missing title");
        check(PresentationDeck.fromEditor(false, List.of(a, cover), 0) == null, "moved title");
        check(PresentationDeck.fromEditor(false, List.of(cover, a, cover), 0) == null, "duplicate title");
        check(PresentationDeck.fromEditor(false, List.of(cover, "unknown_1"), 0) == null, "invalid slide");
        check(PresentationDeck.fromEditor(false, ordered, -1) == null, "negative index");
        check(PresentationDeck.fromEditor(false, ordered, ordered.size()) == null, "past end");
        var full = new ArrayList<>(Collections.nCopies(64, a));
        full.addFirst(cover);
        check(PresentationDeck.fromEditor(false, full, 64) != null, "full deck");
        full.add(b);
        check(PresentationDeck.fromEditor(false, full, 0) == null, "oversized deck");
        System.out.println("PASS: presentation placement, BIG CITY LIFE cover, navigation, migration and editor validation");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
