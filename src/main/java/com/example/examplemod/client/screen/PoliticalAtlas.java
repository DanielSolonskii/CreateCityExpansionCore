package com.example.examplemod.client.screen;
import com.example.examplemod.client.WarIntelClient;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.map.PoliticalLayers;
import com.example.examplemod.client.screen.PoliticalDirectory.Country;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;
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

/** Political overview. Border edits are confirmed in the shared state land editor. */
final class PoliticalAtlas {
    private static final int CREAM=0xffffedc5, ALERT=0xfffa9172;
    private static final double[] ZOOMS={.10,.26,.75};
    private final StateLandLayer borders;
    private final PoliticalTerritories territories=new PoliticalTerritories();
    private final HistoricAtlas archive=new HistoricAtlas();
    private final List<Control> controls=new ArrayList<>();
    private record Control(Rect bounds, Runnable action) {}
    private record Detail(Component title, Component owner, Component control) {}
    private boolean focus,homePending,typing;
    private final PoliticalLayers layers=new PoliticalLayers();
    private UUID countryPending;
    private enum Page { AUTO, OVERVIEW, LAND, WAR, LAYERS, INDEX }
    private Page page=Page.AUTO;
    private int scroll,maxScroll,sort;
    private boolean stars,legendOpen;
    private String query="";
    private List<?> estateData;
    private List<Country> ranked=List.of();
    private final java.util.Map<UUID,Integer> distances=new java.util.HashMap<>();
    private boolean rankingDirty=true;
    private long refreshRank;
    private Rect clip;
    private Rect input;
    private UUID inspected;
    private CityPlot deferredPin;
    private boolean waitingForPin;
    private boolean guide, soundHovered;
    private final BattleMapFx effects=new BattleMapFx();
    private UUID selectedWar, world;
    private StateLandSnapshotPayload directory;
    private List<Country> countries=List.of();
    private int cityCount;
    private CityPlot pinned, hovered;
    private double pressX=Double.NaN, pressY;

    PoliticalAtlas(StateLandLayer borders) { this.borders=borders; }

    static Component tr(String key,Object... values) {
        return Component.translatable("gui.createcityexpansioncore.world_map.politics."+key,values);
    }
    // Both the toolbar and the inspector use the same bit order and translations.
    static final int LAYER_COUNT=11;
    static Component layerLabel(int option) { return tr("ui.layer."+option); }
    boolean layer(int option) { return (layers.mask() & (1<<option))!=0; }
    int mask() { return layers.mask(); }
    void restore(int mask) {
        if (mask<0) layers.preset(0); else layers.restore(mask);
        if (!layers.front) BattleSound.stop();
    }
    void toggle(int option) { restore(mask() ^ (1<<option)); }
    void toggleGuide() { guide=!guide; typing=false; scroll=0; }
    private void show(Page next) {
        archive.close();
        page=next;
        guide=typing=legendOpen=false;
        scroll=maxScroll=0;
        rankingDirty=true;
    }
    void filters() { show(Page.LAYERS); }
    void catalog() { show(Page.INDEX); }
    void locate(UUID id) {
        countryPending=id;
        waitingForPin=homePending=false;
        show(Page.OVERVIEW);
    }
    void home(CityMapPanel map) {
        locate(null);
        homePending=true;
    }
    CityPlot pinned() { return waitingForPin?deferredPin:pinned; }
    void pin(CityPlot plot) {
        if (plot==null) { unpin(); return; }
        countryPending=inspected=null;
        homePending=focus=false;
        deferredPin=plot;
        waitingForPin=true;
        show(Page.LAND);
    }
    void unpin() {
        pinned=deferredPin=null;
        countryPending=inspected=null;
        homePending=waitingForPin=false;
        pressX=Double.NaN;
        if (!archive.open() && (page==Page.LAND || page==Page.OVERVIEW)) show(Page.AUTO);
    }
    boolean dismissGuide() {
        if(archive.open()) { archive.close(); return true; }
        if (guide) { toggleGuide(); return true; }
        if (page==Page.INDEX || page==Page.LAYERS) { show(Page.OVERVIEW); return true; }
        return false;
    }
    boolean scroll(double delta) {
        scroll=Math.clamp(scroll-(int)Math.copySign(25,delta),0,maxScroll);
        return true;
    }
    boolean keyPressed(int key) {
        if (key==GLFW.GLFW_KEY_PAGE_UP || key==GLFW.GLFW_KEY_PAGE_DOWN)
            return scroll(key==GLFW.GLFW_KEY_PAGE_UP?1:-1);
        if (page!=Page.INDEX || !typing) return false;
        if (key==GLFW.GLFW_KEY_ESCAPE || key==GLFW.GLFW_KEY_TAB || key==GLFW.GLFW_KEY_ENTER) typing=false;
        else if (key==GLFW.GLFW_KEY_BACKSPACE && !query.isEmpty()) {
            query=query.substring(0,query.offsetByCodePoints(query.length(),-1));
            scroll=0;
        }
        return true;
    }
    boolean charTyped(char c) {
        if (page!=Page.INDEX || !typing) return false;
        if (!Character.isISOControl(c) && c!='§' && !Character.isSurrogate(c) && query.length()<48) {
            query+=c;
            scroll=0;
        }
        return true;
    }
    private void toggleSound() {
        var prefs=MinimapClient.settings();
        prefs.battleSounds=!prefs.battleSounds;
        prefs.save();
        if (!prefs.battleSounds) BattleSound.stop();
    }
    void clear() {
        archive.close();
        guide=soundHovered=typing=false;
        show(Page.AUTO);
        countryPending=inspected=null;
        homePending=waitingForPin=false;
        pinned=hovered=null;
        pressX=Double.NaN;
        selectedWar=null;
        focus=false;
        controls.clear();
    }
    void requestFocus(UUID war) {
        unpin();
        show(Page.WAR);
        selectedWar=war;
        focus=layers.front=layers.candidates=true;
    }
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
        input=clip=null;
        var id=CityPublicDirectory.worldId(map.dimensionId());
        if(!Objects.equals(world,id)) archive.close();
        archive.prepare(map);
        if (!Objects.equals(world,id) || pinned!=null && !map.dimensionId().equals(pinned.dimension())) pinned=null;
        world=id;
        if (id!=null) {
            borders.sync(map,true);
            if (directory!=borders.snapshot() || estateData!=CityPublicDirectory.estateCities(map.dimensionId()))
                rebuildDirectory(map,borders.snapshot());
            if (waitingForPin && deferredPin.dimension().equals(map.dimensionId())) {
                pinned=deferredPin;
                waitingForPin=false;
            }
            if (directory!=null && (countryPending!=null || homePending)) {
                Country selected=country(homePending?directory.ownState():countryPending);
                if (selected!=null) {
                    inspected=selected.id();
                    pinned=selected.anchor();
                    selected.fit(map);
                } else catalog();
                countryPending=null;
                homePending=false;
            }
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
        cityCount=0;
        estateData=CityPublicDirectory.estateCities(map.dimensionId());
        rankingDirty=true;
        if (data==null) return;
        for (var area:data.cities()) if (!area.plots().isEmpty()) cityCount++;
        countries=PoliticalDirectory.build(data);
    }

