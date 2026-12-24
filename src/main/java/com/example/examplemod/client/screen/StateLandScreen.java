package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityColors;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.map.StateLandGeometry;
import com.example.examplemod.client.map.StateLandLayer;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;
import com.example.examplemod.network.StateLandRequestPayload.Action;
import com.example.examplemod.network.StateLandSnapshotPayload.Entry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;

/** Separate atlas tool. Selection never reaches the city's land-purchase or release basket. */
final class StateLandScreen extends Screen {
    private static final int SUCCESS=0xffa5dea8, WARNING=0xffffa38a;
    private final PolishedWorldMapScreen atlas;
    private final CityMapPanel map;
    private final StateLandLayer borders;
    private final WarFrontPanel front;
    private final Map<CityPlot,String> privatePlots = new HashMap<>();
    private final java.util.Set<CityPlot> nationalPrivate = new java.util.HashSet<>();
    private final List<Control> controls = new ArrayList<>();
    private record Control(Rect bounds, Runnable action) {}
    private Rect canvas, legend;
    private int split, firstRow, visibleRows, mx, my;
    private boolean pan;
    private Action mode = Action.CLAIM;
    private CityPlot anchor, end;
    private List<CityPlot> selection = List.of();
    private long revision;
    private UUID selectedState;
    private String issue = "";
    private Component tooltip;

    StateLandScreen(PolishedWorldMapScreen atlas, CityMapPanel map, StateLandLayer borders) {
        super(tr("title"));
        this.atlas=atlas;
        this.map=map;
        this.borders=borders;
        this.front=new WarFrontPanel(this,map,borders.front());
    }

    void inspectWar(UUID war) { front.inspect(war); }
    void showFront(UUID war,CityPlot target) {
        if (!borders.saving()) atlas.returnToWarFront(war,target);
    }
    void openWar() {
        if (!borders.saving()) atlas.openAtlasTool(new WarScreen(atlas));
    }

    static Component tr(String key,Object... values) {
        return Component.translatable("gui.createcityexpansioncore.state_land."+key,values);
    }

    @Override protected void init() {
        var layout=StateLandLayout.at(width,height,editable());
        split=layout.split();
        canvas=layout.map();
        controls.clear();
        borders.editor(true);
        borders.sync(map);
        collectPrivatePlots();
        map.setPrecisionInput(true);
    }

    private void collectPrivatePlots() {
        privatePlots.clear();
        nationalPrivate.clear();
        var ownCities=new java.util.HashSet<UUID>();
        var snapshot=borders.snapshot();
        if (snapshot!=null && snapshot.ownState()!=null)
            for (var area:snapshot.cities()) if (snapshot.ownState().equals(area.stateId())) {
                ownCities.add(area.cityId());
                nationalPrivate.addAll(area.plots());
            }
        for (var peer : map.planningTerritories())
            for (var cell : peer.plots()) privatePlots.put(cell,peer.name());
        for (var city : CityPublicDirectory.estateCities(map.dimensionId()))
            for (var estate : city.estates())
                for (var cell : estate.plots()) {
                    privatePlots.put(cell,estate.name());
                    if (ownCities.contains(city.id()) && cell.dimension().equals(map.dimensionId()))
                        nationalPrivate.add(cell);
                }
    }

    @Override public void tick() {
        borders.sync(map);
        front.tick();
        if (front.open() && (anchor!=null || !selection.isEmpty())) reset();
        if (minecraft.level!=null && minecraft.level.getGameTime()%20==0) collectPrivatePlots();
        if (!selection.isEmpty() && (!editable() || !Objects.equals(selectedState,borders.snapshot().ownState())
                || revision!=borders.snapshot().revision())) {
            reset();
            issue="stale";
        }
    }

    private boolean editable() {
        return !front.open() && borders.snapshot()!=null && borders.snapshot().canEdit() && borders.own()!=null;
    }

    private CityPlot hit(double x,double y) {
        if (!canvas.contains(x,y) || map.placeIconAt(x,y,0)==null) return null;
        return StateLandLayer.plot(map,x,y);
    }

