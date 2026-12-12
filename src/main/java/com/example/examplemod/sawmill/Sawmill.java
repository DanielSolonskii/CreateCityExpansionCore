package com.example.examplemod.sawmill;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.function.Supplier;

public final class Sawmill {
    public static final String ID="createcityexpansioncore";
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,ID);
    public static final Supplier<MillController> CONTROLLER=BLOCKS.register("sawmill_controller",()->new MillController(Properties.of().noOcclusion().strength(3).sound(SoundType.METAL)));
    public static final net.neoforged.neoforge.registries.DeferredBlock<CircularSaw> SAW=BLOCKS.register("circular_saw",()->new CircularSaw(Properties.of().strength(3).sound(SoundType.METAL).noOcclusion().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final net.neoforged.neoforge.registries.DeferredBlock<net.minecraft.world.level.block.Block> TRESTLE=BLOCKS.register("sawmill_trestle",
            ()->new BiotechBlock(Properties.of().strength(2.5f).sound(SoundType.METAL)));
    public static final Supplier<Grafter> TOOL=ITEMS.register("grafting_tool",()->new Grafter(new net.minecraft.world.item.Item.Properties().stacksTo(1)));
    static final Supplier<BlockEntityType<VineNode>> NODE=TYPES.register("biotech_vines",()->BlockEntityType.Builder.of(VineNode::new,TRESTLE.get()).build(null));
    static final Supplier<BlockEntityType<SawRotor>> ROTOR=TYPES.register("saw_rotor",()->BlockEntityType.Builder.of(SawRotor::new,SAW.get()).build(null));
    static final Supplier<BlockEntityType<MillMachine>> MACHINE=TYPES.register("sawmill_controller",()->BlockEntityType.Builder.of(MillMachine::new,CONTROLLER.get()).build(null));
    public static void register(IEventBus bus){
        ITEMS.register("sawmill_controller",()->new MillController.Item(CONTROLLER.get(),new net.minecraft.world.item.Item.Properties()));ITEMS.registerSimpleBlockItem(SAW);ITEMS.registerSimpleBlockItem(TRESTLE);
        BLOCKS.register(bus);ITEMS.register(bus);TYPES.register(bus);
        bus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event)->{
            if(event.getTab()==CreateCityExpansionCore.INDUSTRIAL_TAB.get()){event.accept(CONTROLLER.get());event.accept(SAW.get());event.accept(TRESTLE.get());event.accept(TOOL.get());}
        });
    }
}

