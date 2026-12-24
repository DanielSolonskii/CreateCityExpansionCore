package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.StateLand;
import com.example.examplemod.city.WarView;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.WarClient;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.map.StateLandLayer;
import com.example.examplemod.network.StateLandSnapshotPayload;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

/** Drive the real atlas in the isolated visual-test world. No changes to the server's land registry. */
final class WarMapProbe {
    private WarMapProbe() {}

    private static Field field(Object owner,String name) throws ReflectiveOperationException {
        var field=owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    static void open(String id,WarView view) throws Exception {
        if (id.startsWith("map-politics-")) {
            PoliticsMapProbe.open(id,view);
            return;
        }
        var mc=Minecraft.getInstance();
        if (mc.level==null || mc.player==null || !view.dimension().equals(mc.level.dimension().location()))
            throw new IllegalStateException("War map fixture needs the active world");
        if (!(mc.screen instanceof PolishedWorldMapScreen)) {
            CityPublicDirectory.open(view.dimension());
            mc.setScreen(new PolishedWorldMapScreen(com.example.examplemod.client.CityWorldMapSession.INSTANCE));
            if (!(mc.screen instanceof PolishedWorldMapScreen)) throw new AssertionError("Atlas did not open for "+id);
            if (!id.equals("map-train-selection")) {
                pointer(mc,2,2);
                return;
            }
        }
        if (mc.screen instanceof PolishedWorldMapScreen atlas) {
            // Retain warmed terrain tiles while the same front moves through several phases.
            field(atlas,"panelHidden").setBoolean(atlas,false);
            atlas.closeAtlasTool();
            var mode=((Enum<?>)field(atlas,"mode").get(atlas)).getDeclaringClass();
            var cities=java.util.Arrays.stream(mode.getEnumConstants()).filter(m->((Enum<?>)m).name().equals("CITIES"))
                    .findFirst().orElseThrow();
            var apply=PolishedWorldMapScreen.class.getDeclaredMethod("applyMode",mode);
            apply.setAccessible(true);
            apply.invoke(atlas,cities);
        }
        pointer(mc,2,2);
    }

    static void pointer(Minecraft mc,double x,double y) throws Exception {
        // GUI coordinates only. Do not reposition the OS cursor in an unattended client.
        var window=mc.getWindow();
        field(mc.mouseHandler,"xpos").setDouble(mc.mouseHandler,x*window.getScreenWidth()/mc.screen.width);
        field(mc.mouseHandler,"ypos").setDouble(mc.mouseHandler,y*window.getScreenHeight()/mc.screen.height);
    }

    private static void borders(StateLandLayer layer,WarView view,CityPlot center) throws Exception {
        var war=view.mine();
        var rows=new ArrayList<StateLandSnapshotPayload.Entry>();
        for (var country:List.of(war.a(),war.b())) {
            var side=view.side(country);
            var plots=new ArrayList<CityPlot>();
            // Only the two middle columns are sovereign markers. The northern estate is private.
            int column=country.equals(war.a())?-1:0;
            for (int z=-2;z<=2;z++) if (column!=0 || z!=-2) plots.add(center.offset(column,z));
            rows.add(new StateLandSnapshotPayload.Entry(country,side.name(),side.color(),plots.size(),plots));
        }
        var payload=new StateLandSnapshotPayload(view.dimension(),view.landRevision(),view.own(),false,
                StateLand.LIMIT,rows,"view");
        var receive=StateLandLayer.class.getDeclaredMethod("received",StateLandSnapshotPayload.class);
        receive.setAccessible(true);
        receive.invoke(layer,payload);
    }

    static boolean ready(String id,WarView view) throws Exception {
        if (id.startsWith("map-politics-")) return PoliticsMapProbe.ready(id,view);
        var mc=Minecraft.getInstance();
        if (!(mc.screen instanceof PolishedWorldMapScreen atlas))
            throw new AssertionError("Lost atlas while loading "+id);
        if (CityPublicDirectory.worldId(view.dimension())==null) return false;
        if (id.equals("map-train-selection")) {
            // Train selection starts in Cities, without opening the military borders editor.
            var cityMap=(CityMapPanel)field(atlas,"map").get(atlas);
            return cityMap!=null && cityMap.viewportRight()>cityMap.viewportLeft()
                    && !CityPublicDirectory.loading();
        }
        // The war shortcut now lands on Politics. Keep the dedicated editor scenes as separate coverage.
        if (atlas.activeAtlasTool()==null) ((EstateAtlas)field(atlas,"estateAtlas").get(atlas)).openBorders();
        if (!(atlas.activeAtlasTool() instanceof StateLandScreen screen)) return false;
        if (WarClient.view()!=view) throw new AssertionError("War fixture was replaced for "+id);
        var map=(CityMapPanel)field(screen,"map").get(screen);
        var layer=(StateLandLayer)field(screen,"borders").get(screen);
        layer.sync(map);
        var front=layer.front();
        if (front.view()!=view || map.viewportRight()<=map.viewportLeft()) return false;
        var center=CityPlot.at(view.dimension(),mc.player.blockPosition());
        var estate=center.offset(0,-2);
        var held=front.at(estate);
        if (held==null || held.kind()!=WarView.Kind.ESTATE || held.controller().equals(held.owner()))
            throw new AssertionError("Missing military control of the estate in "+id);
        boolean occupied=id.equals("map-occupied");
        if ((front.mine()==null)!=occupied) throw new AssertionError("Wrong front visibility for "+id);
        if (id.equals("map-ready") && !front.candidates(front.mine()).contains(center))
            throw new AssertionError("Missing eligible plot at "+center);
        if (id.equals("map-contested") && front.mine().defenders()==0)
            throw new AssertionError("Missing defenders");
        borders(layer,view,center);
        screen.tick();
        boolean overview=id.equals("map");
        if (overview) {
            atlas.closeAtlasTool();
            field(atlas,"panelHidden").setBoolean(atlas,true);
        }
        var area=StateLandLayout.at(atlas.width,atlas.height,false).map();
        double width=overview?atlas.width-65:area.width()-15;
        double height=overview?atlas.height-95:area.height()-15;
        double zoom=overview?Math.min(width/246.0,height/155.0):Math.min(width/320.0,height/270.0);
        map.restoreView(center.minX(),center.centerZ(),zoom);
        if (occupied) {
            // The camera projection is updated on the next render. Project into the next viewport.
            double x=area.x()+area.width()*.5+(estate.centerX()-map.centerX())*map.zoom();
            double y=area.y()+area.height()*.5+(estate.centerZ()-map.centerZ())*map.zoom();
            pointer(mc,x,y);
        } else pointer(mc,2,2);
        return true;
    }
}
