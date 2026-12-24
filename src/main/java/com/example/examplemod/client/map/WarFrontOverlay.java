package com.example.examplemod.client.map;
import com.example.examplemod.client.WarIntelClient;

import com.example.examplemod.city.CityColors;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarView.Battle;
import com.example.examplemod.city.WarView.Cell;
import com.example.examplemod.city.WarView.Phase;
import com.example.examplemod.client.WarClient;
import com.example.examplemod.client.WarHud;
import net.minecraft.core.BlockPos;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Military control is independent from property. The server supplies both identities for each plot. */
public final class WarFrontOverlay {
    private static final int PAPER=0xffffe7ae, INK=0xec171612, EMBER=0xffef7856;
    private WarView view;
    private long nextRetry;
    private record Frame(List<Cell> cells,WarFrontGeometry shape) {}
    private final Map<UUID,Frame> fronts=new HashMap<>();
    private final Map<CityPlot,Cell> occupations=new HashMap<>();
    private final Map<UUID,Integer> palette=new HashMap<>();
    private List<Battle> live=List.of();

    public static boolean active(Battle b) {
        return b!=null && b.phase()!=Phase.OFFER && b.phase()!=Phase.FINISHED;
    }

    /** Personal signals contain the exact entry floor. Never attach a stale anchor to a different war. */
    public static BlockPos anchor(Battle battle) {
        var signal=WarHud.current();
        return signal!=null && battle!=null && battle.id().equals(signal.war()) && battle.target()!=null
                && battle.target().equals(signal.target()) ? signal.anchor() : null;
    }

    /** Do not poll the large polygon snapshot on the war ticker. Only refetch when ownership changes. */
    void sync(ResourceLocation dimension, StateLandLayer layer) {
        WarClient.watch(dimension);
        var latest=WarClient.view();
        if (latest!=null && !dimension.equals(latest.dimension())) latest=null;
        var snapshot=layer.snapshot();
        if (latest!=null && snapshot!=null && latest.landRevision()>snapshot.revision()
                && !layer.pending() && Util.getMillis()>=nextRetry) {
            nextRetry=Util.getMillis()+1_500;
            layer.refresh();
        }
        if (latest==view) return;
        if (latest==null || view==null || !view.dimension().equals(dimension)) {
            fronts.clear();
            occupations.clear();
        }
        if (latest!=null && (view==null || !view.dimension().equals(dimension)
                || !latest.occupations().equals(view.occupations()))) {
            occupations.clear();
            for (var c:latest.occupations()) if (dimension.equals(c.plot().dimension()))
                occupations.put(c.plot(),c);
        }
        view=latest;
        palette.clear();
        live=view==null ? List.of() : view.battles().stream().filter(WarFrontOverlay::active).toList();
        fronts.keySet().removeIf(id->live.stream().noneMatch(b->b.id().equals(id)));
        // A capture or a liberation can move the front with no land revision change.
        // Conversely, a clock update alone must not rebuild every cell in the world.
        for (var b:live) {
            palette.put(b.a(),WarPalette.color(view,b,b.a()));
            palette.put(b.b(),WarPalette.color(view,b,b.b()));
            Frame cached=fronts.get(b.id());
            if (cached==null || !cached.cells().equals(b.cells())) {
                var shape=WarFrontGeometry.between(dimension,b.a(),b.b(),b.cells());
                fronts.put(b.id(),new Frame(b.cells(),shape));
            }
        }
    }

    private WarFrontGeometry shape(Battle battle) {
        var frame=fronts.get(battle.id());
        return frame==null ? WarFrontGeometry.EMPTY : frame.shape();
    }

    public Cell at(CityPlot plot) {
        if (plot==null || view==null || !view.dimension().equals(plot.dimension())) return null;
        for (var b:live) {
            var cell=shape(b).cells().get(plot);
            if (cell!=null) return cell;
        }
        return occupations.get(plot);
    }

    public WarView view() { return view; }
    public List<Battle> live() { return live; }
    public boolean synced() { return view!=null; }
    public Battle mine() {
        var b=view==null ? null : view.mine();
        return active(b) ? b : null;
    }
    public Set<CityPlot> candidates(Battle b) {
        if (b==null || !synced() || !b.involves(view.own())) return Set.of();
        if (b.dominance()!=null && view.own().equals(b.dominance().issuer())) return Set.of();
        var shape=shape(b);
        return b.a().equals(view.own()) ? shape.second() : shape.first();
    }
    public Set<CityPlot> contact(Battle b) {
        var shape=shape(b);
        if (!shape.first().isEmpty()) return shape.first();
        return shape.second().isEmpty()?shape.cells().keySet():shape.second();
    }
    public int color(UUID id) {
        var ink=palette.get(id);
        return ink==null ? WarPalette.color(view,null,id) : ink;
    }

