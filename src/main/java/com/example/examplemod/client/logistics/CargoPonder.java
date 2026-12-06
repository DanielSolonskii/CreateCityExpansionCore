package com.example.examplemod.client.logistics;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.cargo.CargoBlocks;
import net.createmod.catnip.gui.ScreenOpener;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.foundation.PonderIndex;
import net.createmod.ponder.foundation.ui.PonderUI;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

import static com.example.examplemod.client.logistics.LogisticsSkin.*;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class CargoPonder implements PonderPlugin {
    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> PonderIndex.addPlugin(new CargoPonder()));
    }

    @Override public String getModId() { return CreateCityExpansionCore.MODID; }

    @Override public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.addStoryBoard(CargoBlocks.ROUTER_ITEM.getId(), "cargo/terminal", CargoPonderScenes::terminal);
        helper.addStoryBoard(CargoBlocks.TICKER_ITEM.getId(), "cargo/warehouse", CargoPonderScenes::warehouse);
        helper.addStoryBoard(CargoBlocks.TICKER_ITEM.getId(), "cargo/warehouse", CargoPonderScenes::delivery)
                .orderAfter("cargo_warehouse");
    }

    static ActionButton button(int x, int y, int width, int height, boolean warehouse) {
        var hint = tr(warehouse ? "ponder.warehouse" : "ponder.terminal");
        return new ActionButton(x, y, width, height, tr("ponder.open"), () ->
                ScreenOpener.open(PonderUI.of(warehouse ? CargoBlocks.TICKER_ITEM.getId() : CargoBlocks.ROUTER_ITEM.getId())))
                .hint(hint).narration(hint);
    }
}
