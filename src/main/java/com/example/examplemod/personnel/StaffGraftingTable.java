package com.example.examplemod.personnel;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

final class StaffGraftingTable extends BlockEntity {
    StaffGraftingTable(BlockPos pos, BlockState state) {
        super(StaffBench.GRAFTING_TYPE.get(),pos,state);
    }

    static final class Block extends StaffWorkBlocks implements EntityBlock {
        private static final MapCodec<Block> CODEC = simpleCodec(Block::new);
        Block(Properties properties) { super(properties); }
        @Override protected MapCodec<Block> codec() { return CODEC; }
        @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new StaffGraftingTable(pos,state); }
    }
}
