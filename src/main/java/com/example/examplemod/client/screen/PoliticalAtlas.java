package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarView.Battle;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.WarClient;
import com.example.examplemod.client.WarHud;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.map.BattleMapFx;
import com.example.examplemod.client.map.BattleSound;
import com.example.examplemod.client.map.MinimapClient;
import com.example.examplemod.client.map.PoliticalTerritories;
import com.example.examplemod.client.map.StateLandLayer;
import com.example.examplemod.client.map.WarFrontGeometry;
import com.example.examplemod.client.map.WarFrontOverlay;
import com.example.examplemod.network.StateLandSnapshotPayload;
import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;
import com.example.examplemod.client.screen.WorldMapUiLayout.Workspace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.example.examplemod.client.screen.CommunityStyle.*;

/** Read-only political view. All pointer actions are local inspection or camera movement. */
final class PoliticalAtlas {
    private static final int CREAM=0xffffedc5, ALERT=0xfffa9172;
    private static final double[] ZOOMS={.10,.26,.75};
    private final StateLandLayer borders;
    private final PoliticalTerritories territories=new PoliticalTerritories();
    private final List<Control> controls=new ArrayList<>();
    private record Control(Rect bounds, Runnable action) {}
    private record Detail(Component title, Component owner, Component control) {}
    private boolean names=true, military=true, focus;
    private boolean guide, soundHovered;
    private final BattleMapFx effects=new BattleMapFx();
    private UUID selectedWar, world;
    private StateLandSnapshotPayload directory;
    private List<Country> countries=List.of();
    private int firstCountry,cityCount;
    private record Country(UUID id,String name,int rgb,CityPlot anchor) {}
    private CityPlot pinned, hovered;
    private double pressX=Double.NaN, pressY;

    PoliticalAtlas(StateLandLayer borders) { this.borders=borders; }

    static Component tr(String key,Object... values) {
        return Component.translatable("gui.createcityexpansioncore.world_map.politics."+key,values);
    }
    boolean layer(int option) { return option==0?names:military; }
    void unpin() { pinned=null; pressX=Double.NaN; }
    void toggle(int option) {
        if (option==0) names=!names;
        else {
            military=!military;
            if (!military) BattleSound.stop();
        }
    }
    void toggleGuide() { guide=!guide; }
    boolean dismissGuide() { if (!guide) return false; guide=false; return true; }
    private void toggleSound() {
        var prefs=MinimapClient.settings();
        prefs.battleSounds=!prefs.battleSounds;
        prefs.save();
        if (!prefs.battleSounds) BattleSound.stop();
    }
    void clear() {
        guide=soundHovered=false;
        pinned=hovered=null;
        pressX=Double.NaN;
        selectedWar=null;
        focus=false;
        controls.clear();
    }
    void requestFocus(UUID war) { selectedWar=war; focus=true; military=true; pinned=null; guide=false; }
    private Battle current() {
        return WarPresentation.focus(borders.front().view(),selectedWar);
    }
    private void nextWar(PolishedWorldMapScreen host,Battle b) {
        var wars=borders.front().live();
        if (wars.isEmpty()) return;
        var next=wars.get(b==null?0:(wars.indexOf(b)+1)%wars.size());
        host.returnToWarFront(next.id(),next.target());
    }
    private CityPlot target(CityMapPanel map,Battle b) {
        if (b==null) return null;
        if (b.target()!=null) return map.dimensionId().equals(b.target().dimension())?b.target():null;
        var front=borders.front();
        var plots=front.candidates(b);
        if (plots.isEmpty()) plots=front.contact(b);
        return plots.stream().min(Comparator.comparingDouble(p->Math.hypot(
                p.centerX()-map.centerX(),p.centerZ()-map.centerZ()))).orElse(null);
    }
    Workspace prepare(CityMapPanel map,Workspace layout) {
        controls.clear();
        soundHovered=false;
        var id=CityPublicDirectory.worldId(map.dimensionId());
        if (!Objects.equals(world,id) || pinned!=null && !map.dimensionId().equals(pinned.dimension())) pinned=null;
        world=id;
        if (id!=null) {
            borders.sync(map,true);
            if (directory!=borders.snapshot()) rebuildDirectory(map,borders.snapshot());
            if (focus && borders.front().synced()) {
                var cell=target(map,current());
                if (cell!=null) map.restoreView(cell.centerX(),cell.centerZ(),Math.clamp(layout.map().height()/240.0,.58,1.3));
                focus=false;
            }
        }
        var card=layout.inspector();
        return new Workspace(layout.map(),new Rect(card.x(),card.y(),card.width(),layout.map().bottom()-card.y()),null);
    }

