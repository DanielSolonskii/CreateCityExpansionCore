package com.example.examplemod.city;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Observe committed actions. No build permissions, inventory mutations or client attestations. */
@EventBusSubscriber(modid="createcityexpansioncore")
public final class WarDistinctions {
    private WarDistinctions(){}
    private record Parcel(UUID sender,CityPlot point,long tick,int count) {}
    private record Work(UUID player,CityPlot point,BlockPos pos) {}
    private static final Map<ItemEntity,Parcel> parcels=new WeakHashMap<>();
    private static final List<Work> works=new ArrayList<>();

    private static boolean eligible(ServerPlayer player) {
        return player!=null && player.isAlive() && !player.isSpectator() && !player.isCreative()
                && !(player instanceof FakePlayer) && !player.hasDisconnected();
    }
    static int minimum(ItemStack stack) {
        if(stack.is(Items.BREAD)||stack.is(Items.COOKED_BEEF)||stack.is(Items.COOKED_PORKCHOP))return 4;
        if(stack.is(ItemTags.ARROWS))return 8;
        var id=BuiltInRegistries.ITEM.getKey(stack.getItem());
        if(id.getNamespace().equals("tacz") && id.getPath().equals("ammo"))return 8;
        if(id.getNamespace().equals("createbigcannons") && Set.of("solid_shot","he_shell","ap_shot",
                "ap_shell","shrapnel_shell","powder_charge").contains(id.getPath()))return 1;
        return Integer.MAX_VALUE;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void tossed(ItemTossEvent event) {
        if(!(event.getPlayer() instanceof ServerPlayer player) || !eligible(player))return;
        var stack=event.getEntity().getItem();
        if(stack.getCount()<minimum(stack))return;
        var level=player.serverLevel();
        var point=CityPlot.at(level.dimension().location(),player.blockPosition());
        if(!WarService.book(level.getServer()).contested(point.dimension(),player.blockPosition()))return;
        parcels.put(event.getEntity(),new Parcel(player.getUUID(),point,level.getGameTime(),stack.getCount()));
    }
    @SubscribeEvent public static void received(ItemEntityPickupEvent.Post event) {
        if(!(event.getPlayer() instanceof ServerPlayer player))return;
        var parcel=parcels.remove(event.getItemEntity());
        if(parcel==null || !eligible(player))return;
        var level=player.serverLevel();
        var source=level.getServer().getPlayerList().getPlayer(parcel.sender());
        var stack=event.getOriginalStack();
        int received=stack.getCount()-event.getCurrentStack().getCount();
        if(!eligible(source)||source==player || source.serverLevel()!=level || level.getGameTime()-parcel.tick()>600
                || received>parcel.count() || received<minimum(stack)
                || !parcel.point().equals(CityPlot.at(level.dimension().location(),player.blockPosition()))
                || !parcel.point().equals(CityPlot.at(level.dimension().location(),source.blockPosition())))return;
        if(WarService.book(level.getServer()).supply(source.getUUID(),player.getUUID(),parcel.point(),System.currentTimeMillis()))
            source.displayClientMessage(Component.translatable("gui.createcityexpansioncore.chronicle.receipt.supply"),true);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void placed(BlockEvent.EntityPlaceEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player) || !eligible(player) || works.size()>=256
                || !event.getPlacedBlock().is(BlockTags.WALLS))return;
        var level=player.serverLevel();
        var point=CityPlot.at(level.dimension().location(),event.getPos());
        if(WarService.book(level.getServer()).contested(point.dimension(),event.getPos()))
            works.add(new Work(player.getUUID(),point,event.getPos().immutable()));
    }
    @SubscribeEvent public static void confirm(ServerTickEvent.Post event) {
        if(works.isEmpty())return;
        var server=event.getServer();
        for(var work:works) {
            var p=server.getPlayerList().getPlayer(work.player());
            if(!eligible(p) || !work.point().dimension().equals(p.serverLevel().dimension().location()))continue;
            var world=p.serverLevel();
            if(WarService.book(server).fortify(work.player(),work.point(),work.pos(),
                    pos->world.hasChunkAt(pos)&&world.getBlockState(pos).is(BlockTags.WALLS),System.currentTimeMillis()))
                p.displayClientMessage(Component.translatable("gui.createcityexpansioncore.chronicle.receipt.engineer"),true);
        }
        works.clear();
    }
    @SubscribeEvent public static void stop(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        parcels.clear();works.clear();
    }
}
