package com.example.examplemod.personnel;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.function.Supplier;

final class StaffBench extends BlockEntity {
    static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,Personnel.ID);
    static final Supplier<BlockEntityType<StaffBench>> TYPE = TYPES.register("mechanism_test_bench",
            () -> BlockEntityType.Builder.of(StaffBench::new,StaffWorkBlocks.TEST_BENCH.get()).build(null));

    static final Supplier<BlockEntityType<StaffGraftingTable>> GRAFTING_TYPE = TYPES.register("grafting_table",
            () -> BlockEntityType.Builder.of(StaffGraftingTable::new,StaffWorkBlocks.GRAFTING_TABLE.get()).build(null));

    static final Supplier<BlockEntityType<CabinetPlate>> PLATE_TYPE = TYPES.register("cabinet_plate",
            () -> BlockEntityType.Builder.of(CabinetPlate::new,StaffWorkBlocks.CABINET.get()).build(null));

    static final Supplier<BlockEntityType<ResearchComputer>> COMPUTER_TYPE = TYPES.register("workshop_computer",
            () -> BlockEntityType.Builder.of(ResearchComputer::new,StaffWorkBlocks.COMPUTER.get()).build(null));

    StaffBench(BlockPos pos, BlockState state) { super(TYPE.get(),pos,state); }

    static final class Block extends StaffWorkBlocks implements EntityBlock {
        private static final MapCodec<Block> CODEC = simpleCodec(Block::new);
        Block(Properties properties) { super(properties); }
        @Override protected MapCodec<Block> codec() { return CODEC; }
        @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new StaffBench(pos,state); }
    }
}
