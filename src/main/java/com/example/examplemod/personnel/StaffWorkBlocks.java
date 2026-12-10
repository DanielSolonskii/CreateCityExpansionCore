package com.example.examplemod.personnel;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.function.Supplier;

class StaffWorkBlocks extends HorizontalDirectionalBlock {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Personnel.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Personnel.ID);
    static final Supplier<StaffWorkBlocks> COMPUTER = workstation("workshop_computer", SoundType.METAL, StaffComputerBlock::new);
    static final Supplier<StaffWorkBlocks> TEST_BENCH = workstation("mechanism_test_bench", SoundType.METAL, StaffBench.Block::new);
    static final Supplier<StaffWorkBlocks> GRAFTING_TABLE = workstation("grafting_table", SoundType.WOOD, StaffGraftingTable.Block::new);
    static final Supplier<StaffWorkBlocks> DAIRY_BENCH = workstation("dairy_bench", SoundType.METAL, SpecialistStation.Block::new);
    static final Supplier<StaffWorkBlocks> PRESERVING_KETTLE = workstation("preserving_kettle", SoundType.METAL, SpecialistStation.Block::new);
    static final Supplier<StaffWorkBlocks> ARMORER_BENCH = workstation("armorer_bench", SoundType.WOOD, SpecialistStation.Block::new);
    static final net.neoforged.neoforge.registries.DeferredBlock<SampleCabinet> CABINET = BLOCKS.register("sample_cabinet",
            () -> new SampleCabinet(Properties.of().strength(2.5f).sound(SoundType.METAL).noOcclusion()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    private static final MapCodec<StaffWorkBlocks> CODEC = simpleCodec(StaffWorkBlocks::new);

    private static Supplier<StaffWorkBlocks> workstation(String name, SoundType sound, java.util.function.Function<Properties,StaffWorkBlocks> factory) {
        var block = BLOCKS.register(name, () -> factory.apply(Properties.of().strength(2.5f).sound(sound).noOcclusion()));
        ITEMS.registerSimpleBlockItem(block);
        return block;
    }

    static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(CABINET);
        SpecialistStation.TYPES.register(bus);
        StaffBench.TYPES.register(bus);
        TradeCounter.register(bus);
        CabinetMenu.MENUS.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener(StaffWorkBlocks::creative);
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTab() == CreateCityExpansionCore.INDUSTRIAL_TAB.get()) {
            event.accept(COMPUTER.get());
            event.accept(TEST_BENCH.get());
            event.accept(GRAFTING_TABLE.get());
            event.accept(DAIRY_BENCH.get());
            event.accept(PRESERVING_KETTLE.get());
            event.accept(ARMORER_BENCH.get());
            event.accept(CABINET.get());
        }
    }

    StaffWorkBlocks(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }
    @Override protected MapCodec<? extends StaffWorkBlocks> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
        return box(0, 0, 0, 16, 15, 16);
    }
}