    private void rebuildDirectory(CityMapPanel map,StateLandSnapshotPayload data) {
        directory=data;
        countries=List.of();
        firstCountry=cityCount=0;
        if (data==null) return;
        var anchors=new java.util.HashMap<UUID,CityPlot>();
        for (var area:data.cities()) {
            if (!area.plots().isEmpty()) cityCount++;
            if (area.stateId()==null) continue;
            if (!area.plots().isEmpty()) anchors.putIfAbsent(area.stateId(),area.plots().getFirst());
            else {
                var home=CityPublicDirectory.estateCity(area.cityId());
                if (home!=null) for (var estate:home.estates()) if (map.dimensionId().equals(estate.dimension()))
                    anchors.putIfAbsent(area.stateId(),CityPlot.at(map.dimensionId(),estate.office()));
            }
        }
        var entries=new ArrayList<Country>();
        for (var s:data.states()) {
            CityPlot anchor=anchors.get(s.id());
            var box=borders.bounds(s);
            if (box!=null) {
                int x=(box.left()+box.right())/2,z=(box.top()+box.bottom())/2;
                anchor=s.plots().stream().min(Comparator.comparingDouble(p->Math.hypot(p.centerX()-x,p.centerZ()-z))).orElse(anchor);
            }
            if (anchor!=null) entries.add(new Country(s.id(),s.name(),s.color(),anchor));
        }
        entries.sort(Comparator.comparing(Country::name,String.CASE_INSENSITIVE_ORDER));
        countries=List.copyOf(entries);
    }

    private static boolean inside(CityMapPanel map,double x,double y) {
        return x>=map.viewportLeft() && x<map.viewportRight() && y>=map.viewportTop() && y<map.viewportBottom();
    }
    void paint(GuiGraphics g,CityMapPanel map,int mx,int my) {
        hovered=null;
        if (world==null) return;
        hovered=inside(map,mx,my)?StateLandLayer.plot(map,mx,my):null;
        territories.paint(g,map,borders,mx,my,military);
        if (military) borders.front().paintPolitical(g,map);
        if (pinned!=null) {
            int l=map.worldToScreenX(pinned.minX()), t=map.worldToScreenY(pinned.minZ());
            int w=map.worldToScreenX(pinned.maxX()+1)-l, h=map.worldToScreenY(pinned.maxZ()+1)-t;
            g.renderOutline(l-1,t-1,w+2,h+2,INSET);
            g.renderOutline(l,t,w,h,ACCENT);
        }
        territories.labels(g,map,borders,names,military);
    }
    void markers(GuiGraphics g,CityMapPanel map,Rect view) {
        if (world==null) return;
        effects.audio(map,borders.front(),world,military && MinimapClient.settings().battleSounds);
        if (!military) return;
        g.enableScissor(view.x(),view.y(),view.right(),view.bottom());
        try {
            if (map.zoom()>PoliticalTerritories.OVERVIEW) g.drawManaged(()->borders.front().markers(g,map));
            else for (var b:borders.front().live()) {
                var p=b.target();
                if (p==null || !map.dimensionId().equals(p.dimension())) continue;
                int x=map.worldToScreenX(p.centerX()),y=map.worldToScreenY(p.centerZ());
                g.fill(x-4,y-4,x+5,y+5,INSET);
                g.renderOutline(x-4,y-4,9,9,CREAM);
                int color=b.phase()==WarView.Phase.PAUSED?MUTED:ALERT;
                g.fill(x-1,y-3,x+2,y+1,color);
                g.fill(x-1,y+2,x+2,y+3,color);
            }
        }
        finally { g.disableScissor(); }
    }
    void press(double x,double y) { pressX=x; pressY=y; }
    boolean release(CityMapPanel map,double x,double y) {
        boolean tap=Math.hypot(x-pressX,y-pressY)<3 && inside(map,x,y);
        pressX=Double.NaN;
        if (!tap) return false;
        var p=StateLandLayer.plot(map,x,y);
        pinned=p.equals(pinned)?null:p;
        return true;
    }
    boolean click(double x,double y) {
        for (var c:controls) if (c.bounds.contains(x,y)) { c.action.run(); return true; }
        return false;
    }
    Component status() {
        var prefs=MinimapClient.settings();
        if (soundHovered) return tr(prefs.battleSounds?"sound.off":"sound.on");
        if (!guide && pinned!=null) return tr("history_hint",pinned.centerX(),pinned.centerZ());
        if (world!=null && military && (guide || prefs.contextHints)) {
            Battle b=current();
            if (b!=null && b.phase()==WarView.Phase.PAUSED) {
                var wait=WarScreen.waiting(borders.front().view(),b,WarClient.now());
                return b.target()==null?wait:wait.copy().append("   ·   ").append(route(b));
            }
            if (b!=null && b.target()!=null && !borders.front().view().dimension().equals(b.target().dimension()))
                return tr("route_tip",route(b));
            if (b!=null && b.target()!=null && b.involves(borders.front().view().own())) {
                // Looking at the Nether is not the same as standing on its objective.
                var player=Minecraft.getInstance().player;
                if (player!=null && !b.target().dimension().equals(player.level().dimension().location()))
                    return WarFrontPanel.tr("remote",WarScreen.world(b.target().dimension()),WarScreen.point(b));
                var signal=WarHud.current();
                if (signal!=null && b.id().equals(signal.war()) && b.phase()==signal.phase() && b.target().equals(signal.target())) {
                    switch (signal.directive()) {
                        case "idle","blocked","wall" -> { return WarScreen.tr("hud.do."+signal.directive()); }
                        case "join","rescue","elsewhere" -> {
                            return WarScreen.tr(signal.attacking()?"hud.do.join":"hud.do.rescue").copy()
                                    .append("   ·   ").append(route(b));
                        }
                        case "last" -> { return WarScreen.tr("hud.do.last",WarFrontGeometry.held(b.heldMillis())); }
                    }
                }
            }
            if (guide || b!=null) return tr("tip."+BattleGuide.hint(borders.front(),b));
        }
        return tr("status");
    }

