package com.example.examplemod.client.screen;

import com.example.examplemod.city.KnockdownRules.Action;
import com.example.examplemod.client.KnockdownClient;
import com.example.examplemod.client.WarHud;
import com.example.examplemod.client.hud.KnockdownLayout;
import com.example.examplemod.client.hud.QuietPlayerTab;
import com.example.examplemod.client.map.MinimapClient;
import com.example.examplemod.client.map.MinimapLayout;
import com.example.examplemod.hud.TabCityLabel;
import com.example.examplemod.network.KnockdownNetwork.View;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.network.GovernmentView;
import com.example.examplemod.network.LandActionPayload;
import com.example.examplemod.network.LandViewPayload;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** Opt-in scenes in the disposable WarQA world. Use real client rendering and language resources. */
@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class InterfaceAcceptance {
    private static String scene;
    private static int drawn;
    private static boolean minimapEnabled;

    static boolean begin(Minecraft mc,String id,int scale) {
        if (!id.startsWith("hud-injury") && !id.startsWith("hud-roster")
                && !id.startsWith("ui-pylon") && !id.startsWith("ui-land")) return false;
        mc.setScreen(null);
        WarHud.clear();
        scene=id;
        drawn=0;
        String language=id.endsWith("-en") ? "en_us" : "ru_ru";
        if (!language.equals(mc.getLanguageManager().getSelected())) {
            mc.getLanguageManager().setSelected(language);
            // Only localization changes here. Avoid rebuilding every model and atlas in the modpack.
            mc.getLanguageManager().onResourceManagerReload(mc.getResourceManager());
        }
        mc.options.guiScale().set(id.contains("compact") ? 4 : scale);
        mc.resizeDisplay();
        minimapEnabled=MinimapClient.settings().enabled;
        MinimapClient.settings().enabled=id.startsWith("hud-injury");
        var pos=mc.player.blockPosition();
        var dimension=mc.level.dimension().location();
        if (id.startsWith("ui-land")) {
            var estate=new UUID(5,9);
            var holding=new LandViewPayload.Holding(estate,"Harbor",1,1,16,dimension,pos,"Dev",true);
            LandOfficeScreen.accept(new LandViewPayload("LIST",new UUID(2,7),"Port",true,3,2000,
                    List.of(holding),estate,dimension,pos,List.of(CityPlot.at(dimension,pos)),List.of(),
                    List.of(),List.of(100L),"","",LandActionPayload.NONE,0,null,null,GovernmentView.EMPTY));
        } else if (id.startsWith("ui-pylon-rate-live")) {
            ReputationScenes.open(mc,id);
        } else if (id.startsWith("ui-pylon")) {
            var inv=mc.player.getInventory();
            var menu=new CityPylonMenu(33,inv,pos,dimension,true,"Port",1,1,0x55ccaa,true,
                    mc.player.getUUID(),List.of(),1,true,List.of(),null,List.of());
            mc.player.containerMenu=menu;
            mc.setScreen(new CityPylonScreen(menu,inv,Component.literal("Port")));
            if (id.startsWith("ui-pylon-rate")) ReputationScenes.open(mc,id);
        }
        if (id.startsWith("hud-injury") && !id.contains("recovered")) {
            KnockdownClient.accept(new View(mc.player.getId(),760,true,Action.STOP,0,false));
        }
        return true;
    }

    @SubscribeEvent public static void hud(RenderGuiEvent.Post event) {
        if (scene==null || Minecraft.getInstance().screen!=null) return;
        if (scene.startsWith("hud-roster")) {
            var connection=Minecraft.getInstance().getConnection();
            if (connection==null) return;
            QuietPlayerTab.render(event.getGuiGraphics(),QuietPlayerTab.sorted(
                    java.util.List.copyOf(connection.getOnlinePlayers())),Component.literal("RE:CREATED"));
        }
        drawn++;
    }

    static boolean ready(Minecraft mc,int ticks) throws Exception {
        if (scene==null) return true;
        if (scene.startsWith("ui-")) {
            if (ticks<16) return false;
            if (scene.startsWith("ui-pylon-rate")) return ReputationScenes.verify(mc,scene);
            if (scene.startsWith("ui-land") ? !(mc.screen instanceof LandOfficeScreen)
                    : !(mc.screen instanceof CityPylonWorkspace))
                throw new AssertionError("Unexpected screen for "+scene+": "+mc.screen);
            return true;
        }
        if (ticks>320) throw new AssertionError("HUD not ready: "+scene+" "+mc.screen);
        if (drawn<8 || ticks<28) return false;
        boolean en=scene.endsWith("-en");
        if (!Component.translatable("gui.createcityexpansioncore.tab.city_header").getString().equals(en?"City":"Город")
                || !TabCityLabel.create("10000000-0000-0000-0000-000000000001","Port",0xffffff).getString().equals("Port"))
            throw new AssertionError("Broken city header or row");
        if (scene.startsWith("hud-injury")) {
            var member=MinimapClient.class.getDeclaredField("lifecycle");
            member.setAccessible(true);
            var lifecycle=member.get(null);
            var panel=lifecycle.getClass().getDeclaredMethod("panel");
            panel.setAccessible(true);
            if (panel.invoke(lifecycle)==null) return false;
            int width=mc.getWindow().getGuiScaledWidth(),height=mc.getWindow().getGuiScaledHeight();
            var prefs=MinimapClient.settings();
            boolean overlaps=KnockdownLayout.at(width,height).overlaps(MinimapLayout.view(width,height,prefs.size,prefs.corner));
            if (!prefs.enabled || scene.contains("recovered")==KnockdownClient.wounded(mc)
                    || scene.contains("compact") && (!overlaps || width!=320 || height!=240))
                throw new AssertionError("Unexpected HUD bounds or injury state "+scene+" "+width+"x"+height);
            String title=Component.translatable("gui.createcityexpansioncore.knockdown.title").getString();
            if (!title.equals(en?"SEVERELY WOUNDED":"ТЯЖЁЛОЕ РАНЕНИЕ")) throw new AssertionError(title);
        }
        return true;
    }

    static void finish(Minecraft mc,int scale) {
        if (scene==null) return;
        if (scene.startsWith("ui-pylon-rate-live")) mc.player.closeContainer();
        else if (scene.startsWith("ui-pylon")) mc.player.containerMenu=mc.player.inventoryMenu;
        if (scene.startsWith("ui-")) mc.setScreen(null);
        MinimapClient.settings().enabled=minimapEnabled;
        if (KnockdownClient.wounded(mc))
            KnockdownClient.accept(new View(mc.player.getId(),0,true,Action.STOP,0,false));
        scene=null;
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }
}
