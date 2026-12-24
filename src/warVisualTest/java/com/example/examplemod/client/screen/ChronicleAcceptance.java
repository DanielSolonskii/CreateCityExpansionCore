package com.example.examplemod.client.screen;

import com.example.examplemod.city.ChronicleNetwork.Reply;
import com.example.examplemod.city.ChronicleNetwork.Request;
import com.example.examplemod.city.WarChronicle.Page;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.WarClient;
import com.example.examplemod.network.ProfileResponsePayload;
import com.example.examplemod.profile.PlayerProfile;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;

/** Drive the actual screen stack, including the atlas tool host and the social history. */
final class ChronicleAcceptance {
    private static int phase, returned;
    private static WarScreen desk;
    private static UUID selected;
    private static Request delayed;

    private static void check(boolean ok,String message) {
        if(!ok)throw new AssertionError("Chronicle step "+phase+" — "+message);
    }
    private static Object field(Object host,String name,Object... value) throws Exception {
        var f=host.getClass().getDeclaredField(name);
        f.setAccessible(true);
        if(value.length>0)f.set(host,value[0]);
        return f.get(host);
    }
    private static void escape(Screen shown) {
        shown.keyPressed(GLFW_KEY_ESCAPE,0,0);
    }
    private static void click(Screen shown,WorldMapUiLayout.Rect r) {
        shown.mouseClicked(r.x()+r.width()/2.,r.y()+r.height()/2.,0);
    }
    @SuppressWarnings("unchecked")
    private static List<AtlasFocus.Control> controls(PolishedWorldMapScreen atlas) throws Exception {
        return (List<AtlasFocus.Control>)field(field(atlas,"keyboard"),"visible");
    }
    private static void profile(Minecraft mc,PlayerProfileScreen search,UUID target,boolean arrow) throws Exception {
        var hub=(SocialHubScreen)mc.screen;
        PlayerProfileScreen.open(hub,target);
        var profile=SocialHubScreen.active(PlayerProfileScreen.class);
        // A local directory may have just one player. Supply the same public payload for both paths.
        var data=new PlayerProfile(target,"Builder",true,"","",PlayerProfile.Settings.defaults(),
                "","","",Collections.nCopies(PlayerProfile.Metric.values().length,0L),0,0,List.of());
        PlayerProfileScreen.accept(new ProfileResponsePayload((UUID)field(profile,"pending"),"ok",data));
        var layout=(PlayerProfileLayout)field(profile,"layout");
        var tab=layout.screenBounds(layout.tab(3),0);
        hub.mouseClicked(tab.x()+tab.width()/2.,tab.y()+tab.height()/2.,0);
        check(profile.tabName().equals("PROFILE.achievements"),"achievements tab");
        var body=layout.screenBounds(layout.body(),0);
        hub.mouseClicked(body.x()+body.width()/2.,body.y()+19*layout.scale(),0);
        check(mc.screen instanceof WarChronicleScreen && target.equals(field(mc.screen,"player"))
                && (boolean)field(mc.screen,"shelf"),"medals belong to the requested player");
        escape(mc.screen);
        check(mc.screen==hub && SocialHubScreen.active(PlayerProfileScreen.class)==profile,"profile was replaced");
        if(arrow){
            var geometry=(SocialHubLayout)field(hub,"layout");
            var back=geometry.screen(geometry.back());
            hub.mouseClicked(back.x()+back.width()/2.,back.y()+back.height()/2.,0);
        }else escape(hub);
        check(SocialHubScreen.active(PlayerProfileScreen.class)==search && search.searchView()
                && ((EditBox)field(search,"search")).getValue().equals("Buil")
                && (int)field(search,"scroll")==24,"lost search history, text or scroll");
    }
    private static boolean openPaper(Screen shown) throws Exception {
        if(((List<?>)field(desk,"hits")).isEmpty())return false;
        var layout=(AllianceLayout)field(desk,"layout");
        var area=layout.screen(layout.sidebar(),0);
        shown.mouseClicked(area.x()+area.width()/2.,area.bottom()-12*layout.scale(),0);
        check(PolishedWorldMapScreen.foreground(shown) instanceof WarChronicleScreen
                || Minecraft.getInstance().screen instanceof WarChronicleScreen,"desk did not open the chronicle");
        return true;
    }
    static boolean step(PolishedWorldMapScreen atlas,int ticks) throws Exception {
        var mc=Minecraft.getInstance();
        if(ticks==1)phase=0;
        check(ticks<260,"timed out, current screen "+mc.screen);
        switch(phase) {
            case 0 -> {
                desk=new WarScreen(null);
                mc.setScreen(desk);
            }
            case 1 -> {
                if(!openPaper(desk))return false;
                escape(mc.screen);
                check(mc.screen==desk,"standalone desk return");
                escape(desk);
                check(mc.screen==null,"standalone desk must close to game");
                PlayerProfileScreen.openSearch(atlas);
                var search=SocialHubScreen.active(PlayerProfileScreen.class);
                ((EditBox)field(search,"search")).setValue("Buil");
                field(search,"scroll",24);
                profile(mc,search,mc.player.getUUID(),false);
                profile(mc,search,new UUID(5,48),true);
                escape(mc.screen);
                check(mc.screen==atlas,"hub did not return to the atlas");
            }
            case 2 -> {
                if(CityPublicDirectory.loading() || CityPublicDirectory.worldId(WarClient.view().dimension())==null
                        || field(atlas,"map")==null)return false;
                var layers=controls(atlas).stream().filter(c->c.id().equals("global."+WorldMapUiLayout.GLOBAL_LAYERS))
                        .findFirst().orElse(null);
                if(layers==null)return false;
                click(atlas,layers.bounds());
            }
            case 3 -> {
                var layers=controls(atlas).stream().filter(c->c.id().startsWith("layer.")).toList();
                if(layers.isEmpty())return false;
                var politics=(PoliticalAtlas)field(atlas,"politics");
                for(int i:new int[]{1,8,9})check(layers.get(i).name().equals(PoliticalAtlas.layerLabel(i)),
                        "wrong political filter label for "+i);
                int mask=politics.mask();
                click(atlas,layers.get(1).bounds());
                check(politics.mask()==(mask^2),"front toggle changed other layers");
                click(atlas,layers.get(1).bounds());
                check(politics.mask()==mask,"front did not restore");
                escape(atlas);
            }
            case 4 -> {
                var wars=controls(atlas).stream().filter(c->c.name().equals(PoliticalAtlas.tr("wars")))
                        .findFirst().orElse(null);
                if(wars==null)return false;
                click(atlas,wars.bounds());
                if(!(atlas.activeAtlasTool() instanceof WarScreen))return false;
                desk=(WarScreen)atlas.activeAtlasTool();
            }
            case 5 -> {
                var hits=(List<?>)field(desk,"hits");
                if(hits.isEmpty())return false;
                var old=field(desk,"selected");
                var layout=(AllianceLayout)field(desk,"layout");
                // The war desk has a header above its list, unlike the alliance's sideRow layout.
                // Only the rendered opponent rows have the sidebar list as their clipping area.
                var rows=new java.util.ArrayList<AllianceLayout.Rect>();
                for(var hit:hits){
                    if(!(field(hit,"clip") instanceof AllianceLayout.Rect clip)
                            || !layout.sidebar().contains(clip.x(),clip.y()))continue;
                    var row=(AllianceLayout.Rect)field(hit,"rect");
                    if(clip.contains(row.x()+row.width()/2.,row.y()+row.height()/2.))rows.add(row);
                }
                check(rows.size()>=2,"missing opponent rows "+rows+", sides="+field(desk,"sides"));
                var second=layout.screen(rows.get(1),0);
                atlas.mouseClicked(second.x()+second.width()/2.,second.y()+second.height()/2.,0);
                selected=(UUID)field(desk,"selected");
                check(selected!=null && !selected.equals(old),"selection "+old+" → "+selected+" at "+second
                        +", active="+atlas.ownsAtlasTool(desk)+", rows="+rows);
            }
            case 6 -> {
                if(!openPaper(atlas))return false;
                var paper=(WarChronicleScreen)atlas.activeAtlasTool();
                delayed=new Request(-1,mc.player.getUUID(),selected,WarClient.view().mine().id(),3);
                field(paper,"pending",delayed);
                field(paper,"since",Util.getMillis()-4000);
            }
            case 7 -> {
                var paper=(WarChronicleScreen)atlas.activeAtlasTool();
                var buttons=(List<?>)field(paper,"hits");
                if(buttons.size()<4)return false;
                click(atlas,(WorldMapUiLayout.Rect)field(buttons.getLast(),"rect"));
                var request=(Request)field(paper,"pending");
                check(request.token()!=delayed.token() && request.equals(new Request(request.token(),delayed.player(),
                        delayed.state(),delayed.war(),delayed.page())),"retry lost issue or filter");
                var page=new Page(3,5,null,false,request.player(),"Builder",0,List.of());
                WarChronicleScreen.accept(new Reply(delayed.token(),page));
                check(field(paper,"pending")==request,"late reply replaced retry");
                WarChronicleScreen.accept(new Reply(request.token(),page));
                check(field(paper,"page")==page && field(paper,"pending")==null,"embedded reply not delivered");
                escape(atlas);
                check(atlas.ownsAtlasTool(desk) && selected.equals(field(desk,"selected")),"Esc lost opponent");
                returned=ticks;
            }
            case 8 -> {
                // Let the five-request campaign window expire before the next real server round trip.
                if(ticks-returned<22)return false;
                if(!openPaper(atlas))return false;
            }
            case 9 -> {
                var paper=(WarChronicleScreen)atlas.activeAtlasTool();
                var buttons=(List<?>)field(paper,"hits");
                if(buttons.isEmpty() || field(paper,"pending")!=null)return false;
                click(atlas,(WorldMapUiLayout.Rect)field(buttons.get(2),"rect"));
                check(atlas.ownsAtlasTool(desk) && selected.equals(field(desk,"selected")),"close lost opponent");
                returned=ticks;
            }
            default -> {
                check(mc.screen==atlas && atlas.ownsAtlasTool(desk),"lost the atlas on return");
                return ticks-returned>=5;
            }
        }
        phase++;
        return false;
    }
}
