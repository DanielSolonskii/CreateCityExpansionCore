package com.example.examplemod.noticeboard;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

public final class NoticeBoardLayoutCheck {
    public static void main(String[] args) {
        BlockPos top = new BlockPos(-16, 55, 31);
        for (Direction face : Direction.Plane.HORIZONTAL) {
            Direction right = face.getCounterClockWise();
            BlockPos adjacent = top.relative(right);
            BlockPos far = top.relative(right, 2);
            var pair = NoticeBoardLayout.scan(top, face, adjacent::equals);
            check(pair.lineCount() == 4 && pair.capacity(0) == 40, "horizontal extension");
            check(pair.strips().equals(List.of(List.of(top, adjacent))), "viewer order " + face);
            check(!pair.overlaps(top, pos -> 15), "extend existing announcements to the left");
            check(!pair.overlaps(adjacent, pos -> 15), "extend existing announcements to the right");
            var vertical = NoticeBoardLayout.scan(top.below(), face, top::equals);
            check(vertical.lineCount() == 8 && vertical.capacity(4) == 20 && vertical.stripAt(top) == 0,
                    "vertical extension");
            check(!vertical.overlaps(top, pos -> 15), "occupied vertical neighbour");
            BlockPos outer = far.relative(right);
            var bridge = NoticeBoardLayout.scan(adjacent, face, Set.of(top, far, outer)::contains);
            check(bridge.overlaps(adjacent, pos -> pos.equals(far) ? 0 : 4), "overlap across empty panel");
            check(!bridge.overlaps(adjacent, pos -> pos.equals(top) ? 5 : 10), "bridge disjoint lines");
            check(!bridge.overlaps(adjacent, pos -> pos.equals(top) ? 15 : 0), "bridge empty strip");
            Set<BlockPos> arch = Set.of(top, adjacent, far, top.below(), far.below(), top.relative(face));
            var shape = NoticeBoardLayout.scan(far, face, arch::contains);
            check(shape.strips().equals(List.of(List.of(top, adjacent, far),
                    List.of(top.below()), List.of(far.below()))), "holes and separate planes");
            for (BlockPos pos : shape.panels()) {
                check(shape.equals(NoticeBoardLayout.scan(pos, face, arch::contains)), "origin independence " + pos);
            }
            Set<BlockPos> square = new HashSet<>();
            for (int row = 0; row < 8; row++) {
                for (int column = 0; column < 8; column++) square.add(top.below(row).relative(right, column));
            }
            var large = NoticeBoardLayout.scan(top, face, square::contains);
            check(large.lineCount() == 32 && large.capacity(31) == 160, "maximum rectangle");
            check(NoticeBoardLayout.scan(top.relative(right, 8), face, square::contains) == null, "too wide");
            check(NoticeBoardLayout.scan(top.above(), face, square::contains) == null, "too tall");
        }
        String text = "Ярмарка у ратуши в субботу с 10 часов";
        String first = NoticeBoardLayout.fragment(text, 0);
        String second = NoticeBoardLayout.fragment(text, 1);
        check((first + second).equals(text) && NoticeBoardLayout.fragment(text, 2).isEmpty(), "text split");
        check(NoticeBoardLayout.valid(text, 40) && !NoticeBoardLayout.valid(text, 20), "capacity");
        for (String invalid : List.of("§k", "a\nb", "\t", "abc\u202e", "x\u2028", "\u0000"))
            check(!NoticeBoardLayout.valid(invalid, 20), "single-line marker text");
        System.out.println("PASS: notice board expansion, orientation, gaps, layout bounds and text fragments");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
