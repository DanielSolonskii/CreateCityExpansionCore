package com.example.examplemod.presentation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** A single centre block holds the data for the entire 5 × 5 face. */
record DisplayLayout(BlockPos center, Direction facing) {
    static final int SIZE = 5;
    static final int COUNT = SIZE * SIZE;
    static final int MIDDLE = COUNT / 2;

    BlockPos position(int slot) {
        return center.relative(facing.getCounterClockWise(), slot % SIZE - SIZE / 2)
                .above(slot / SIZE - SIZE / 2);
    }

    static DisplayLayout fromTile(BlockPos pos, Direction facing, int slot) {
        BlockPos center = pos.relative(facing.getCounterClockWise(), SIZE / 2 - slot % SIZE)
                .above(SIZE / 2 - slot / SIZE);
        return new DisplayLayout(center, facing);
    }
}
