package com.example.examplemod.presentation;

import com.example.examplemod.noticeboard.NoticeBoardLayoutCheck;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

import java.io.IOException;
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
        check(poster.slides().size() == 1 && all.slides().size() == CitySlides.ALL.size(), "default selection");
        check(all.step(true).current() == all.slides().size() - 1, "wrap to last");
        check(all.step(true).step(false).equals(all), "wrap to first");
        String a = all.slides().getFirst();
        String b = all.slides().getLast();
        var ordered = List.of(b, a, b);
        var deck = PresentationDeck.fromEditor(false, ordered, 1);
        check(deck != null && deck.slide().id().equals(a), "starting slide");
        var tag = new CompoundTag();
        deck.save(tag);
        check(deck.equals(PresentationDeck.load(tag, false)), "order, repeats and position after reload");
        check(PresentationDeck.load(tag, true).slides().equals(List.of(b)), "single poster image");
        var old = new ListTag();
        old.add(StringTag.valueOf("removed_1"));
        old.add(StringTag.valueOf(a));
        tag.put("Slides", old);
        check(PresentationDeck.load(tag, false).equals(poster), "retired ID migration");
        check(PresentationDeck.fromEditor(true, ordered, 0) == null, "multiple poster images");
        check(PresentationDeck.fromEditor(false, List.of(), 0) == null, "empty deck");
        check(PresentationDeck.fromEditor(false, List.of("unknown_1"), 0) == null, "invalid slide");
        check(PresentationDeck.fromEditor(false, ordered, -1) == null, "negative index");
        check(PresentationDeck.fromEditor(false, ordered, ordered.size()) == null, "past end");
        check(PresentationDeck.fromEditor(false, Collections.nCopies(64, a), 63) != null, "full deck");
        check(PresentationDeck.fromEditor(false, Collections.nCopies(65, a), 0) == null, "oversized deck");
        System.out.println("PASS: presentation placement, navigation, persistence and editor validation");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