    public int countryInk(UUID country,int normal) {
        var ink=palette.get(country);
        return ink==null?normal:ink&0xffffff;
    }

    void paint(GuiGraphics g, CityMapPanel map,boolean editor) {
        paint(g,map,editor,null);
    }

    /** Political colours already represent legal ownership. Only occupation changes the fill. */
    public void paintPolitical(GuiGraphics g, CityMapPanel map) {
        paintPolitical(g,map,new PoliticalLayers());
    }

    public void paintPolitical(GuiGraphics g, CityMapPanel map, PoliticalLayers layers) {
        if (layers.front || layers.occupation || layers.candidates) paint(g,map,true,layers);
    }

    private void paint(GuiGraphics g, CityMapPanel map,boolean editor, PoliticalLayers layers) {
        if (view==null || !view.dimension().equals(map.dimensionId())) return;
        boolean political=layers!=null;
        long now=WarClient.now();
        boolean motion=!map.reducedMotion();
        int shift=motion ? (int)((now/125)%8) : 0;
        if (!political || layers.occupation) for (var c:occupations.values()) control(g,map,c,false);
        for (var b:live) {
            var shape=shape(b);
            boolean paused=b.phase()==Phase.PAUSED || b.field().waiting();
            if (!political || layers.occupation) for (var c:shape.cells().values())
                if (!political || !c.owner().equals(c.controller())) control(g,map,c,true);
            if ((!political || layers.candidates) && (b.phase()==Phase.READY || b.phase()==Phase.PREPARE && editor)) {
                for (var plot:candidates(b)) eligible(g,map,plot);
            }
            if (!political || layers.front)
                for (var edge:shape.edges()) front(g,map,edge,paused?0xffafa89b:EMBER,paused ? 0 : shift);
        }
        if (!editor) markers(g,map);
    }

    /** In the atlas tool render above player icons so the crowd cannot cover the timer. */
    public void markers(GuiGraphics g,CityMapPanel map) {
        markers(g,map,null);
    }

    public void markers(GuiGraphics g,CityMapPanel map, PoliticalLayers layers) {
        if (layers!=null && !layers.front) return;
        if (view==null || !view.dimension().equals(map.dimensionId())) return;
        long now=WarClient.now();
        boolean motion=!map.reducedMotion() && now-view.updated()<BattleTimeline.STALE;
        for (var b:view.battles()) {
            for (var event:b.log()) {
                if (now-event.time()>10_000) break;
                if (event.plot()==null || !map.dimensionId().equals(event.plot().dimension())) continue;
                if (!event.kind().equals("CAPTURE")) continue;
                flash(g,map,event.plot(),color(event.state()),motion?now-event.time():-1);
                break;
            }
        }
        for (var b:live) {
            var plot=b.target();
            var d=b.dominance();
            if(d!=null && (layers==null || layers.capitals) && map.zoom()*CityPlot.PLOT_SIZE>=12) {
                for(var side:List.of(d.first(),d.second())) for(var seat:side.centers()) {
                    if(seat.equals(plot) || !map.dimensionId().equals(seat.dimension())) continue;
                    boolean capital=seat.equals(side.capital());
                    if(!capital && map.zoom()*CityPlot.PLOT_SIZE<20) continue;
                    int x=map.worldToScreenX(seat.centerX()),y=map.worldToScreenY(seat.centerZ());
                    if(x<map.viewportLeft() || x>=map.viewportRight() || y<map.viewportTop() || y>=map.viewportBottom()) continue;
                    // Wartime seats stay in place even after the civilian government moves.
                    int ink=capital?0xffffcc65:PAPER;
                    g.fill(x-5,y-5,x+6,y+5,0xeb211912);
                    g.fill(x-4,y,x+5,y+3,ink);
                    g.fill(x-4,y-2,x-2,y,ink);
                    g.fill(x+3,y-2,x+5,y,ink);
                    g.fill(x-1,y-(capital?4:2),x+2,y,ink);
                    if(!capital) g.fill(x,y+1,x+1,y+3,0xff211912);
                }
            }
            if (plot!=null && map.dimensionId().equals(plot.dimension())) {
                if (layers!=null && b.involves(view.own())) pointToFront(g,map,plot);
                target(g,map,b,now,motion);
            }
        }
    }

