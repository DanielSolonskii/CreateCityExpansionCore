package com.example.examplemod.client.logistics;
import com.example.examplemod.cargo.center.CenterNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class LogisticsClient {
    interface EquipmentPicker {
        void acceptEquipment(net.minecraft.nbt.CompoundTag data);
        default boolean matchesEquipment(net.minecraft.nbt.CompoundTag data){return true;}
        default void equipmentProgress(net.minecraft.nbt.CompoundTag data){}
        default void returnToWizard(){}
        default void renderEquipmentHud(net.minecraft.client.gui.GuiGraphics graphics,net.minecraft.network.chat.Component returnKey){}
    }
    private static EquipmentPicker equipmentScreen;
    private static CenterActionScreen aiming;
    private static long aimUntil;
    static void aim(CenterActionScreen form){
        aiming=form;aimUntil=net.minecraft.Util.getMillis()+120_000L;
        Minecraft.getInstance().setScreen(null);
    }
    static void awaitEquipment(EquipmentPicker screen){equipmentScreen=screen;}
    static void clearEquipment(EquipmentPicker screen){if(equipmentScreen==screen)equipmentScreen=null;}
    private static final KeyMapping OPEN=new KeyMapping("key.createcityexpansioncore.logistics",net.neoforged.neoforge.client.settings.KeyConflictContext.IN_GAME,InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_K,"key.categories.createcityexpansioncore");
    @SubscribeEvent public static void register(RegisterKeyMappingsEvent event){event.register(OPEN);CenterNetwork.CLIENT=data->{
        if(data.getBoolean("EquipmentProgress")||data.getBoolean("EquipmentSelection")){
            var selected=equipmentScreen;
            if(selected!=null&&selected.matchesEquipment(data)){
                if(data.getBoolean("EquipmentProgress"))selected.equipmentProgress(data);
                else {equipmentScreen=null;selected.acceptEquipment(data);}
            }
            return;
        }
        if ("pickup".equals(data.getString("Section"))) {
            var client = Minecraft.getInstance();
            if (data.getBoolean("Open")) client.setScreen(new CargoPickupScreen(data));
            else if (client.screen instanceof CargoPickupScreen pickup) pickup.accept(data);
            return;
        }
        if ("atlas_trade".equals(data.getString("Section"))) { AtlasTradeDirectory.accept(data); return; }
        LogisticsMapOverlay.accept(data);var mc=Minecraft.getInstance();if(mc.screen instanceof CenterResponseScreen screen)screen.accept(data);else if(data.getBoolean("Open")){var screen=new LogisticsCenterScreen();mc.setScreen(screen);screen.accept(data);}};
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut e)->{equipmentScreen=null;aiming=null;LogisticsMapOverlay.reset();});
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.RenderGuiEvent.Post e)->{
            var mc=Minecraft.getInstance();
            if(mc.player==null||mc.screen!=null||mc.options.hideGui)return;
            if(equipmentScreen!=null)equipmentScreen.renderEquipmentHud(e.getGuiGraphics(),OPEN.getTranslatedKeyMessage());
            else if(aiming!=null){
                var g=e.getGuiGraphics();var message=LogisticsCenterScreen.desk("aim_hint",OPEN.getTranslatedKeyMessage());
                int w=Math.min(g.guiWidth()-16,mc.font.width(message)+22);
                LogisticsSkin.surface(g,(g.guiWidth()-w)/2,12,w,24,LogisticsSkin.PANEL);
                g.drawCenteredString(mc.font,LogisticsSkin.fit(message.getString(),w-10),g.guiWidth()/2,20,LogisticsSkin.BRASS);
            }
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e)->{
            var mc=Minecraft.getInstance();
            if(aiming!=null&&(mc.player==null||net.minecraft.Util.getMillis()>aimUntil))aiming=null;
            if(OPEN.consumeClick()&&mc.player!=null&&mc.screen==null){
                if(equipmentScreen!=null)equipmentScreen.returnToWizard();
                else if(aiming!=null){var form=aiming;aiming=null;mc.setScreen(form);}
                else mc.setScreen(new LogisticsCenterScreen());
            }
        });}
}
