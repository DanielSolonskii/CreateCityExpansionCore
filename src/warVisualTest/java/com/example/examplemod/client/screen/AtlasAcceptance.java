package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.map.GeologyWideScanOverlay;
import com.example.examplemod.network.GeologyWideScanPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import java.util.List;
import static org.lwjgl.glfw.GLFW.*;

/** Runs against the real atlas and the same public territorial fixture as the battle checks. */
final class AtlasAcceptance {
    private static Object field(Object host,String name) throws Exception {
        var f=host.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(host);
    }
    private static void invoke(PolishedWorldMapScreen atlas,String name) throws Exception {
        var method=atlas.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(atlas);
    }
    private static void tab(PolishedWorldMapScreen atlas,int index,String expected) throws Exception {
        var method=atlas.getClass().getDeclaredMethod("modeControl",int.class);
        method.setAccessible(true);
        var r=(WorldMapUiLayout.Rect)method.invoke(atlas,index);
        atlas.mouseClicked(r.x()+4,r.y()+4,0);
        if(!field(atlas,"mode").toString().equals(expected))throw new AssertionError("Tab "+expected+" not selected");
    }
    private static void press(PolishedWorldMapScreen atlas,WorldMapUiLayout.Rect r) {
        if(r==null || r.width()<=0 || r.height()<=0)throw new AssertionError("Missing overview control");
        int x=r.x()+r.width()/2, y=r.y()+r.height()/2;
        if(!atlas.mouseClicked(x,y,0))throw new AssertionError("Missed control "+r);
        atlas.mouseReleased(x,y,0);
    }
    static void checkOverview(String id,PolishedWorldMapScreen atlas,CityMapPanel map) throws Exception {
        var panel=((WorldMapUiLayout.Workspace)field(atlas,"workspace")).inspector();
        var estates=(EstateAtlas)field(atlas,"estateAtlas");
        var entry=(WorldMapUiLayout.Rect)field(estates,"entry");
        var borders=(WorldMapUiLayout.Rect)field(estates,"borderEntry");
        if(entry==null || borders==null || entry.overlaps(borders) || panel.overlaps(entry) || panel.overlaps(borders))
            throw new AssertionError("Shortcut geometry "+entry+" / "+borders+" / "+panel);
        if(id.endsWith("-layer")){
            var controls=(java.util.Map<?,?>)field(atlas,"overviewLayers");
            var layer=CityMapPanel.Overlay.CITIES;
            var hit=(WorldMapUiLayout.Rect)controls.get(layer);
            boolean before=map.isOverlayEnabled(layer);
            press(atlas,hit);
            if(map.isOverlayEnabled(layer)==before)throw new AssertionError("Layer toggle");
            press(atlas,hit);
            if(map.isOverlayEnabled(layer)!=before)throw new AssertionError("Layer restore");
        } else if(id.endsWith("-layers")){
            press(atlas,(WorldMapUiLayout.Rect)field(atlas,"layersButton"));
            if(!(boolean)field(atlas,"layersOpen"))throw new AssertionError("Layers shortcut");
        } else if(id.endsWith("-find")){
            press(atlas,(WorldMapUiLayout.Rect)field(atlas,"findButton"));
            if(!(boolean)field(atlas,"searchOpen"))throw new AssertionError("Find shortcut");
        } else if(id.endsWith("-estates")){
            press(atlas,entry);
            if(!estates.active())throw new AssertionError("Estate shortcut");
        } else throw new AssertionError(id);
    }
    static void inspect(String id,PolishedWorldMapScreen atlas,CityMapPanel map,CityPlot p) throws Exception {
        var politics=(PoliticalAtlas)field(atlas,"politics");
        int x=p.centerX(),z=p.centerZ();
        switch(id) {
            case "land" -> politics.pin(p);
            case "edge" -> {
                politics.pin(p);
                map.restoreView(x+640,z,.7);
            }
            case "retained" -> {
                int layers=politics.mask();
                politics.toggle(0);
                politics.pin(p);
                map.restoreView(x+125,z,.5);
                tab(atlas,2,"GEOLOGY");
                map.restoreView(x-185,z,1.3);
                tab(atlas,3,"POLITICS");
                if(Math.abs(map.centerX()-x-125)>.01 || !p.equals(politics.pinned()) || politics.mask()!=(layers^1))
                    throw new AssertionError("Lost plot, camera or layer mask on tab return");
                politics.restore(layers);
            }
            case "layers" -> politics.filters();
            case "legend" -> {
                politics.filters();
                var legend=PoliticalAtlas.class.getDeclaredField("legendOpen");
                legend.setAccessible(true);
                legend.setBoolean(politics,true);
            }
            case "catalog" -> politics.catalog();
            case "country" -> politics.home(map);
            case "point" -> {
                int mx=map.worldToScreenX(x),my=map.worldToScreenY(z);
                atlas.mouseClicked(mx,my,1);
                if(field(atlas,"quick")==null || map.hasPendingClaim())throw new AssertionError("Point menu");
            }
            case "search","query" -> {
                atlas.keyPressed(GLFW_KEY_F,0,GLFW_MOD_CONTROL);
                if(!(boolean)field(atlas,"searchOpen"))throw new AssertionError("Ctrl+F");
                if(id.equals("search")) ((net.minecraft.client.gui.components.EditBox)field(atlas,"searchBox")).setValue("");
                if(id.equals("query")){
                    ((net.minecraft.client.gui.components.EditBox)field(atlas,"searchBox")).setValue("Медная");
                    if(((List<?>)field(atlas,"searchResults")).stream().noneMatch(r->r instanceof AtlasSearch.Entry e
                            && e.type()==AtlasSearch.Type.STATE))throw new AssertionError("State not in search");
                }
            }
            case "cities","presets","display","canvas","history","problems","mark","citycard" -> {
                double old=map.centerX(),zoom=map.zoom();
                tab(atlas,0,"CITIES");
                if(id.equals("mark")){
                    var pos=new BlockPos(x,0,z);
                    atlas.markAt(pos);
                    int n=map.personalPins().size();
                    atlas.markAt(pos);
                    if(n==0 || n!=map.personalPins().size() || map.getSelection()==null)
                        throw new AssertionError("Local pin absent or duplicated");
                }
                if(id.equals("citycard")){
                    var city=com.example.examplemod.client.CityPublicDirectory.profiles(map.dimensionId()).stream()
                            .filter(c->!c.estates().isEmpty()).findFirst().orElseThrow();
                    var object=map.resolveSelection(CityMapPanel.SelectionKind.CITY,city.id(),city.pos());
                    if(object==null)throw new AssertionError("City not found");
                    atlas.pinMapObject(object);
                }
                if(id.equals("presets"))invoke(atlas,"presetsMenu");
                if(id.equals("display"))invoke(atlas,"displayMenu");
                if(id.equals("canvas"))atlas.keyPressed(GLFW_KEY_F11,0,GLFW_MOD_CONTROL);
                if(id.equals("problems")){
                    var method=atlas.getClass().getDeclaredMethod("handleGlobalAction",int.class);
                    method.setAccessible(true);
                    method.invoke(atlas,WorldMapUiLayout.GLOBAL_PROBLEMS);
                }
                if(id.equals("history")){
                    map.restoreView(old+100,z,.3);
                    atlas.keyPressed(GLFW_KEY_LEFT,0,GLFW_MOD_ALT);
                    if(!field(atlas,"mode").toString().equals("POLITICS") || Math.abs(map.centerX()-old)>.01 ||
                            Math.abs(map.zoom()-zoom)>.01)throw new AssertionError("Back did not restore camera");
                    atlas.mouseClicked(1,1,4);
                    if(!field(atlas,"mode").toString().equals("CITIES") || Math.abs(map.centerX()-old-100)>.01)
                        throw new AssertionError("Forward did not restore camera");
                }
            }
            case "scan","ores","empty","hidden","isolated","hover" -> {
                tab(atlas,2,"GEOLOGY");
                if(id.equals("empty"))GeologyWideScanOverlay.onLogout(null);
                if(!id.equals("empty")){
                    GeologyWideScanOverlay.accept(new GeologyWideScanPayload(map.dimensionId(),new BlockPos(x,64,z),3,false,
                        List.of(ore(x-75,z,"iron"),ore(x+72,z-30,"copper"),ore(x+18,z+58,"gold"))));
                    atlas.focusDeposit(new BlockPos(x,64,z));
                    if(id.equals("ores"))invoke(atlas,"oreMenu");
                    var method=atlas.getClass().getDeclaredMethod("toggleOre",ResourceLocation.class,boolean.class);
                    method.setAccessible(true);
                    var ores=GeologyWideScanOverlay.resources(map.dimensionId());
                    if(id.equals("hidden"))for(var ore:ores)method.invoke(atlas,ore,false);
                    if(id.equals("isolated"))method.invoke(atlas,ores.getFirst(),true);
                    if(id.equals("hover")) {
                        method.invoke(atlas,ores.getFirst(),true);
                        for(var ore:ores)if(!ore.equals(ores.getFirst()))method.invoke(atlas,ore,false);
                        WarMapProbe.pointer(net.minecraft.client.Minecraft.getInstance(),map.worldToScreenX(x-75),map.worldToScreenY(z));
                    }
                }
            }
            default -> throw new AssertionError(id);
        }
    }
    private static GeologyWideScanPayload.Contour ore(int x,int z,String id){
        return new GeologyWideScanPayload.Contour(x,z,38,21,.5f,ResourceLocation.fromNamespaceAndPath("createcityexpansioncore",id));
    }
}