    /** Clip the ray from the viewport centre to the active battle to a small inset. */
    private static void pointToFront(GuiGraphics g, CityMapPanel map, CityPlot plot) {
        double x=map.worldToScreenXExact(plot.centerX()), y=map.worldToScreenZExact(plot.centerZ());
        double cx=(map.viewportLeft()+map.viewportRight())*.5, cy=(map.viewportTop()+map.viewportBottom())*.5;
        double w=cx-map.viewportLeft(), h=cy-map.viewportTop(), dx=x-cx, dy=y-cy;
        double r=map.zoom()*CityPlot.PLOT_SIZE/2;
        if (w<18 || h<18 || (Math.abs(dx)<w+r && Math.abs(dy)<h+r)) return;
        double scale=1/Math.max(Math.abs(dx)/(w-11),Math.abs(dy)/(h-11));
        int ax=(int)Math.round(cx+dx*scale), ay=(int)Math.round(cy+dy*scale);
        g.fill(ax-8,ay-8,ax+9,ay+9,INK);
        g.renderOutline(ax-8,ay-8,17,17,EMBER);
        double len=Math.hypot(dx,dy);
        for (int i=0;i<7;i++) {
            for (int side=-1;side<=1;side+=2) {
                int px=ax+(int)Math.round(((4-i)*dx-side*i*dy)/len);
                int py=ay+(int)Math.round(((4-i)*dy+side*i*dx)/len);
                g.fill(px-1,py-1,px+1,py+1,PAPER);
            }
        }
    }

    private static void front(GuiGraphics g, CityMapPanel map, WarFrontGeometry.Edge edge, int color, int shift) {
        boolean v=edge.vertical();
        int line=v?map.worldToScreenX(edge.fixed()):map.worldToScreenY(edge.fixed());
        int end=edge.start()+CityPlot.PLOT_SIZE;
        int from=v?map.worldToScreenY(edge.start()):map.worldToScreenX(edge.start());
        int to=v?map.worldToScreenY(end):map.worldToScreenX(end);
        if (line<(v?map.viewportLeft():map.viewportTop()) || line>=(v?map.viewportRight():map.viewportBottom())) return;
        from=Math.max(from,v?map.viewportTop():map.viewportLeft());
        to=Math.min(to,v?map.viewportBottom():map.viewportRight());
        if (from>=to) return;
        if (v) {
            g.fill(line-2,from,line+2,to,INK);
            g.fill(line-1,from,line+1,to,color);
        } else {
            g.fill(from,line-2,to,line+2,INK);
            g.fill(from,line-1,to,line+1,color);
        }
        if (map.zoom()<.135) return;
        for (int i=from-Math.floorMod(from+shift,8);i<to;i+=8) {
            int a=Math.max(i,from), b=Math.min(i+3,to);
            if (a>=b) continue;
            if (v) g.fill(line-1,a,line+1,b,PAPER);
            else g.fill(a,line-1,b,line+1,PAPER);
        }
    }

    /** Stripes mark occupation. Horizontal, subdued stripes persist after the live front has closed. */
    private void control(GuiGraphics g,CityMapPanel map,Cell cell,boolean live) {
        CityPlot p=cell.plot();
        int l=map.worldToScreenX(p.minX()),t=map.worldToScreenY(p.minZ());
        int r=map.worldToScreenX(p.maxX()+1),b=map.worldToScreenY(p.maxZ()+1);
        if (l>=r || t>=b || l>=map.viewportRight() || t>=map.viewportBottom()
                || r<=map.viewportLeft() || b<=map.viewportTop()) return;
        int hue=color(cell.controller())&0xffffff;
        boolean occupied=!cell.owner().equals(cell.controller());
        g.fill(l,t,r,b,CityColors.argb(hue,occupied ? live?95:58 : 40));
        if (!occupied || r-l<4 || b-t<4) return;
        int stroke=CityColors.argb(hue,live?196:138);
        if (live) {
            for (int i=l+2;i<r-1;i+=6) g.fill(i,t,i+2,b,stroke);
        } else {
            for (int i=t+2;i<b-1;i+=6) g.fill(l,i,r,i+1,stroke);
        }
        if (r-l<14 || b-t<14) return;
        // The small two-colour pennant keeps the legal owner's colour visible after occupation.
        g.fill(l+2,t+2,l+11,t+9,INK);
        g.fill(l+3,t+3,l+10,t+5,color(cell.owner()));
        g.fill(l+3,t+6,l+10,t+8,color(cell.controller()));
    }