    private Country country(UUID id) {
        if (id!=null) for (var c:countries) if (c.id().equals(id)) return c;
        return null;
    }
    private UUID owner(CityPlot p) {
        if (p==null || world==null) return null;
        var cell=borders.front().at(p);
        if (cell!=null) return cell.owner();
        var state=borders.at(p);
        if (state!=null) return state.id();
        var estate=territories.estateAt(p);
        if (estate!=null) return territories.stateOf(estate.cityId());
        var city=territories.cityAt(p);
        return city==null?null:territories.stateOf(city.id());
    }

    private static boolean inside(CityMapPanel map,double x,double y) {
        return x>=map.viewportLeft() && x<map.viewportRight() && y>=map.viewportTop() && y<map.viewportBottom();
    }
    void paint(GuiGraphics g,CityMapPanel map,int mx,int my) {
        hovered=null;
        if (world==null) return;
        hovered=inside(map,mx,my)?StateLandLayer.plot(map,mx,my):null;
        if(archive.open()) archive.paint(g,map);
        else {
            territories.paint(g,map,borders,mx,my,layers);
            borders.front().paintPolitical(g,map,layers);
        }
        if (pinned!=null) {
            int l=map.worldToScreenX(pinned.minX()), t=map.worldToScreenY(pinned.minZ());
            int w=map.worldToScreenX(pinned.maxX()+1)-l, h=map.worldToScreenY(pinned.maxZ()+1)-t;
            g.renderOutline(l-1,t-1,w+2,h+2,INSET);
            g.renderOutline(l,t,w,h,ACCENT);
        }
        if(!archive.open()) territories.labels(g,map,borders,layers);
    }
    void markers(GuiGraphics g,CityMapPanel map,Rect view) {
        if (world==null || archive.open()) return;
        effects.audio(map,borders.front(),world,layers.front && MinimapClient.settings().battleSounds);
        if (!layers.front) return;
        g.enableScissor(view.x(),view.y(),view.right(),view.bottom());
        try {
            if (map.zoom()>PoliticalTerritories.OVERVIEW) g.drawManaged(()->borders.front().markers(g,map,layers));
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
        if (archive.open()) pinned=p.equals(pinned)?null:p;
        else if (p.equals(pinned)) unpin();
        else {
            pinned=p;
            inspected=owner(p);
            show(map.zoom()<=PoliticalTerritories.OVERVIEW && inspected!=null?Page.OVERVIEW:Page.LAND);
        }
        return true;
    }
    boolean click(double x,double y) {
        if (input==null || !input.contains(x,y)) typing=false;
        for (var c:controls) if (c.bounds.contains(x,y)) { c.action.run(); return true; }
        return false;
    }
    Component status() {
        if(archive.open()) return archive.status(hovered==null?pinned:hovered);
        var prefs=MinimapClient.settings();
        if (soundHovered) return tr(prefs.battleSounds?"sound.off":"sound.on");
        if (world!=null && layers.front && (guide || prefs.contextHints)) {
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
        if (!guide && pinned!=null) return tr("history_hint",pinned.centerX(),pinned.centerZ());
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
            var battle=layers.front?current():null;
            var view=borders.front().view();
            if (battle!=null && view!=null) {
                var target=battle.target();
                if (target!=null)
                    return new Detail(tr("ui.target",WarScreen.world(target.dimension())),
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
        var battle=layers.front?current():null;
        if (cell!=null && battle!=null && battle.involves(owner) && battle.dominance()!=null) {
            var side=battle.dominance().own(owner);
            boolean capital=p.equals(side.capital());
            String role=capital?"capital":side.centers().contains(p)?"center":cell.kind().name().toLowerCase(Locale.ROOT);
            int points=com.example.examplemod.city.WarDominance.points(cell.kind(),capital);
            var title=estate!=null?tr("estate_name",estate.name()):city!=null?tr("city_name",city.name()):
                    WarFrontPanel.tr("owner",stateName(owner));
            return new Detail(title,WarScreen.tr("power."+role,points),
                    control!=null?control:tr("state_name",stateName(owner)));
        }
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
        if (clip!=null && (bounds.y()>=clip.bottom() || bounds.bottom()<=clip.y())) return;
        Rect hit=clip==null?bounds:WorldMapUiLayout.visiblePart(bounds,clip);
        boolean available=keyboard!=null && action!=null;
        control(g,bounds,selected,available && hit.contains(mx,my),action!=null,primary);
        String label=WorldMapChrome.fit(f,text,bounds.width()-5);
        g.drawString(f,label,bounds.x()+(bounds.width()-f.width(label))/2,bounds.y()+(bounds.height()-8)/2,
                action==null?MUTED:selected?ACCENT:TEXT,false);
        if (available) {
            keyboard.add("politics."+bounds.x()+"."+(bounds.y()+(clip!=null?scroll:0)),text,text,hit,action);
            controls.add(new Control(hit,action));
        }
    }

    private void timeline(GuiGraphics g,PolishedWorldMapScreen host,CityMapPanel map,Rect r,AtlasFocus keyboard,int mx,int my) {
        var f=Minecraft.getInstance().font;
        int x=r.x()+7,y=r.y()+7,w=r.width()-14,half=(w-4)/2,bottom=r.bottom()-26;
        var frame=archive.frame;
        int back=Math.min(68,w/2);
        WarMotion.draw(g,WarMotion.Mark.RESTORE,x+8,y+9);
        line(g,f,tr("archive.title"),x+21,y+5,w-back-24,ACCENT);
        button(g,f,keyboard,new Rect(x+w-back,y,back,18),tr("archive.live"),mx,my,false,false,archive::close);
        y+=23;
        boolean available=!archive.waiting();
        var selected=pinned;
        button(g,f,keyboard,new Rect(x,bottom,half,19),tr(archive.filtered()?"archive.all":"archive.parcel"),mx,my,
                archive.filtered(),false,available && (archive.filtered() || selected!=null)?()->{
                    if(archive.filtered()) pinned=null;
                    archive.open(map,pinned);
                }:null);
        if(frame==null || archive.failed) {
            line(g,f,archive.status(null),x,y+8,w,CREAM);
            if(bottom-y>40 && !archive.waiting()) line(g,f,tr("archive.explain"),x,y+23,w,MUTED);
            button(g,f,keyboard,new Rect(x+half+4,bottom,w-half-4,19),tr("archive.refresh"),mx,my,false,true,
                    available?()->archive.request(0):null);
            return;
        }
        int i=frame.index(),n=frame.total();
        var event=frame.event();
        var view=borders.front().view();
        var battle=view==null?null:view.mine();
        boolean canNegotiate=battle!=null && view.commander() && !battle.reparations()
                && WarPresentation.hasFront(battle) && event.from().equals(view.own()) && battle.involves(event.to());
        button(g,f,keyboard,new Rect(x+half+4,bottom,w-half-4,19),tr(canNegotiate?"archive.treaty":"archive.focus"),mx,my,
                false,true,canNegotiate?()->WarCampaignScreen.open(host,view,battle,true):archive::center);
        if(bottom-y<45) return;
        int side=22;
        button(g,f,keyboard,new Rect(x,y,side,18),Component.literal("◀"),mx,my,false,false,
                available && i+1<n?()->archive.request(i+1):null);
        button(g,f,keyboard,new Rect(x+w-side,y,side,18),Component.literal("▶"),mx,my,false,false,
                available && i>0?()->archive.request(i-1):null);
        var date=archive.waiting()?tr("archive.loading"):Component.literal(archive.date());
        int space=w-2*side-6;
        line(g,f,date,x+side+3+Math.max(0,(space-f.width(date))/2),y+5,space,CREAM);
        y+=21;
        g.fill(x,y,x+w,y+2,EDGE);
        int mark=x+(w-4)*(n-i)/n;
        g.fill(x,y,mark+3,y+2,ACCENT);
        g.fill(mark,y-1,mark+4,y+3,CREAM);
        y+=6;
        button(g,f,keyboard,new Rect(x,y,half,18),tr("archive.before"),mx,my,!archive.after,false,()->archive.after=false);
        button(g,f,keyboard,new Rect(x+half+4,y,w-half-4,18),tr("archive.after"),mx,my,archive.after,false,()->archive.after=true);
        y+=22;
        if(bottom-y<14)return;
        String number=(n-i)+" / "+n;
        int end=x+w-f.width(number);
        int transferred=frame.moved().size();
        var outcome=frame.returns()==0?tr(event.peace()?"archive.peace":"archive.victory",transferred)
                :frame.returns()==transferred?tr("archive.returned",transferred)
                :tr("archive.mixed",frame.returns(),transferred);
        line(g,f,outcome,x,y,end-x-3,ACCENT);
        g.drawString(f,number,end,y,MUTED,false);
        y+=13;
        if(bottom-y>=25) for(int row=0;row<2;row++) {
            var id=row==0?event.from():event.to();
            int count=row==0?frame.donor().size():frame.recipient().size();
            int change=(row==0?-1:1)*frame.moved().size();
            String value=frame.complete()?count+" → "+(count+change):(change>0?"+":"")+change;
            int color=row==0?HistoricAtlas.COPPER:HistoricAtlas.JADE;
            g.fill(x,y,x+4,y+8,color);
            line(g,f,Component.literal(archive.name(id)),x+8,y,w-f.width(value)-11,TEXT);
            g.drawString(f,value,x+w-f.width(value),y,color,false);
            y+=12;
        }
        if(bottom-y>=14) {
            line(g,f,tr(frame.complete()?"archive.legend":"archive.fragment"),x,y+1,w,CREAM);
            y+=14;
        }
        if(bottom-y>=19) {
            var spot=selected!=null?selected:event.plot();
            button(g,f,keyboard,new Rect(x,y,w,18),tr("archive.log",spot.centerX(),spot.centerZ()),mx,my,false,false,
                    ()->WarCampaignScreen.history(host,spot));
        }
    }

    void sidebar(GuiGraphics g,PolishedWorldMapScreen host,CityMapPanel map,Rect r,AtlasFocus keyboard,int mx,int my) {
        layers.relations(host.atlasRelations(),borders.snapshot());
        if (world!=null && !archive.open() && !guide && hovered!=null && pinned==null
                && (page==Page.WAR || page==Page.AUTO && layers.front && current()!=null)
                && owner(hovered)!=null) {
            var detail=detail();
            var text=detail.title().copy().append("\n").append(detail.owner());
            if (detail.control()!=null) text.append("\n").append(detail.control());
            host.politicalTooltip(text,true);
        }
        if (r.x()>=host.width || r.height()<65) return;
        panel(g,r.x(),r.y(),r.width(),r.height());
        if (archive.open()) {timeline(g,host,map,r,keyboard,mx,my);return;}
        new Panel(g,host,map,keyboard,mx,my).render(r);
    }

    /** Header and actions stay fixed. Only controls intersecting the visible body participate in focus. */
    private final class Panel {
        final GuiGraphics g;
        final PolishedWorldMapScreen host;
        final CityMapPanel map;
        final AtlasFocus keyboard;
        final int mx,my;
        final Font f=Minecraft.getInstance().font;
        final Battle battle=world==null?null:current();
        final Page active=page==Page.AUTO?(battle!=null && layers.front?Page.WAR:Page.OVERVIEW):page;
        int x,y,w;

        Panel(GuiGraphics g,PolishedWorldMapScreen host,CityMapPanel map,AtlasFocus keyboard,int mx,int my) {
            this.g=g; this.host=host; this.map=map; this.keyboard=keyboard;
            this.mx=mx; this.my=my;
        }

        void render(Rect bounds) {
            x=bounds.x()+6;
            w=bounds.width()-12;
            y=bounds.y()+6;
            int footer=bounds.bottom()-24;
            Page[] pages={Page.OVERVIEW,Page.LAND,Page.WAR,Page.LAYERS};
            for (int i=0;i<4;i++) {
                Page tab=pages[i];
                var label=ui("page."+i);
                Rect slot=slot(i,4,18);
                // Give the longer plot label a few pixels from the shorter War tab.
                if (i==1) slot=new Rect(slot.x(),slot.y(),slot.width()+4,slot.height());
                if (i==2) slot=new Rect(slot.x()+4,slot.y(),slot.width()-4,slot.height());
                boolean selected=tab==active || tab==Page.OVERVIEW && active==Page.INDEX;
                Component text=f.width(label)+5>slot.width()?ui("small."+i):label;
                key(slot,text,selected,false,()->show(tab));
                tip(slot,label);
            }
            y+=22;
            footer(footer);
            if (footer<=y+5) return;
            Rect body=new Rect(x,y,w,footer-y-4);
            clip=body;
            w-=5;
            y-=scroll;
            g.enableScissor(body.x(),body.y(),body.right(),body.bottom());
            try {
                if (guide) {
                    int h=Math.max(164,body.height());
                    BattleGuide.draw(g,f,borders.front(),battle,x,y,w,h);
                    y+=h;
                    wrap(ui("power"),MUTED);
                } else if (world==null || directory==null) {
                    wrap(WarFrontPanel.tr("sync"),CREAM);
                } else switch (active) {
                    case INDEX -> index();
                    case LAYERS -> filtersPanel();
                    case WAR -> battlePanel();
                    case LAND -> territory();
                    default -> overview();
                }
            } finally { g.disableScissor(); clip=null; }
            maxScroll=Math.max(0,y+scroll-body.bottom());
            scroll=Math.min(scroll,maxScroll);
            if (maxScroll>0) {
                int h=Math.min(body.height(),Math.max(9,body.height()*body.height()/(body.height()+maxScroll)));
                int sy=body.y()+(body.height()-h)*scroll/maxScroll;
                g.fill(body.right()-2,body.y(),body.right(),body.bottom(),EDGE);
                g.fill(body.right()-2,sy,body.right(),sy+h,ACCENT);
                if (keyboard!=null) {
                    Rect track=new Rect(body.right()-5,body.y(),5,body.height());
                    tip(track,ui("wheel"));
                    controls.add(new Control(track,()->scroll=Math.clamp((int)((my-body.y())*(double)maxScroll/body.height()),0,maxScroll)));
                }
            }
        }

        void footer(int row) {
            int before=y; y=row;
            int helpWidth=w<170?20:44;
            int available=w-28-helpWidth;
            boolean aim=world!=null && !borders.front().live().isEmpty();
            int left=(available-3)/2;
            var parcel=pinned;
            var first=parcel!=null?tr("history"):tr("wars");
            key(new Rect(x,y,left,19),first,false,false,
                    parcel!=null?()->WarCampaignScreen.history(host,parcel):this::wars);
            Rect main=new Rect(x+left+3,y,available-left-3,19);
            if (aim) {
                Component label=f.width(tr("aim"))+5<=main.width()?tr("aim"):WarCampaignScreen.tr("front");
                key(main,label,false,true,()->{
                    host.rememberLocation();
                    if (battle==null) nextWar(host,null);
                    else host.returnToWarFront(battle.id(),battle.target());
                });
            } else {
                key(main,StateLandScreen.tr("short"),false,true,this::bordersEditor);
                tip(main,StateLandScreen.tr("title"));
            }
            Rect help=new Rect(x+available+3,y,helpWidth,19);
            var label=tr(guide?"help.close":"help.open");
            key(help,helpWidth==20?Component.literal("?"):label,guide,false,PoliticalAtlas.this::toggleGuide);
            tip(help,label);
            Rect sound=new Rect(x+w-22,y,22,19);
            boolean enabled=MinimapClient.settings().battleSounds;
            soundHovered=keyboard!=null && sound.contains(mx,my);
            control(g,sound,false,soundHovered,true,false);
            BattleGuide.speaker(g,sound.x()+11,sound.y()+9,enabled);
            if (keyboard!=null) {
                var msg=tr(enabled?"sound.off":"sound.on");
                keyboard.add("politics.sound",msg,msg,sound,PoliticalAtlas.this::toggleSound);
                controls.add(new Control(sound,PoliticalAtlas.this::toggleSound));
                tip(sound,msg);
            }
            y=before;
        }

        void wars() {
            var view=borders.front().view();
            UUID enemy=battle==null || view==null?null:battle.involves(view.own())?battle.other(view.own()):battle.b();
            host.openAtlasTool(new WarScreen(host,enemy));
        }

        void bordersEditor() { host.openAtlasTool(new StateLandScreen(host,map,borders)); }
        Component ui(String key,Object... values) { return tr("ui."+key,values); }
        Rect slot(int i,int n,int h) {
            int left=x+i*(w+3)/n,right=x+(i+1)*(w+3)/n-3;
            return new Rect(left,y,right-left,h);
        }
        boolean visible(int h) { return clip==null || y<clip.bottom() && y+h>clip.y(); }
        boolean hot(Rect r) { return keyboard!=null && r.contains(mx,my) && (clip==null || clip.contains(mx,my)); }
        void tip(Rect r,Component label) { if (hot(r)) host.politicalTooltip(label,true); }
        void key(Rect r,Component text,boolean selected,boolean primary,Runnable action) {
            button(g,f,keyboard,r,text,mx,my,selected,primary,action);
            if (hot(r) && f.width(text)>r.width()-5) host.politicalTooltip(text,true);
        }
        void pair(Component a,Runnable one,Component b,Runnable two) {
            key(slot(0,2,18),a,false,false,one);
            key(slot(1,2,18),b,false,false,two);
            y+=21;
        }
        void action(Component text,Runnable run) {
            key(slot(0,1,18),text,false,false,run);
            y+=21;
        }
        void row(Component text,int color) {
            if (visible(12)) {
                line(g,f,text,x,y+2,w,color);
                if(f.width(text)>w) tip(slot(0,1,12),text);
            }
            y+=12;
        }
        void wrap(Component text,int color) {
            for (var split:f.split(text,w)) {
                if (visible(11)) g.drawString(f,split,x,y+1,color,false);
                y+=11;
            }
            y+=2;
        }
        void rule() { y+=2; g.fill(x,y,x+w,y+1,EDGE); y+=5; }
        void bar(int value,int total,int color) {
            int fill=(int)Math.clamp((long)value*w/Math.max(1,total),0L,(long)w);
            g.fill(x,y+1,x+w,y+4,EDGE);
            if (fill>0) g.fill(x,y+1,x+fill,y+4,color);
            y+=8;
        }
        void zooms() {
            int tier=map.zoom()<=PoliticalTerritories.OVERVIEW?0:map.zoom()<PoliticalTerritories.PARCELS?1:2;
            for (int i=0;i<3;i++) {
                int j=i;
                key(slot(i,4,17),tr("zoom."+i),tier==i,false,()->{
                    host.rememberLocation();
                    var p=pinned;
                    map.restoreView(p==null?map.centerX():p.centerX(),p==null?map.centerZ():p.centerZ(),ZOOMS[j]);
                });
            }
            key(slot(3,4,17),tr("archive.open"),false,true,()->{
                host.rememberLocation();
                guide=focus=false;
                BattleSound.stop();
                archive.open(map,pinned);
            });
            y+=21;
        }

        void overview() {
            zooms();
            Country country=country(inspected!=null?inspected:owner(pinned));
            if (country!=null) {
                countryCard(country);
                rule();
            } else {
                row(tr("overview",countries.size(),cityCount),ACCENT);
                if (hovered!=null || pinned!=null) {
                    var detail=detail();
                    row(detail.title(),CREAM);
                    row(detail.owner(),TEXT);
                    if (detail.control()!=null) row(detail.control(),CREAM);
                } else wrap(ui("select"),MUTED);
            }
            var own=borders.own();
            boolean editing=own!=null && directory.canEdit() && borders.front().mine()==null;
            var label=editing?tr("mark"):StateLandScreen.tr("title");
            key(slot(0,1,19),label,false,true,this::bordersEditor);
            y+=22;
            if (own!=null && country==null) {
                row(ui("usage",own.total(),directory.limit()),CREAM);
                bar(own.total(),directory.limit(),ACCENT);
            }
            rule();
            keys();
        }
        void go(CityPlot plot) {
            host.rememberLocation();
            if (!map.dimensionId().equals(plot.dimension())) {
                host.showStateSeat(plot);
                return;
            }
            map.restoreView(plot.centerX(),plot.centerZ(),ZOOMS[2]);
            pin(plot);
        }
        void countryCard(Country c) {
            wrap(Component.literal(c.name()),ACCENT);
            var related=layers.relation(c.id(),borders);
            boolean fighting=borders.front().live().stream().anyMatch(b->b.involves(c.id()));
            wrap(fighting?ui("fighting",related):related,fighting?ALERT:CREAM);
            var seat=c.capital();
            if (seat!=null) wrap(ui("capital",seat.name()),TEXT);
            row(ui("towns",c.towns().size(),c.estates()),TEXT);
            row(ui("usage",c.state().total(),directory.limit()),TEXT);
            bar(c.state().total(),directory.limit(),ACCENT);
            pair(ui("fit"),()->{
                host.rememberLocation();
                c.fit(map);
            },ui("seat"),seat==null || seat.plot()==null?null:()->go(seat.plot()));
            action(ui("diplomacy"),()->AllianceScreen.openAlliance(host,c.id()));
            if (!c.towns().isEmpty()) {
                row(tr("zoom.1"),ACCENT);
                for (var town:c.towns()) action(Component.literal(town.name()),()->go(town.plot()));
            }
        }
        void index() {
            input=slot(0,1,18);
            key(input,query.isEmpty() && !typing?ui("find"):Component.literal(query+(typing?"_":"")),typing,false,()->typing=true);
            y+=21;
            key(slot(0,2,18),ui("sort."+sort),false,false,()->{sort=(sort+1)%4;rankingDirty=true;scroll=0;});
            key(slot(1,2,18),ui("stars"),stars,false,()->{stars=!stars;scroll=0;});
            y+=22;
            long now=net.minecraft.Util.getMillis();
            if (rankingDirty || now>=refreshRank) {
                refreshRank=now+1200;
                rankingDirty=false;
                var pos=PoliticalDirectory.player(map.dimensionId());
                distances.clear();
                var list=new ArrayList<>(countries);
                for (var c:list) distances.put(c.id(),c.distance(pos));
                if (sort==1) list.sort(Comparator.comparingInt((Country c)->c.state().total()).reversed());
                if (sort==2) list.sort(Comparator.comparingInt(c->distances.get(c.id())));
                if (sort==3) list.sort(Comparator.comparing(c->layers.relation(c.id(),borders).getString()));
                ranked=List.copyOf(list);
            }
            var filter=query.strip().toLowerCase(Locale.ROOT);
            int count=0;
            for (var c:ranked) {
                if (!filter.isEmpty() && !c.name().toLowerCase(Locale.ROOT).contains(filter)) continue;
                boolean starred=host.atlasStarred(c.key());
                if (stars && !starred) continue;
                count++;
                if (visible(46)) {
                    Rect name=new Rect(x,y,w-23,17);
                    key(name,Component.literal(c.name()),false,false,()->{
                        host.rememberLocation();
                        locate(c.id());
                    });
                    key(new Rect(x+w-20,y,20,17),Component.literal(starred?"★":"☆"),starred,false,()->host.atlasStar(c.key()));
                    int dist=distances.get(c.id());
                    boolean war=borders.front().live().stream().anyMatch(b->b.involves(c.id()));
                    var info=layers.relation(c.id(),borders);
                    if (war) info=ui("fighting",info);
                    g.fill(x+1,y+20,x+9,y+28,0xff000000|layers.ink(c.id(),c.state().color(),borders));
                    line(g,f,info,x+13,y+20,w-13,war?ALERT:TEXT);
                    tip(new Rect(x,y+18,w,11),info);
                    var stats=ui("towns",c.towns().size(),c.estates());
                    if (dist!=Integer.MAX_VALUE) stats=ui("near",stats,dist);
                    line(g,f,stats,x+13,y+31,w-13,MUTED);
                    tip(new Rect(x,y+29,w,12),stats);
                }
                y+=45;
            }
            if (count==0) wrap(ui("empty"),MUTED);
        }

        BlockPos point(CityPlot plot) {
            var player=Minecraft.getInstance().player;
            return new BlockPos(plot.centerX(),player==null?64:player.getBlockY(),plot.centerZ());
        }
        void territory() {
            var p=pinned==null?hovered:pinned;
            var info=detail();
            if (p==null) {
                wrap(ui("select"),CREAM);
                zooms();
                keys();
                return;
            }
            var estate=territories.estateAt(p);
            var city=estate==null?territories.cityAt(p):CityPublicDirectory.estateCity(estate.cityId());
            var who=owner(p);
            wrap(estate==null && city==null && who!=null?tr("state"):info.title(),ACCENT);
            if (estate!=null && city!=null) wrap(tr("city_name",city.name()),TEXT);
            var cell=borders.front().at(p);
            if (who!=null) {
                wrap(WarFrontPanel.tr("owner",stateName(who)),TEXT);
                UUID controller=cell==null?who:cell.controller();
                wrap(WarFrontPanel.tr("control",stateName(controller)),who.equals(controller)?CREAM:ALERT);
                if (!who.equals(controller)) wrap(ui("occupied"),ALERT);
            } else if (city!=null) wrap(tr("independent"),CREAM);
            if (cell!=null && battle!=null && battle.involves(who)) {
                if (battle.dominance()!=null && layers.front) wrap(info.owner(),ACCENT);
                var view=borders.front().view();
                // READY has no fixed attacker. WarBook chooses from either side on first entry.
                String key=!battle.involves(view.own())?"watch":
                        p.equals(battle.target())?"targetHere":
                        battle.target()!=null?"busy":
                        view.own().equals(cell.controller())?"ours":
                        battle.dominance()!=null && view.own().equals(battle.dominance().issuer())?"other":
                        !cell.eligible()?"ineligible":
                        !borders.front().candidates(battle).contains(p)?"border":
                        battle.phase()!=WarView.Phase.READY?"wait":"eligible";
                boolean candidate=key.equals("eligible") || key.equals("wait") && battle.phase()==WarView.Phase.PREPARE;
                wrap(ui(key),candidate?WarFeedback.MINT:MUTED);
                if(candidate){
                    if(p.neighbours().stream().map(n->borders.front().at(n))
                            .noneMatch(n->n!=null && view.own().equals(n.controller())))wrap(WarFeedback.tr("island"),CREAM);
                    var future=WarFeedback.forecast(battle.dominance(),cell,view.own());
                    if(!future.getString().isBlank())wrap(future,ACCENT);
                }
                wrap(WarFeedback.tr("land."+cell.kind().name().toLowerCase(java.util.Locale.ROOT)),TEXT);
            }
            row(WarFrontPanel.tr("coords",p.centerX(),p.centerZ()),CREAM);
            if (pinned==null) {wrap(ui("select"),MUTED);return;}
            var pos=point(p);
            pair(ui("copy"),()->host.copyPoint(pos),ui("mark"),()->host.markAt(pos));
            pair(ui("route"),()->host.routeTo(pos),ui("country"),country(who)==null?null:()->{
                inspected=who;
                show(Page.OVERVIEW);
            });
            zooms();
            action(StateLandScreen.tr("title"),this::bordersEditor);
            wrap(tr("unpin"),MUTED);
        }

        void filtersPanel() {
            int preset=layers.preset();
            key(slot(0,1,17),ui("legend"),legendOpen,false,()->{
                legendOpen=!legendOpen;
                scroll=0;
            });
            y+=20;
            if (legendOpen) {
                keys();
                rule();
            }
            row(ui("set",ui("preset."+preset)),ACCENT);
            for (int i=0;i<4;i++) {
                int index=i;
                key(slot(i%2,2,18),ui("preset."+i),i==preset,false,()->{
                    layers.preset(index);
                    if (!layers.front) BattleSound.stop();
                });
                if (i%2==1) y+=21;
            }
            key(slot(0,1,18),ui("opacity",layers.opacity),false,false,
                    ()->layers.opacity=layers.opacity<=25?100:layers.opacity-25);
            y+=22;
            for (int i=0;i<LAYER_COUNT;i++) {
                int option=i;
                var text=layerLabel(i);
                Rect r=slot(0,1,17);
                boolean on=layer(i);
                key(r,text,on,false,()->toggle(option));
                if (visible(17) && f.width(text)+28<w) {
                    int color=on?ACCENT:MUTED;
                    g.renderOutline(x+5,y+5,7,7,color);
                    if(on) g.fill(x+7,y+7,x+10,y+10,color);
                }
                y+=19;
            }
            action(ui("reset"),()->restore(-1));
        }
        void keys() {
            if (active!=Page.LAYERS) row(ui("legend"),ACCENT);
            if (layers.diplomacy) {
                int[] hues={0x578eda,0x5ac572,0xe56451,0xe2bb5b,0x98989b};
                String[] ids={"own","partner","enemy","neutral","independent"};
                for (int i=0;i<ids.length;i++) {
                    var text=Component.translatable("gui.createcityexpansioncore.atlas.relation."+ids[i]);
                    g.fill(x,y,x+12,y+9,0xff000000|hues[i]);
                    line(g,f,text,x+20,y,w-20,TEXT);
                    tip(slot(0,1,12),text);
                    y+=13;
                }
            }
            for (int i=0;i<6;i++) {
                legend(g,f,x,y,w,i,w<148);
                y+=13;
            }
        }

        void battlePanel() {
            if (battle==null) {
                wrap(ui("peace"),CREAM);
                action(tr("wars"),this::wars);
                zooms();
                keys();
                return;
            }
            var b=battle;
            var view=borders.front().view();
            boolean participant=b.involves(view.own());
            boolean disputed=b.defenders()>0 && b.phase()==WarView.Phase.ATTACK;
            var phase=disputed?WarFrontPanel.tr("contested"):WarScreen.phase(b);
            if (b.phase()==WarView.Phase.PAUSED && !WarPresentation.rally(b))
                phase=WarScreen.waiting(view,b,WarClient.now());
            String clock=WarPresentation.rally(b)?WarPresentation.clock(b.battleEnds(),WarClient.now()):
                    b.phase()==WarView.Phase.PREPARE?WarPresentation.clock(b.deadline(),WarClient.now()):
                    b.target()==null?"":WarFrontGeometry.held(b.heldMillis())+" / 3:00";
            int end=x+w-f.width(clock);
            if (f.width(phase)>end-x-4) {wrap(phase,ALERT);phase=Component.empty();}
            line(g,f,phase,x,y,end-x-3,disputed?ALERT:ACCENT);
            g.drawString(f,clock,end,y,CREAM,false);
            y+=10;
            if (b.target()!=null) {
                boolean stopped=b.phase()!=WarView.Phase.ATTACK || b.field().waiting();
                int seconds=(int)(b.heldMillis()/1000);
                if(stopped)bar(WarFrontGeometry.filled(b.heldMillis(),w),w,MUTED);
                else {
                    WarFeedback.bar(g,x,y+4,w,seconds,disputed,!disputed && seconds>=165 && seconds<180,
                            com.example.examplemod.client.WarHud.transitionAge());
                    y+=13;
                }
                var aim=b.target();
                var mark=WarFrontOverlay.anchor(b);
                var dest=mark==null?point(aim):mark;
                boolean canRoute=aim.dimension().equals(map.dimensionId()) && PoliticalDirectory.player(aim.dimension())!=null;
                pair(ui("route"),canRoute?()->host.routeTo(dest):null,ui("copy"),()->host.copyPoint(dest));
                var attack=tr("attack_count",WarIntelClient.forces(view,b,true));
                var defense=tr("defend_count",WarIntelClient.forces(view,b,false));
                int second=x+f.width(attack)+18;
                g.fill(x,y+2,x+4,y+10,borders.front().color(b.turn()));
                line(g,f,attack,x+8,y+2,w-8,CREAM);
                g.fill(second,y+2,second+4,y+10,borders.front().color(b.other(b.turn())));
                line(g,f,defense,second+8,y+2,x+w-second-8,CREAM);
                y+=15;
                if(participant && b.phase()==WarView.Phase.ATTACK) {
                    var intel=WarIntelClient.get(view,b);
                    int top=y;
                    wrap(WarIntelClient.line(intel),intel.seen() && intel.age()<com.example.examplemod.city.WarIntel.FRESH?ACCENT:CREAM);
                    if(intel.cannon()>=0)row(WarIntelClient.tr("gun",WarIntelClient.where(intel.cannon()),intel.cannonAge()),ALERT);
                    if(intel.wall()>=0)row(WarIntelClient.tr("wall",WarIntelClient.where(intel.wall()),intel.wallAge()),CREAM);
                    tip(new Rect(x,top,w,y-top),WarIntelClient.detail(intel));
                }else if(!participant)row(WarIntelClient.tr("observer"),MUTED);
            }
            for (int i=0;i<2;i++) {
                UUID side=i==0?b.a():b.b();
                String count=Integer.toString(i==0?b.controlledA():b.controlledB());
                boolean ours=side.equals(view.own());
                int ink=borders.front().color(side);
                g.fill(x,y+1,x+4,y+10,ink);
                var label=ours?tr("our_country",stateName(side)):Component.literal(stateName(side));
                int span=w-13-f.width(count);
                line(g,f,label,x+8,y+1,span,ours?ACCENT:TEXT);
                g.drawString(f,count,x+w-f.width(count),y+1,CREAM,false);
                tip(slot(0,1,12),ui("control",label,count));
                y+=12;
            }
            if (b.dominance()!=null) {
                var d=b.dominance();
                boolean danger=d.active() && participant && !view.own().equals(d.issuer());
                var label=WarScreen.dominanceText(b,view.own());
                tip(slot(0,1,12),ui("power"));
                wrap(label,danger?ALERT:ACCENT);
                if (d.active()) {
                    bar((int)d.elapsed(),(int)com.example.examplemod.city.WarDominance.DURATION,danger?ALERT:ACCENT);
                    wrap(WarFeedback.tr("paths",WarFeedback.routes(d,d.issuer())),CREAM);
                }
            }
            if (b.target()!=null) {
                var target=b.target();
                var player=PoliticalDirectory.player(target.dimension());
                var pos=WarFrontOverlay.anchor(b);
                var entry=pos==null?point(target):pos;
                var label=ui("target",WarScreen.world(target.dimension()));
                if (player!=null) label=ui("near",label,Math.round(Math.hypot((double)player.getX()-entry.getX(),
                        (double)player.getZ()-entry.getZ())));
                wrap(label,player==null?ALERT:CREAM);
                row(WarFrontPanel.tr("coords",entry.getX(),entry.getZ()),TEXT);
                if (player==null) wrap(ui("remote"),ALERT);
            }
            if (borders.front().live().size()>1) action(ui("next"),()->{
                host.rememberLocation();nextWar(host,b);
            });
            if (!layers.front) action(ui("enable"),()->toggle(1));
            if (pinned!=null) action(tr("wars"),this::wars);
            if (participant && b.target()==null) row(WarFrontPanel.tr("available",borders.front().candidates(b).size()),ACCENT);
            if (!MinimapClient.settings().contextHints || !layers.front)
                wrap(tr("tip."+BattleGuide.hint(borders.front(),b)),CREAM);
            zooms();
            if (b.dominance()!=null) {
                rule();
                var d=b.dominance();
                UUID side=participant?view.own():b.a();
                row(WarScreen.tr("power.cells",d.enemy(side).lost(),com.example.examplemod.city.WarDominance.MIN_CELLS),ACCENT);
                row(ui("left",Math.max(0,d.enemy(side).threshold()-d.lead(side))),TEXT);
                tip(new Rect(x,y-24,w,24),ui("power"));
            }
            int count=0;
            for (var event:b.log()) {
                var p=event.plot();
                if (p==null || !"CAPTURE".equals(event.kind())) continue;
                if (count++==0) { rule();row(ui("recent"),ACCENT); }
                wrap(ui("event",stateName(event.state()),WarScreen.world(p.dimension()),p.centerX(),p.centerZ()),TEXT);
                if (count==3) break;
            }
            rule();
            keys();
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
