package com.example.examplemod.quarry;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

public final class Quarry {
    public static final String ID="createcityexpansioncore";
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,ID);
    private static BlockBehaviour.Properties metal(){return BlockBehaviour.Properties.of().strength(4).sound(SoundType.METAL).noOcclusion();}

    public static final java.util.function.Supplier<QuarryController> CONTROLLER=BLOCKS.register("quarry_controller",()->new QuarryController(metal()));
    static final java.util.function.Supplier<Block> CUTTER=BLOCKS.register("quarry_cutting_head",()->new DrillPart(1));
    static final java.util.function.Supplier<BlockEntityType<QuarryMachine>> MACHINE=TYPES.register("quarry_controller",()->BlockEntityType.Builder.of(QuarryMachine::new,CONTROLLER.get()).build(null));

    private static final class DrillPart extends Block {
        private final net.minecraft.world.phys.shapes.VoxelShape outline;
        DrillPart(int inset){
            super(metal());
            outline=Block.box(inset,0,inset,16-inset,16,16-inset);
        }
        @Override protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state,
                net.minecraft.world.level.BlockGetter world,net.minecraft.core.BlockPos pos,
                net.minecraft.world.phys.shapes.CollisionContext context){
            return outline;
        }
    }

    private static void migrate(String oldPath,String block,String item){
        var old=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ID,oldPath);
        BLOCKS.addAlias(old,net.minecraft.resources.ResourceLocation.parse(block));
        ITEMS.addAlias(old,net.minecraft.resources.ResourceLocation.parse(item));
    }

    public static void register(IEventBus bus){
        ITEMS.registerSimpleBlockItem("quarry_controller",CONTROLLER);
        ITEMS.registerSimpleBlockItem("quarry_cutting_head",CUTTER);
        migrate("quarry_bridge_drive","create:gearbox","create:gearbox");
        migrate("quarry_drill_rod","create:piston_extension_pole","create:piston_extension_pole");
        migrate("quarry_shelf_lift",ID+":mine_frame",ID+":shelf_belt");
        BLOCKS.register(bus);ITEMS.register(bus);TYPES.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if(e.getTab()==CreateCityExpansionCore.INDUSTRIAL_TAB.get()){
                e.accept(CONTROLLER.get());e.accept(CUTTER.get());
            }
        });
    }
}
