package com.example.examplemod.projectboard;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.SoundType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.registries.DeferredHolder;

@EventBusSubscriber(modid=CreateCityExpansionCore.MODID, bus=EventBusSubscriber.Bus.MOD)
public final class ProjectBoards {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "project_board");
    public static final DeferredHolder<net.minecraft.world.level.block.Block, BoardBlock> BLOCK = DeferredHolder.create(Registries.BLOCK, ID);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BoardEntity>> ENTITY = DeferredHolder.create(Registries.BLOCK_ENTITY_TYPE, ID);
    public static final DeferredHolder<MenuType<?>, MenuType<BoardMenu>> MENU = DeferredHolder.create(Registries.MENU, ID);

    @SubscribeEvent public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, ID, () -> new BoardBlock(BlockBehaviour.Properties.of().strength(2).sound(SoundType.WOOD).noOcclusion()));
        event.register(Registries.ITEM, ID, () -> new BlockItem(BLOCK.get(), new Item.Properties()));
        event.register(Registries.BLOCK_ENTITY_TYPE, ID, () -> BlockEntityType.Builder.of(BoardEntity::new, BLOCK.get()).build(null));
        event.register(Registries.MENU, ID, () -> IMenuTypeExtension.create(BoardMenu::new));
    }

    @SubscribeEvent public static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CreateCityExpansionCore.INDUSTRIAL_TAB.getKey())) event.accept(BLOCK.get());
    }
}