    private void reset() {
        anchor=end=null;
        selection=List.of();
        issue="";
        pan=false;
    }

    private void select(CityPlot target) {
        if (target==null || anchor==null || target.equals(end)) return;
        end=target;
        var skip=new java.util.HashSet<>(nationalPrivate);
        if (mode==Action.CLAIM && borders.own()!=null) skip.addAll(borders.own().plots());
        selection=StateLandGeometry.rectangle(anchor,end,skip);
        issue="";
        if (selection.isEmpty()) {
            long area=(Math.abs((long)anchor.plotX()-end.plotX())+1)*(Math.abs((long)anchor.plotZ()-end.plotZ())+1);
            issue=area<=skip.size() && skip.stream().filter(p->
                    p.plotX()>=Math.min(anchor.plotX(),end.plotX()) && p.plotX()<=Math.max(anchor.plotX(),end.plotX())
                    && p.plotZ()>=Math.min(anchor.plotZ(),end.plotZ()) && p.plotZ()<=Math.max(anchor.plotZ(),end.plotZ())).count()==area
                    ? "included":"limit";
        }
    }

    private String problem() {
        if (!issue.isEmpty()) return issue;
        if (!editable() || selection.isEmpty()) return "";
        if (revision!=borders.snapshot().revision() || !selectedState.equals(borders.snapshot().ownState())) return "stale";
        if (mode==Action.CLAIM && selection.size()+borders.own().total()>borders.snapshot().limit()) return "limit";
        for (var plot : selection) {
            Entry owner=borders.at(plot);
            if (mode==Action.RELEASE) {
                if (owner==null || !owner.id().equals(selectedState)) return "not_owned";
            } else if (owner!=null || privatePlots.containsKey(plot)) return "occupied";
        }
        return "";
    }

    private boolean ready() {
        return !borders.pending() && anchor==null && editable() && !selection.isEmpty() && problem().isEmpty();
    }

    private void confirm() {
        if (ready() && borders.submit(mode,selection,revision)) reset();
    }

    private void setMode(Action next) {
        if (mode!=next) reset();
        mode=next;
        borders.clearResult();
    }

    private void focus(Entry row) {
        var area=borders.bounds(row);
        if (area==null) return;
        double scale=Math.min((double)canvas.width()/(area.right()-area.left()+75),
                (double)canvas.height()/(area.bottom()-area.top()+75));
        map.restoreView((area.left()+area.right())*.5,(area.top()+area.bottom())*.5,scale);
    }

