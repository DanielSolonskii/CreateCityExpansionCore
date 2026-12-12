package com.example.examplemod.noticeboard;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

/** Contiguous horizontal strips, ordered from the viewer's top left. Holes never carry text. */
record NoticeBoardLayout(List<List<BlockPos>> strips, Set<BlockPos> panels) {
    static final int SIDE = 8;
    static final int LINES = 4;
    static final int CHARS = 20;

    static NoticeBoardLayout scan(Level level, BlockPos origin, Direction facing) {
        return scan(origin, facing, pos -> {
            if (!level.hasChunkAt(pos)) return false;
            var state = level.getBlockState(pos);
            return state.is(NoticeBoards.BLOCK.get()) && state.getValue(NoticeBoard.FACING) == facing;
        });
    }

    // Include the proposed block before placement. Reject oversized components without scanning the world.
    static NoticeBoardLayout scan(BlockPos origin, Direction facing, Predicate<BlockPos> matches) {
        Direction right = facing.getCounterClockWise();
        Direction left = right.getOpposite();
        Direction[] around = {left, right, Direction.UP, Direction.DOWN};
        Set<BlockPos> found = new HashSet<>();
        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        pending.add(origin.immutable());
        found.add(origin.immutable());
        int minX = 0, maxX = 0, low = origin.getY(), high = low;
        while (!pending.isEmpty()) {
            BlockPos pos = pending.remove();
            for (Direction side : around) {
                BlockPos next = pos.relative(side);
                if (found.contains(next) || !matches.test(next)) continue;
                int x = column(next, right) - column(origin, right);
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                low = Math.min(low, next.getY());
                high = Math.max(high, next.getY());
                if (maxX - minX >= SIDE || high - low >= SIDE) return null;
                found.add(next);
                pending.add(next);
            }
        }
        List<List<BlockPos>> strips = new ArrayList<>();
        for (BlockPos start : found) {
            if (found.contains(start.relative(left))) continue;
            List<BlockPos> strip = new ArrayList<>();
            for (BlockPos pos = start; found.contains(pos); pos = pos.relative(right)) strip.add(pos);
            strips.add(List.copyOf(strip));
        }
        strips.sort(Comparator.<List<BlockPos>>comparingInt(s -> s.getFirst().getY()).reversed()
                .thenComparingInt(s -> column(s.getFirst(), right)));
        return new NoticeBoardLayout(List.copyOf(strips), Set.copyOf(found));
    }

    private static int column(BlockPos pos, Direction right) {
        return pos.getX() * right.getStepX() + pos.getZ() * right.getStepZ();
    }

    int stripAt(BlockPos pos) {
        for (int i = 0; i < strips.size(); i++) {
            if (strips.get(i).contains(pos)) return i;
        }
        throw new IllegalArgumentException("Position outside the notice board");
    }

    // Only the strip bridged by the new panel can concatenate two existing announcements.
    boolean overlaps(BlockPos inserted, ToIntFunction<BlockPos> occupiedRows) {
        List<BlockPos> strip = strips.get(stripAt(inserted));
        int gap = strip.indexOf(inserted);
        if (gap == 0 || gap == strip.size() - 1) return false;
        int left = 0;
        for (int i = 0; i < gap; i++) left |= occupiedRows.applyAsInt(strip.get(i));
        for (int i = gap + 1; i < strip.size(); i++) {
            if ((left & occupiedRows.applyAsInt(strip.get(i))) != 0) return true;
        }
        return false;
    }

    int lineCount() {
        return strips.size() * LINES;
    }

    int capacity(int line) {
        return strips.get(line / LINES).size() * CHARS;
    }

    static boolean valid(String text, int limit) {
        return text.length() <= limit && text.chars().noneMatch(c -> c == '§' ||
                Character.isISOControl(c) || Character.isSurrogate((char)c) ||
                Character.getType(c) == Character.FORMAT || c == 0x2028 || c == 0x2029);
    }

    static String fragment(String text, int column) {
        int start = column * CHARS;
        return start >= text.length() ? "" : text.substring(start, Math.min(start + CHARS, text.length()));
    }
}
