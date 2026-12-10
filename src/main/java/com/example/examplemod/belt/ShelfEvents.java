package com.example.examplemod.belt;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityProtectionManager;
import com.example.examplemod.block.SimulatedCompat;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import com.simibubi.create.content.kinetics.belt.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

@EventBusSubscriber(modid=CreateCityExpansionCore.MODID)
public final class ShelfEvents {
    @SubscribeEvent public static void drops(BlockDropsEvent event){
        if(!(event.getBlockEntity() instanceof ShelfCarrier c) || c.ccec$shelf()==null)return;
        for(var drop:event.getDrops())if(drop.getItem().is(BuiltInRegistries.ITEM.get(ShelfConnector.ORIGINAL)))
            drop.setItem(new ItemStack(BuiltInRegistries.ITEM.get(ShelfConnector.ID),drop.getItem().getCount()));
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void wrench(PlayerInteractEvent.RightClickBlock e){
        if(!(e.getItemStack().getItem() instanceof WrenchItem) || e.getEntity().isShiftKeyDown())return;
        var level=e.getLevel();var pos=e.getPos();var face=e.getHitVec().getDirection();
        if(!(level.getBlockEntity(pos) instanceof BeltBlockEntity belt) || !face.getAxis().isHorizontal())return;
        var shelf=ShelfSegment.vertical(belt);
        if(shelf==null || !ShelfSegment.isEnd(belt,true))return;
        if(e.getEntity() instanceof ServerPlayer player){
            if(!player.mayBuild() || !level.mayInteract(player,pos) || !player.mayUseItemAt(pos,face,e.getItemStack())
                    || !CityProtectionManager.canModify(player.serverLevel(),player,pos) || !SimulatedCompat.canModifySubLevelBlock(player,player.serverLevel(),pos))return;
            shelf.outlet=face;belt.setChanged();belt.sendData();
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("item.createcityexpansioncore.shelf_belt.outlet",net.minecraft.network.chat.Component.translatable("direction.createcityexpansioncore."+face.getName())),true);
        }
        e.setCanceled(true);e.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
    }
}
