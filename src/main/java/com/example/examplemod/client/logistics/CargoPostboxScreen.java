package com.example.examplemod.client.logistics;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.cargo.CargoAddress;
import com.simibubi.create.content.logistics.packagePort.PackagePortScreen;
import com.simibubi.create.content.logistics.packagePort.postbox.PostboxBlockEntity;
import net.minecraft.client.gui.components.EditBox;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Create 6.0.10 sends the edit box value on close, even when the player only inspected the box. */
@EventBusSubscriber(modid = CreateCityExpansionCore.MODID, value = Dist.CLIENT)
public final class CargoPostboxScreen {
    @SubscribeEvent
    public static void restorePostboxFilter(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PackagePortScreen screen)
                || !(screen.getMenu().contentHolder instanceof PostboxBlockEntity box)) return;
        String filter = box.addressFilter;
        // Only repair the exact prefix produced by Create's 25-character input limit.
        int limit = 25;
        if (!CargoAddress.reserved(filter) || filter.length() <= limit) return;

        for (var listener : event.getListenersList()) {
            if (listener instanceof EditBox field && field.getValue().equals(filter.substring(0, limit))) {
                field.setMaxLength(filter.length());
                field.setValue(filter);
                return;
            }
        }
    }
}
