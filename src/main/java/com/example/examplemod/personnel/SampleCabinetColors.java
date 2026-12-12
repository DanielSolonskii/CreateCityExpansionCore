package com.example.examplemod.personnel;

import net.minecraft.world.item.DyeColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

@EventBusSubscriber(modid=Personnel.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class SampleCabinetColors {
    private static int enamel(DyeColor color) {
        return 0xff000000 | switch(color) {
            case WHITE -> 0xd4d0bc; case ORANGE -> 0xb57c58; case MAGENTA -> 0xa36e90;
            case LIGHT_BLUE -> 0x839ea8; case YELLOW -> 0xb8a264; case LIME -> 0x92a174;
            case PINK -> 0xc39699; case GRAY -> 0x62696a; case LIGHT_GRAY -> 0xa8ada7;
            case CYAN -> 0x5e8b89; case PURPLE -> 0x827191; case BLUE -> 0x576f90;
            case BROWN -> 0x826b58; case GREEN -> 0x58766e; case RED -> 0xa46357; case BLACK -> 0x434747;
        };
    }
    @SubscribeEvent public static void blocks(RegisterColorHandlersEvent.Block event) {
        event.register((state,level,pos,index)->index==0?enamel(state.getValue(SampleCabinet.ENAMEL)):-1,StaffWorkBlocks.CABINET.get());
    }
    @SubscribeEvent public static void items(RegisterColorHandlersEvent.Item event) {
        event.register((stack,index)->index==0?enamel(DyeColor.GREEN):-1,StaffWorkBlocks.CABINET.get());
    }
}
