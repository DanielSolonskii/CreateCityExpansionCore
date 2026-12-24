package com.example.examplemod.mine;

import com.example.examplemod.city.CityProtectionManager;
import com.example.examplemod.multiblock.MineMultiblock;
import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.PlayerMainInvWrapper;

/** Runs on the server thread. Both delivery routes debit the very same slots that funnels pull from. */
final class MineDelivery {
    private MineDelivery() {}

    static boolean collect(ServerPlayer player, MineControllerBlockEntity controller, MineGatewayBlockEntity gate) {
        var level=player.serverLevel();
        var pos=gate.getBlockPos();
        var held=player.getMainHandItem();
        var source=gate.output().handler();
        if (!held.isEmpty() && !contains(source,held)) return false;
        if (player.isSpectator() || player instanceof FakePlayer || level!=gate.getLevel()
                || !player.canInteractWithBlock(pos,1) || !CityProtectionManager.canInteract(level,player,pos)) return true;
        var validation=MineMultiblock.validate(level,controller.getBlockPos());
        if (!validation.assembled() || !pos.equals(validation.gateway())) return false;
        String denial=MineInteraction.authorize(level,controller,player.getUUID());
        if (denial!=null) {
            player.displayClientMessage(Component.literal(denial),true);
            return true;
        }
        var taken=move(source,new PlayerMainInvWrapper(player.getInventory()),held);
        if (taken.isEmpty()) {
            String reason=gate.output().itemCount()==0?"empty":"full";
            player.displayClientMessage(Component.translatable("message.createcityexpansioncore.mine_gateway."+reason),true);
        } else {
            player.displayClientMessage(Component.translatable("message.createcityexpansioncore.mine_gateway.collected",
                    taken.getHoverName(),taken.getCount(),gate.output().itemCount()),true);
        }
        return true;
    }

    private static boolean contains(IItemHandler source, ItemStack held) {
        for(int i=0;i<source.getSlots();i++)
            if(ItemStack.isSameItemSameComponents(source.getStackInSlot(i),held))return true;
        return false;
    }

    /** The standard blueprint has solid concrete below its outlet, so check the exposed sides too. */
    static void unload(ServerLevel level, MineControllerBlockEntity controller, MineGatewayBlockEntity gate) {
        var pos=gate.getBlockPos();
        if (!LandGuard.sameDomain(level,controller.getBlockPos(),pos)) return;
        for(var direction:Direction.values()){
            var to=pos.relative(direction);
            if(!level.hasChunkAt(to))continue;
            var state=level.getBlockState(to);
            boolean chest=state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST);
            if(!chest && !state.is(Blocks.BARREL) && !(state.is(Blocks.HOPPER) && state.getValue(HopperBlock.ENABLED)))continue;
            if(!LandGuard.sameDomain(level,pos,to) || !LandGuard.canTransfer(level,pos,to))continue;
            if(chest && state.getValue(ChestBlock.TYPE)!=ChestType.SINGLE){
                var other=to.relative(ChestBlock.getConnectedDirection(state));
                if(!level.hasChunkAt(other) || !LandGuard.sameDomain(level,pos,other)
                        || !LandGuard.canTransfer(level,pos,other))continue;
            }
            var destination=level.getCapability(Capabilities.ItemHandler.BLOCK,to,direction.getOpposite());
            if(destination!=null && !move(gate.output().handler(),destination,ItemStack.EMPTY).isEmpty())return;
        }
    }

    /** One stack per action, including partial transfers. Keep unaccepted items in their original slot. */
    static ItemStack move(IItemHandler source, IItemHandler destination, ItemStack filter) {
        if(source==destination)return ItemStack.EMPTY;
        for(int slot=0;slot<source.getSlots();slot++){
            var stack=source.extractItem(slot,64,true);
            if(stack.isEmpty() || !filter.isEmpty() && !ItemStack.isSameItemSameComponents(filter,stack))continue;
            var preview=ItemHandlerHelper.insertItemStacked(destination,stack.copy(),true);
            int room=stack.getCount()-preview.getCount();
            if(room<=0)continue;
            var taken=source.extractItem(slot,room,false);
            if(taken.isEmpty())continue;
            var remainder=ItemHandlerHelper.insertItemStacked(destination,taken.copy(),false);
            if(!remainder.isEmpty()){
                if(!source.insertItem(slot,remainder,false).isEmpty())
                    throw new IllegalStateException("Mine gateway could not restore a refused stack");
                taken.shrink(remainder.getCount());
            }
            return taken;
        }
        return ItemStack.EMPTY;
    }
}