    private static Component route(Battle b) {
        var p=b.target();
        var entry=WarFrontOverlay.anchor(b);
        return WarScreen.tr("route",WarScreen.world(p.dimension()),entry==null?p.centerX():entry.getX(),
                entry==null?p.centerZ():entry.getZ());
    }

    private String stateName(UUID id) {
        if (id!=null && borders.snapshot()!=null)
            for (var s:borders.snapshot().states()) if (s.id().equals(id)) return s.name();
        var view=borders.front().view();
        var country=view==null || id==null?null:view.side(id);
        return country==null?"—":country.name();
    }
    private Detail detail() {
        var p=pinned==null?hovered:pinned;
        var snap=borders.snapshot();
        if (world==null || snap==null) return new Detail(WarFrontPanel.tr("sync"),tr("hover"),null);
        if (p==null) {
            var battle=military?current():null;
            var view=borders.front().view();
            if (battle!=null && view!=null) {
                var target=battle.target();
                if (target!=null)
                    return new Detail(WarScreen.tr("target_world",WarScreen.world(target.dimension())),
                            WarScreen.point(battle),null);
                if (target==null) {
                    long now=WarClient.now();
                    for (var event:battle.log()) {
                        if (now-event.time()>5000) break;
                        var plot=event.plot();
                        if ("CAPTURE".equals(event.kind()) && plot!=null && view.dimension().equals(plot.dimension()))
                            return new Detail(tr("secured",stateName(event.state())),
                                    WarFrontPanel.tr("coords",plot.centerX(),plot.centerZ()),null);
                    }
                }
            }
            return new Detail(tr("overview",countries.size(),cityCount),tr("hover"),null);
        }
        var estate=territories.estateAt(p);
        var city=estate==null?territories.cityAt(p):CityPublicDirectory.estateCity(estate.cityId());
        var state=borders.at(p);
        var cell=borders.front().at(p);
        UUID owner=cell!=null?cell.owner():state!=null?state.id():city==null?null:territories.stateOf(city.id());
        Component control=cell!=null && !cell.owner().equals(cell.controller())
                ?WarFrontPanel.tr("control",stateName(cell.controller())):null;
        if (estate!=null) return new Detail(tr("estate_name",estate.name()),
                control!=null?WarFrontPanel.tr("owner",stateName(owner)):tr("city_name",city==null?"—":city.name()),
                control!=null?control:owner==null?null:tr("state_name",stateName(owner)));
        if (city!=null) return new Detail(tr("city_name",city.name()),
                owner==null?tr("independent"):tr("state_name",stateName(owner)),control==null?tr("protected"):control);
        if (owner!=null) return new Detail(control!=null?WarFrontPanel.tr("owner",stateName(owner)):tr("state_name",stateName(owner)),
                cell==null || cell.kind()==WarView.Kind.STATE?tr("public"):WarFrontPanel.tr("kind."+cell.kind().name().toLowerCase(Locale.ROOT)),control);
        var title=tr("unmarked");
        return new Detail(pinned==null?tr("cursor",title):title,
                WarScreen.tr("target",p.centerX(),p.centerZ()),null);
    }
    private void line(GuiGraphics g,Font f,Component text,int x,int y,int width,int color) {
        g.drawString(f,WorldMapChrome.fit(f,text,width),x,y,color,false);
    }
    private void button(GuiGraphics g,Font f,AtlasFocus keyboard,Rect bounds,Component text,
                        int mx,int my,boolean selected,boolean primary,Runnable action) {
        boolean available=keyboard!=null && action!=null;
        control(g,bounds,selected,available && bounds.contains(mx,my),action!=null,primary);
        String label=WorldMapChrome.fit(f,text,bounds.width()-5);
        g.drawString(f,label,bounds.x()+(bounds.width()-f.width(label))/2,bounds.y()+(bounds.height()-8)/2,
                action==null?MUTED:selected?ACCENT:TEXT,false);
        if (available) {
            keyboard.add("politics."+controls.size(),text,text,bounds,action);
            controls.add(new Control(bounds,action));
        }
    }