    @Override public boolean mouseClicked(double x,double y,int button) {
        if (button==0) for (var control : List.copyOf(controls)) {
            if (control.bounds.contains(x,y)) {
                control.action.run();
                CommunityFx.sound("map_select");
                return true;
            }
        }
        if (!canvas.contains(x,y)) return true;
        if (button==1 || button==2 || !editable()) { pan=true; return true; }
        if (button!=0 || borders.saving()) return true;
        reset();
        borders.clearResult();
        anchor=hit(x,y);
        if (anchor==null) return true;
        revision=borders.snapshot().revision();
        selectedState=borders.snapshot().ownState();
        select(anchor);
        return true;
    }

    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if (pan) map.restoreView(map.centerX()-dx/map.zoom(),map.centerZ()-dy/map.zoom(),map.zoom());
        else if (button==0 && anchor!=null) select(hit(x,y));
        return true;
    }

    @Override public boolean mouseReleased(double x,double y,int button) {
        pan=false;
        if (button==0 && anchor!=null) {
            select(hit(x,y));
            anchor=null;
        }
        return true;
    }

    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if (legend!=null && legend.contains(x,y) && borders.snapshot()!=null) {
            firstRow=Math.clamp(firstRow+(dy<0?1:-1),0,Math.max(0,borders.snapshot().states().size()-visibleRows));
        } else if (anchor==null && canvas.contains(x,y)) map.mouseScrolled(x,y,dy);
        return true;
    }

    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (key==GLFW.GLFW_KEY_ESCAPE) {
            if (front.spectator()) { front.toggle(); return true; }
            if (!selection.isEmpty() || !issue.isEmpty()) reset();
            else onClose();
            return true;
        }
        if (key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER) { confirm(); return true; }
        return super.keyPressed(key,scan,mods);
    }

    @Override public void onClose() { if (!borders.saving()) atlas.closeAtlasTool(); }
    @Override public void removed() {
        borders.editor(false);
        map.setPrecisionInput(false);
        super.removed();
    }

    void text(GuiGraphics g,Component label,int x,int y,int width,int color) {
        g.drawString(font,fit(font,label,width),x,y,color,false);
        if (font.width(label)>width && mx>=x && mx<x+width && my>=y-1 && my<=y+font.lineHeight) tooltip=label;
    }

    int wrapTip(GuiGraphics g,Component message,Rect rect,int color) {
        var lines=font.split(message,rect.width());
        int visible=Math.min(rect.height()/10,lines.size());
        for (int i=0;i<visible;i++) g.drawString(font,lines.get(i),rect.x(),rect.y()+i*10,color,false);
        if (visible<lines.size() && rect.contains(mx,my)) tooltip=message;
        return visible;
    }

    void action(GuiGraphics g,Rect box,Component label,Icon icon,boolean selected,boolean primary,Runnable run) {
        boolean hover=box.contains(mx,my);
        control(g,box,selected,hover && run!=null,run!=null,primary);
        if (icon!=null) icon.draw(g,box.x()+(box.width()-16)/2,box.y()+(box.height()-16)/2,hover || selected,0);
        else {
            String s=fit(font,label,box.width()-6);
            g.drawString(font,s,box.x()+(box.width()-font.width(s))/2,box.y()+(box.height()-font.lineHeight)/2+1,
                    run==null ? MUTED : primary || selected ? CommunityPalette.PRIMARY_TEXT : TEXT,false);
        }
        if (run!=null) controls.add(new Control(box,run));
        if (hover && (icon!=null || font.width(label)>box.width()-6)) tooltip=label;
    }

    private void drawMap(GuiGraphics g) {
        map.setProjectFocus(false,false);
        map.setVisualOverlay(null);
        map.setChromeAvoidRight(split);
        map.render(g,canvas.x(),canvas.y(),canvas.width(),canvas.height(),-10_000,-10_000);
        CityPlot hovered=hit(mx,my);
        Entry country=borders.at(hovered);
        String city=privatePlots.get(hovered);
        g.enableScissor(canvas.x(),canvas.y(),canvas.right(),canvas.bottom());
        try {
            g.drawManaged(() -> {
                if (map.zoom()*CityPlot.PLOT_SIZE>=10) {
                    var min=StateLandLayer.plot(map,canvas.x(),canvas.y());
                    var max=StateLandLayer.plot(map,canvas.right(),canvas.bottom());
                    for (int x=min.plotX();x<=max.plotX();x++) {
                        int p=map.worldToScreenX((double)x*CityPlot.PLOT_SIZE);
                        g.fill(p,canvas.y(),p+1,canvas.bottom(),0x3cfff0bf);
                    }
                    for (int z=min.plotZ();z<=max.plotZ();z++) {
                        int p=map.worldToScreenY((double)z*CityPlot.PLOT_SIZE);
                        g.fill(canvas.x(),p,canvas.right(),p+1,0x3cfff0bf);
                    }
                }
                if (!borders.hidden() && borders.own()!=null && !front.open())
                    for (var plot:nationalPrivate) mark(g,plot,CityColors.argb(borders.own().color(),115));
                int ink=problem().isEmpty() ? mode==Action.CLAIM ? SUCCESS : ACCENT : WARNING;
                for (var plot : selection) mark(g,plot,ink);
                if (hovered!=null) mark(g,hovered,0xffffefbf);
                borders.front().markers(g,map);
            });
        } finally { g.disableScissor(); }
        Component label=hovered==null ? (front.open()?WarFrontPanel.tr("map"):tr("title"))
                : country!=null ? tr("state",country.name())
                : city!=null ? tr("private",city) : tr("cell",hovered.plotX(),hovered.plotZ());
        int color=country==null ? ACCENT : CityColors.argb(CityColors.lift(country.color(),110),255);
        g.fill(6,7,9,20,color);
        var location=front.hover(g,hovered,canvas,my);
        text(g,location==null?label:location,14,10,split-95,TEXT);
        action(g,new Rect(split-79,3,51,20),WarFrontPanel.tr("desk"),null,front.open(),false,
                borders.saving()?null:this::openWar);
        action(g,new Rect(split-25,3,20,20),tr(borders.hidden()?"show":"hide"),
                Icon.ALLIANCE,!borders.hidden(),false,borders::toggle);
        text(g,front.open() ? WarFrontPanel.tr("controls") : tr(editable() ? "controls" : "navigation"),7,height-16,split-16,MUTED);
    }

    private void mark(GuiGraphics g,CityPlot plot,int ink) {
        int l=map.worldToScreenX(plot.minX()),t=map.worldToScreenY(plot.minZ());
        int r=map.worldToScreenX(plot.maxX()+1),b=map.worldToScreenY(plot.maxZ()+1);
        if (l>=canvas.right() || t>=canvas.bottom() || r<=canvas.x() || b<=canvas.y()) return;
        g.fill(l,t,r,b,CityColors.argb(ink & 0xffffff,75));
        g.renderOutline(l,t,Math.max(1,r-l),Math.max(1,b-t),ink);
    }

    private void drawLegend(GuiGraphics g,int x,int w) {
        var data=borders.snapshot();
        int top=legend.y();
        if (data==null) return;
        var entries=data.states();
        if (height>=250) text(g,tr("legend",entries.size()),x,top-12,w,MUTED);
        visibleRows=legend.height()/19;
        firstRow=Math.clamp(firstRow,0,Math.max(0,entries.size()-visibleRows));
        if (entries.isEmpty() && legend.height()>=13) text(g,tr("empty"),x,top+3,w,MUTED);
        for (int i=0;i<visibleRows && firstRow+i<entries.size();i++) {
            var row=entries.get(i+firstRow);
            int y=top+i*19;
            var rect=new Rect(x,y,w-4,18);
            boolean hover=rect.contains(mx,my), own=row.id().equals(data.ownState());
            if (hover || own) WorldMapChrome.rounded(g,x,y,w-4,18,3,hover ? RAISED : CommunityPalette.SELECTED);
            int swatch=CityColors.argb(row.color(),255);
            g.fill(x+3,y+4,x+13,y+14,swatch);
            g.renderOutline(x+3,y+4,10,10,CityColors.argb(CityColors.lift(row.color(),94),255));
            String count=Integer.toString(row.plots().size());
            int countX=x+w-9-font.width(count);
            text(g,Component.literal(row.name()),x+18,y+5,countX-x-21,own ? ACCENT : TEXT);
            g.drawString(font,count,countX,y+5,MUTED,false);
            if (!row.plots().isEmpty()) controls.add(new Control(rect,()->focus(row)));
            if (hover) tooltip=tr("country",row.name(),row.plots().size(),row.total());
        }
        if (visibleRows>0 && entries.size()>visibleRows) {
            int full=visibleRows*19,thumb=Math.max(5,full*visibleRows/entries.size());
            int y=top+firstRow*(full-thumb)/(entries.size()-visibleRows);
            g.fill(x+w-2,y,x+w,y+thumb,ACCENT);
        }
    }

    private void instructions(GuiGraphics g,int x,int y,int w) {
        String notice=borders.result(), error=problem();
        if (borders.saving()) notice="saving";
        else if (!error.isBlank()) notice=error;
        else if (notice.isEmpty()) notice=borders.snapshot()==null ? "loading" : !editable() ? "observer" :
                selection.isEmpty() ? mode==Action.CLAIM ? "claim_help" : "release_help" : "review";
        int color=switch(notice) {
            case "claimed","released" -> SUCCESS;
            case "loading","saving","observer","claim_help","release_help","review" -> MUTED;
            default -> WARNING;
        };
        Component message=tr(notice);
        var lines=font.split(message,w);
        for (int i=0;i<Math.min(lines.size(),3);i++) g.drawString(font,lines.get(i),x,y+i*10,color,false);
        if (lines.size()>3 && new Rect(x,y,w,30).contains(mx,my)) tooltip=message;
    }

    @Override public void renderBackground(GuiGraphics g,int x,int y,float tick) {}
    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float tick) {
        mx=mouseX;
        my=mouseY;
        tooltip=null;
        controls.clear();
        g.fill(0,0,width,height,INSET);
        drawMap(g);
        AtlasChrome.panel(g,split,2,width-split-3,height-5);
        var layout=StateLandLayout.at(width,height,editable());
        legend=layout.list();
        int x=legend.x(),w=legend.width(),half=(w-3)/2;
        if (front.open()) text(g,WarFrontPanel.tr("title"),x,12,w-46,ACCENT);
        else if (front.others()) {
            action(g,StateLandLayout.front(width,height).publicControl(),WarFrontPanel.tr("watch_button"),null,false,false,
                    borders.saving()?null:front::toggle);
        } else text(g,tr("title"),x,12,w-46,ACCENT);
        action(g,new Rect(x+w-42,6,20,20),tr("refresh"),Icon.REFRESH,false,false,
                borders.pending() ? null : borders::refresh);
        action(g,new Rect(x+w-20,6,20,20),tr("back"),Icon.CLOSE,false,false,borders.saving() ? null : this::onClose);
        if (front.open()) {
            legend=null;
            front.draw(g,x,w);
            if (tooltip!=null) g.renderTooltip(font,tooltip,mx,my);
            return;
        }
        var own=borders.own();
        if (own!=null) {
            String progress=own.total()+" / "+borders.snapshot().limit();
            int px=x+w-font.width(progress);
            text(g,Component.literal(own.name()),x,30,px-x-4,TEXT);
            g.drawString(font,progress,px,30,ACCENT,false);
            if (!layout.compact()) {
                g.fill(x,42,x+w,45,INSET);
                g.fill(x,42,x+own.total()*w/borders.snapshot().limit(),45,ACCENT);
            }
        } else text(g,tr("independent"),x,31,w,MUTED);
        if (!layout.compact()) {
            var wars=borders.front().view();
            boolean occupied=wars!=null && !wars.occupations().isEmpty();
            text(g,WarFrontPanel.tr(occupied?"rights":"markers"),x,52,w,occupied?ACCENT:TEXT);
        }
        int divider=layout.compact() ? 40 : 65;
        g.fill(x,divider,x+w,divider+1,EDGE);
        int y=layout.actionsTop();
        drawLegend(g,x,w);
        if (editable()) {
            action(g,new Rect(x,y,half,20),tr("claim"),null,mode==Action.CLAIM,false,
                    borders.saving() ? null : ()->setMode(Action.CLAIM));
            action(g,new Rect(x+half+3,y,w-half-3,20),tr("release"),null,mode==Action.RELEASE,false,
                    borders.saving() ? null : ()->setMode(Action.RELEASE));
            y+=24;
            int total=own.total()+(mode==Action.CLAIM?1:-1)*selection.size();
            text(g,tr("selected",selection.size(),total),x,height-50,w,problem().isEmpty() ? ACCENT : WARNING);
            action(g,layout.apply(),tr(mode==Action.CLAIM?"submit":"remove",selection.size()),
                    null,false,true,ready() ? this::confirm : null);
            action(g,new Rect(x+w-22,height-34,22,23),tr("clear"),Icon.CLOSE,false,false,
                    selection.isEmpty() && issue.isEmpty() ? null : this::reset);
        } else {
            action(g,layout.apply(),tr("back"),null,false,false,borders.saving() ? null : this::onClose);
        }
        instructions(g,x,y,w);
        if (tooltip!=null) g.renderTooltip(font,tooltip,mx,my);
    }
}