    private static void eligible(GuiGraphics g,CityMapPanel map,CityPlot p) {
        int l=map.worldToScreenX(p.minX()),t=map.worldToScreenY(p.minZ());
        int r=map.worldToScreenX(p.maxX()+1),b=map.worldToScreenY(p.maxZ()+1);
        if (l>=map.viewportRight() || t>=map.viewportBottom() || r<=map.viewportLeft() || b<=map.viewportTop()) return;
        g.fill(l,t,r,b,0x55ffca63);
        if (r-l>=11 && b-t>=11) {
            g.renderOutline(l+2,t+2,r-l-4,b-t-4,0xd3ffdb83);
            int x=(l+r)/2,y=(t+b)/2;
            g.fill(x-1,y-1,x+1,y+1,PAPER);
        }
    }

    private static void flash(GuiGraphics g,CityMapPanel map,CityPlot plot,int color,long age) {
        int x=map.worldToScreenX(plot.centerX()),y=map.worldToScreenY(plot.centerZ());
        int radius=Math.max(4,(int)(map.zoom()*CityPlot.PLOT_SIZE/2));
        if (x+radius<map.viewportLeft() || x-radius>=map.viewportRight()
                || y+radius<map.viewportTop() || y-radius>=map.viewportBottom()) return;
        int ring=radius+(age>=0 && age<2200?(int)(age%1100)/165:0);
        g.fill(x-radius,y-radius,x+radius,y+radius,CityColors.argb(color&0xffffff,104));
        g.renderOutline(x-ring,y-ring,ring*2,ring*2,color);
        if (age>=0 && age<2200 && radius>=8) BattleMapFx.captured(g,x,y,radius,age,color);
        else {
            g.fill(x-3,y-5,x-2,y+5,INK);
            g.fill(x-2,y-5,x+4,y-1,color);
        }
    }