    void sidebar(GuiGraphics g,PolishedWorldMapScreen host,CityMapPanel map,Rect r,AtlasFocus keyboard,int mx,int my) {
        if (r.x()>=host.width || r.height()<65) return;
        var f=Minecraft.getInstance().font;
        panel(g,r.x(),r.y(),r.width(),r.height());
        int x=r.x()+7,y=r.y()+7,w=r.width()-14;
        int tier=map.zoom()<=PoliticalTerritories.OVERVIEW?0:map.zoom()<PoliticalTerritories.PARCELS?1:2;
        for (int i=0;i<3;i++) {
            int slot=i;
            int left=x+i*(w+3)/3, right=x+(i+1)*(w+3)/3-3;
            button(g,f,keyboard,new Rect(left,y,right-left,18),tr("zoom."+i),mx,my,tier==i,false,()->{
                var p=pinned;
                map.restoreView(p==null?map.centerX():p.centerX(),p==null?map.centerZ():p.centerZ(),ZOOMS[slot]);
            });
        }
        y+=23;
        Battle b=world!=null && military?current():null;
        int bottom=r.bottom()-25;
        int helpWidth=w<152?20:Math.min(57,w/3);
        int actions=w-helpWidth-28;
        boolean frontAvailable=military && world!=null && !borders.front().live().isEmpty();
        var parcel=pinned;
        int deskWidth=!frontAvailable?actions:(actions-4)*(parcel==null?43:49)/100;
        button(g,f,keyboard,new Rect(x,bottom,deskWidth,19),tr(parcel==null?"wars":"history"),mx,my,false,b==null,()->{
            if (parcel!=null) {
                WarCampaignScreen.history(host,parcel);
                return;
            }
            var view=borders.front().view();
            UUID enemy=b==null || view==null?null:b.involves(view.own())?b.other(view.own()):b.b();
            host.openAtlasTool(new WarScreen(host,enemy));
        });
        if (frontAvailable) button(g,f,keyboard,new Rect(x+deskWidth+4,bottom,actions-4-deskWidth,19),
                f.width(tr("aim"))>actions-deskWidth-12?WarCampaignScreen.tr("front"):tr("aim"),mx,my,false,true,
                b==null?()->nextWar(host,null):()->host.returnToWarFront(b.id(),b.target()));
        var help=new Rect(x+actions+3,bottom,helpWidth,19);
        button(g,f,keyboard,help,w<152?Component.literal("?"):tr(guide?"help.close":"help.open"),
                mx,my,guide,false,this::toggleGuide);
        var sound=new Rect(x+w-22,bottom,22,19);
        boolean enabled=MinimapClient.settings().battleSounds;
        soundHovered=keyboard!=null && sound.contains(mx,my);
        control(g,sound,false,soundHovered,true,false);
        BattleGuide.speaker(g,sound.x()+11,sound.y()+9,enabled);
        if (keyboard!=null) {
            var label=tr(enabled?"sound.off":"sound.on");
            keyboard.add("politics.sound",label,label,sound,this::toggleSound);
            controls.add(new Control(sound,this::toggleSound));
        }
        int room=bottom-y;
        if (guide) {
            BattleGuide.draw(g,f,borders.front(),b,x,y,w,room);
            return;
        }
        var info=detail();
        if (room>=(b==null?34:88)) {
            boolean third=info.control()!=null && room>=(b==null?45:99);
            int h=third?40:29;
            WorldMapChrome.rounded(g,x,y,w,h,4,INSET);
            line(g,f,info.title(),x+5,y+5,w-10,ACCENT);
            line(g,f,info.owner(),x+5,y+16,w-10,TEXT);
            if (third) line(g,f,info.control(),x+5,y+27,w-10,CREAM);
            y+=h+5;
        }
        if (b!=null && bottom-y>=42) {
            var view=borders.front().view();
            boolean participant=b.involves(view.own());
            boolean battleHere=b.target()!=null && map.dimensionId().equals(b.target().dimension());
            boolean remote=b.target()!=null && !battleHere;
            if (b.target()!=null && (hovered!=null || pinned!=null || room<88) && bottom-y>=54) {
                var location=route(b);
                if (f.width(location)>w) {
                    if (bottom-y>=66) {
                        line(g,f,WarScreen.tr("target_world",WarScreen.world(b.target().dimension())),x,y,w,remote?ALERT:CREAM);
                        y+=12;
                    }
                    location=WarScreen.point(b);
                }
                line(g,f,location,x,y,w,remote?ALERT:CREAM);
                y+=12;
            }
            if (bottom-y>=136) {
                line(g,f,b.target()==null?WarScreen.tr("control"):tr("control_header"),x,y,w,MUTED);
                y+=13;
            }
            int column=w;
            if (borders.front().live().size()>1) {
                column-=26;
                button(g,f,keyboard,new Rect(x+w-23,y,23,20),Component.literal("›"),mx,my,false,false,()->nextWar(host,b));
            }
            for (int i=0;i<2;i++) {
                UUID side=i==0?b.a():b.b();
                String count=Integer.toString(i==0?b.controlledA():b.controlledB());
                g.fill(x,y,x+3,y+8,borders.front().color(side));
                int end=x+column-f.width(count);
                boolean ours=side.equals(view.own());
                int labelEnd=end-4;
                if (b.target()!=null) {
                    boolean offense=side.equals(b.turn());
                    var role=tr(offense?"attack_count":"defend_count",offense?b.attackers():b.defenders());
                    int roleWidth=Math.min(Math.max(0,column-50),f.width(role));
                    labelEnd-=roleWidth+4;
                    line(g,f,role,labelEnd,y,roleWidth,offense?ALERT:CREAM);
                }
                var name=participant && ours?tr("our_country",stateName(side)):Component.literal(stateName(side));
                line(g,f,name,x+7,y,labelEnd-x-10,ours?ACCENT:TEXT);
                g.drawString(f,count,end,y,CREAM,false);
                y+=11;
            }
            boolean disputed=b.defenders()>0 && b.phase()==WarView.Phase.ATTACK;
            var phase=disputed?WarFrontPanel.tr("contested"):WarScreen.phase(b);
            if (b.phase()==WarView.Phase.PAUSED && !WarPresentation.rally(b))
                phase=WarScreen.waiting(view,b,WarClient.now());
            String clock=WarPresentation.rally(b)?WarPresentation.clock(b.battleEnds(),WarClient.now()):
                    b.phase()==WarView.Phase.PREPARE?WarPresentation.clock(b.deadline(),WarClient.now()):
                    b.target()==null?"":WarFrontGeometry.held(b.heldMillis())+" / 3:00";
            int end=x+w-f.width(clock);
            line(g,f,phase,x,y,end-x-3,disputed?ALERT:ACCENT);
            g.drawString(f,clock,end,y,CREAM,false);
            y+=11;
            int split=b.target()!=null?WarFrontGeometry.filled(b.heldMillis(),w)
                    :(int)(w*(long)b.controlledA()/Math.max(1L,(long)b.controlledA()+b.controlledB()));
            g.fill(x,y,x+w,y+3,b.target()==null?borders.front().color(b.b()):EDGE);
            if (split>0) g.fill(x,y,x+split,y+3,b.target()==null?borders.front().color(b.a()):disputed?ALERT:ACCENT);
            y+=9;
            if (bottom-y>=90) {
                var hint=!participant?WarScreen.tr("observer"):remote?tr("remote"):
                        b.target()!=null?tr("attacking",stateName(b.turn()))
                        :WarFrontPanel.tr("available",borders.front().candidates(b).size());
                line(g,f,hint,x,y,w,MUTED);
                y+=14;
            }
        }
        boolean occupation=world!=null && military && borders.front().view()!=null && !borders.front().view().occupations().isEmpty();
        int keys=b!=null?6:occupation?4:3;
        int space=bottom-y-4;
        if (space>=keys*11) {
            g.fill(x,y,x+w,y+1,EDGE);
            y+=4;
            int gap=Math.min(15,space/keys);
            for (int i=0;i<keys;i++) legend(g,f,x,y+i*gap,w,i==3 && b==null?5:i,false);
            y+=gap*keys+3;
        } else if (bottom-y>=33) {
            for (int i=0;i<keys;i++) legend(g,f,x+i/3*(w/2),y+i%3*11,w/2,i==3 && b==null?5:i,true);
            y+=36;
        }
        if (world!=null && !countries.isEmpty() && bottom-y>=39) {
            int slots=Math.min(countries.size(),(bottom-y-21)/18);
            g.fill(x,y,x+w,y+1,EDGE);
            line(g,f,tr("directory"),x,y+6,w-38,MUTED);
            if (countries.size()>slots) {
                button(g,f,keyboard,new Rect(x+w-30,y+2,30,15),Component.literal("›"),mx,my,false,false,
                        ()->firstCountry=(firstCountry+slots)%countries.size());
            }
            y+=19;
            for (int i=0;i<slots;i++) {
                var country=countries.get((firstCountry+i)%countries.size());
                var box=new Rect(x,y,w,16);
                boolean hot=keyboard!=null && box.contains(mx,my);
                WorldMapChrome.rounded(g,x,y,w,16,3,hot?RAISED:INSET);
                int flag=military?borders.front().countryInk(country.id(),country.rgb()):country.rgb();
                g.fill(x+5,y+4,x+13,y+12,0xff000000|flag);
                Component label=Component.literal(country.name());
                line(g,f,label,x+18,y+4,w-35,hot?ACCENT:TEXT);
                g.drawString(f,"›",x+w-11,y+4,MUTED,false);
                if (keyboard!=null) {
                    Runnable locate=()->{
                        pinned=country.anchor();
                        map.restoreView(pinned.centerX(),pinned.centerZ(),ZOOMS[1]);
                    };
                    keyboard.add("politics.country."+country.id(),label,label,box,locate);
                    controls.add(new Control(box,locate));
                }
                y+=18;
            }
        }
    }

