package com.example.examplemod.belt;

import com.example.examplemod.CreateCityExpansionCore;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid=CreateCityExpansionCore.MODID,bus=EventBusSubscriber.Bus.MOD)
public final class ShelfConnector extends Item {
    public static final ResourceLocation ID=ResourceLocation.parse("createcityexpansioncore:shelf_belt");
    static final ResourceLocation ORIGINAL=ResourceLocation.parse("create:belt_connector");
    public ShelfConnector(){super(new Properties());}

    @Override public void appendHoverText(ItemStack stack, TooltipContext context,
            java.util.List<net.minecraft.network.chat.Component> lines, net.minecraft.world.item.TooltipFlag flag) {
        lines.add(net.minecraft.network.chat.Component.translatable("item.createcityexpansioncore.shelf_belt.quarry")
                .withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    @SubscribeEvent public static void register(RegisterEvent event){
        event.register(Registries.ITEM,ID,ShelfConnector::new);
        event.register(Registries.ITEM,ID.withPath("incomplete_shelf_belt"),()->new com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem(new Properties()));
    }
    @SubscribeEvent public static void tab(BuildCreativeModeTabContentsEvent event){
        if(event.getTab()==CreateCityExpansionCore.INDUSTRIAL_TAB.get()) event.accept(BuiltInRegistries.ITEM.get(ID));
    }
    @SubscribeEvent public static void capability(RegisterCapabilitiesEvent event){
        event.registerBlock(Capabilities.ItemHandler.BLOCK,(world,pos,state,be,side)->{
            if(!(be instanceof BeltBlockEntity belt)) return null;
            var shelf=ShelfSegment.vertical(belt);
            return shelf==null?null:shelf.handler(belt,side);
        },BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:belt")));
    }

    @Override public InteractionResult useOn(UseOnContext ctx){
        var stack=ctx.getItemInHand();
        var start=stack.get(AllDataComponents.BELT_FIRST_SHAFT);
        var world=ctx.getLevel();
        var end=ctx.getClickedPos();
        boolean connecting=start!=null && !start.equals(end) && ctx.getPlayer()!=null && !ctx.getPlayer().isShiftKeyDown()
                && com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem.validateAxis(world,start);
        var result=BuiltInRegistries.ITEM.get(ORIGINAL).useOn(ctx);
        if(!world.isClientSide && connecting && result.consumesAction() && world.getBlockEntity(start) instanceof BeltBlockEntity){
            var step=new BlockPos(Integer.signum(end.getX()-start.getX()),Integer.signum(end.getY()-start.getY()),Integer.signum(end.getZ()-start.getZ()));
            for(var p=start;;p=p.offset(step)){
                if(!(world.getBlockEntity(p) instanceof BeltBlockEntity belt)) break;
                ((ShelfCarrier)belt).ccec$install();
                belt.setChanged();belt.sendData();world.invalidateCapabilities(p);
                if(p.equals(end)) break;
            }
        }
        return result;
    }
}