    private void target(GuiGraphics g,CityMapPanel map,Battle b,long now,boolean motion) {
        var p=b.target();
        int x=map.worldToScreenX(p.centerX()),y=map.worldToScreenY(p.centerZ());
        int r=Math.max(6,(int)(map.zoom()*CityPlot.PLOT_SIZE/2));
        if (x+r<map.viewportLeft() || x-r>=map.viewportRight() || y+r<map.viewportTop() || y-r>=map.viewportBottom()) return;
        boolean paused=b.phase()==Phase.PAUSED || b.field().waiting();
        int pulse=motion && !paused ? (int)(2+2*Math.sin(now*.006)) : 0;
        boolean contested=b.defenders()>0;
        int hue=paused ? 0xffc7bcac : contested ? EMBER : color(b.turn());
        g.fill(x-r,y-r,x+r,y+r,CityColors.argb(hue&0xffffff,86+12*pulse));
        var intel=WarIntelClient.get(view,b);
        if(!paused && b.involves(view.own()))WarIntelArt.fog(g,x,y,r,intel);
        g.renderOutline(x-r-1,y-r-1,r*2+2,r*2+2,INK);
        g.renderOutline(x-r,y-r,r*2,r*2,hue);
        if (contested && !paused) g.renderOutline(x-r-3,y-r-3,r*2+6,r*2+6,PAPER);
        if (!paused && b.phase()==Phase.ATTACK && r>=8) {
            // Only draw arrows across edges shared with the attacker's actual territory.
            for (var neighbor:p.neighbours()) {
                var cell=shape(b).cells().get(neighbor);
                if (cell!=null && cell.controller().equals(b.turn()))
                    attackArrow(g,x,y,r,p.plotX()-neighbor.plotX(),p.plotZ()-neighbor.plotZ(),color(b.turn()));
            }
        }
        if (motion && !paused) BattleMapFx.action(g,b,x,y,r,now,hue);
        var point=anchor(b);
        boolean exact=point!=null && r>=10;
        int ax=exact?map.worldToScreenX(point.getX()+.5):x;
        int ay=exact?map.worldToScreenY(point.getZ()+.5):y;
        if (exact && !p.contains(point.getX(),point.getZ())) {
            int west=map.worldToScreenX(point.getX()-8),north=map.worldToScreenY(point.getZ()-8);
            int east=map.worldToScreenX(point.getX()+9),south=map.worldToScreenY(point.getZ()+9);
            g.fill(west,north,east,south,0x88aa702b);
            g.renderOutline(west-1,north-1,east-west+2,south-north+2,INK);
            g.renderOutline(west,north,east-west,south-north,PAPER);
        }
        int arm=Math.min(exact?8:13,r+1)+pulse;
        g.fill(ax-2,ay-2,ax+3,ay+3,INK);
        g.fill(ax-1,ay-1,ax+2,ay+2,PAPER);
        g.fill(ax-arm,ay,ax-3,ay+1,PAPER);
        g.fill(ax+4,ay,ax+arm+1,ay+1,PAPER);
        g.fill(ax,ay-arm,ax+1,ay-3,PAPER);
        g.fill(ax,ay+4,ax+1,ay+arm+1,PAPER);
        if(!paused)WarIntelArt.markers(g,map,p,intel,false,motion);
        if (map.viewportRight()-map.viewportLeft()<84 || map.viewportBottom()-map.viewportTop()<52) return;
        var font=Minecraft.getInstance().font;
        boolean rally=paused && b.battleEnds()>0;
        String elapsed=rally?WarFrontGeometry.held(WarFrontGeometry.seconds(b.battleEnds(),now)*1000L)
                :WarFrontGeometry.held(b.heldMillis());
        String time=paused || contested ? Component.translatable("gui.createcityexpansioncore.war_front."
                +(rally?"rally_badge":paused?"pause_badge":"battle_badge"),elapsed).getString() : elapsed;
        if (!b.field().status().isEmpty()) {
            time=Component.translatable("gui.createcityexpansioncore.war.field."+b.field().status()).getString()
                    +" · "+(b.field().waiting()?WarFrontGeometry.held(1000L*Math.ceilDiv(Math.max(0,b.field().remaining()+view.updated()-now),1000L)):elapsed);
            if(motion && b.field().waiting() && (now/550)%2==0)hue=PAPER;
        }
        String crews=Component.translatable("gui.createcityexpansioncore.war_front.crew_badge",
                WarIntelClient.forces(view,b,true),WarIntelClient.forces(view,b,false)).getString();
        if (font.width(time)+font.width(crews)+15>map.viewportRight()-map.viewportLeft()-3) crews="";
        int w=font.width(time)+font.width(crews)+15;
        if (w>map.viewportRight()-map.viewportLeft()-3) return;
        int lx=Math.clamp(x-w/2,map.viewportLeft()+1,map.viewportRight()-w-1);
        int ly=BattleTimeline.badgeTop(y,r,map.viewportTop(),map.viewportBottom());
        map.labels().reserve(lx-1,ly-1,w+2,16);
        g.fill(lx,ly,lx+w,ly+14,INK);
        g.fill(lx,ly,lx+2,ly+14,hue);
        g.drawString(font,time,lx+5,ly+3,PAPER,false);
        g.drawString(font,crews,lx+w-font.width(crews)-4,ly+3,contested?EMBER:PAPER,false);
        g.fill(lx,ly+12,lx+w,ly+14,0xff766958);
        g.fill(lx,ly+12,lx+WarFrontGeometry.filled(b.heldMillis(),w),ly+14,hue);
    }

    private static void attackArrow(GuiGraphics g,int x,int y,int r,int dx,int dy,int ink) {
        int edgeX=x-r*dx,edgeY=y-r*dy;
        // A short shaft and chevron always point into the contested cell.
        for (int pass=0;pass<2;pass++) {
            int margin=pass==0?2:1;
            int color=pass==0?INK:ink;
            for (int step=-6;step<=4;step++) {
                int px=edgeX+dx*step,py=edgeY+dy*step;
                int wing=step>=0?4-step:0;
                g.fill(px-margin-wing*Math.abs(dy),py-margin-wing*Math.abs(dx),
                        px+margin+1+wing*Math.abs(dy),py+margin+1+wing*Math.abs(dx),color);
            }
        }
    }
}
