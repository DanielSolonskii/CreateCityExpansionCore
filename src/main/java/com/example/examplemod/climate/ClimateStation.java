package com.example.examplemod.climate;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import java.util.ArrayList;
import java.util.List;

public final class ClimateStation {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreateCityExpansionCore.MODID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreateCityExpansionCore.MODID);
    public static final net.neoforged.neoforge.registries.DeferredBlock<Block> CONTROLLER =
            BLOCKS.register("climate_controller", () -> new ClimateController(BlockBehaviour.Properties.of().strength(3).sound(SoundType.METAL).noOcclusion()));
    private static final DeferredRegister<net.minecraft.world.level.block.entity.BlockEntityType<?>> TYPES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE, CreateCityExpansionCore.MODID);
    static final java.util.function.Supplier<net.minecraft.world.level.block.entity.BlockEntityType<ClimateMachine>> MACHINE =
            TYPES.register("climate_controller", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder.of(ClimateMachine::new, CONTROLLER.get()).build(null));

    public static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(CONTROLLER);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TYPES.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTab() == CreateCityExpansionCore.INDUSTRIAL_TAB.get()) event.accept(CONTROLLER.get());
        });
    }

    public static Plan plan(Tier tier) {
        return ClimateBlueprints.current(tier);
    }
}
