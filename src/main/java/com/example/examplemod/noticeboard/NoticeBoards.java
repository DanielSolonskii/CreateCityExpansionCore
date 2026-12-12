package com.example.examplemod.noticeboard;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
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

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
public final class NoticeBoards {
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "notice_board");
    public static final DeferredHolder<Block, Block> BLOCK = DeferredHolder.create(Registries.BLOCK, ID);
    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<NoticeBoardEntity>> ENTITY =
            DeferredHolder.create(Registries.BLOCK_ENTITY_TYPE, ID);

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, ID, () -> new NoticeBoard(BlockBehaviour.Properties.of()
                .strength(1.5F).sound(SoundType.WOOD).noOcclusion().pushReaction(PushReaction.BLOCK)));
        event.register(Registries.ITEM, ID, () -> new BlockItem(BLOCK.get(), new Item.Properties()));
        event.register(Registries.BLOCK_ENTITY_TYPE, ID,
                () -> BlockEntityType.Builder.of(NoticeBoardEntity::new, BLOCK.get()).build(null));
    }

    @SubscribeEvent
    public static void network(RegisterPayloadHandlersEvent event) {
        NoticeBoardEntity.registerPackets(event);
    }

    @SubscribeEvent
    public static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CreateCityExpansionCore.INDUSTRIAL_TAB.getKey())) event.accept(BLOCK.get());
    }
}