    private void legend(GuiGraphics g,Font f,int x,int y,int w,int row,boolean compact) {
        Component text=compact?tr("key."+row):switch (row) {
            case 0 -> tr("state");
            case 1 -> tr("city");
            case 2 -> tr("estate");
            default -> WarFrontPanel.tr(row==3?"key.front":row==4?"key.target":"key.occupied");
        };
        switch (row) {
            case 0 -> { g.fill(x,y,x+14,y+9,0x8061a783); g.renderOutline(x,y,14,9,0xffaed5ae); }
            case 1 -> { g.renderOutline(x,y,14,9,CREAM); g.fill(x+5,y+2,x+9,y+7,CREAM); }
            case 2 -> { for(int i=0;i<14;i+=5) { g.fill(x+i,y,x+i+3,y+1,ACCENT);g.fill(x+i,y+8,x+i+3,y+9,ACCENT); }
                g.fill(x,y+3,x+1,y+6,ACCENT);g.fill(x+12,y+3,x+13,y+6,ACCENT); }
            case 3 -> { g.fill(x,y+3,x+14,y+6,ALERT);g.fill(x+4,y+3,x+8,y+6,CREAM); }
            case 4 -> { g.renderOutline(x+2,y,9,9,ACCENT); g.fill(x+5,y+3,x+8,y+6,ACCENT); }
            case 5 -> { for (int i=1;i<14;i+=4) g.fill(x+i,y,x+i+2,y+9,MUTED); }
        }
        line(g,f,text,x+20,y,w-20,TEXT);
    }
}
