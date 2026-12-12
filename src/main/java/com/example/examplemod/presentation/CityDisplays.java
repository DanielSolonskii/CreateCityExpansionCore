package com.example.examplemod.presentation;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class CityDisplays {
    static final DeferredHolder<Block, DisplayPanelBlock.Center> POSTER =
            DeferredHolder.create(Registries.BLOCK, id("city_poster"));
    static final DeferredHolder<Block, DisplayPanelBlock.Center> PROJECTOR =
            DeferredHolder.create(Registries.BLOCK, id("slide_projector"));
    static final DeferredHolder<Block, DisplayPanelBlock.Tile> TILE =
            DeferredHolder.create(Registries.BLOCK, id("display_tile"));
    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PresentationDisplay>> DISPLAY =
            DeferredHolder.create(Registries.BLOCK_ENTITY_TYPE, id("city_display"));
    static final DeferredHolder<Item, PresentationRemote> REMOTE =
            DeferredHolder.create(Registries.ITEM, id("presentation_remote"));

    private CityDisplays() {}

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, path);
    }

    private static BlockBehaviour.Properties properties() {
        return BlockBehaviour.Properties.of().strength(1.0f).sound(SoundType.WOOD)
                .noOcclusion().pushReaction(PushReaction.BLOCK);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, POSTER.getId(), () -> new DisplayPanelBlock.Center(properties()));
        event.register(Registries.BLOCK, PROJECTOR.getId(), () -> new DisplayPanelBlock.Center(properties()));
        event.register(Registries.BLOCK, TILE.getId(), () -> new DisplayPanelBlock.Tile(properties().noLootTable()));
        event.register(Registries.BLOCK_ENTITY_TYPE, DISPLAY.getId(), () ->
                BlockEntityType.Builder.of(PresentationDisplay::new, POSTER.get(), PROJECTOR.get()).build(null));
        event.register(Registries.ITEM, POSTER.getId(), () -> new DisplayItem(POSTER.get()));
        event.register(Registries.ITEM, PROJECTOR.getId(), () -> new DisplayItem(PROJECTOR.get()));
        event.register(Registries.ITEM, REMOTE.getId(), PresentationRemote::new);
    }

    @SubscribeEvent
    public static void network(RegisterPayloadHandlersEvent event) {
        PresentationDisplay.registerPackets(event);
    }

    @SubscribeEvent
    public static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CreateCityExpansionCore.INDUSTRIAL_TAB.getKey())) {
            event.accept(POSTER.get());
            event.accept(PROJECTOR.get());
            event.accept(REMOTE.get());
        }
    }
}
