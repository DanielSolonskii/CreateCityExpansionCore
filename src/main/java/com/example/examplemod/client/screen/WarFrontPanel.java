package com.example.examplemod.client.screen;
import com.example.examplemod.client.WarIntelClient;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.WarView.Battle;
import com.example.examplemod.city.WarView.Cell;
import com.example.examplemod.city.WarView.Phase;
import com.example.examplemod.client.WarClient;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.map.WarFrontGeometry;
import com.example.examplemod.client.map.WarFrontOverlay;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.Comparator;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.example.examplemod.client.screen.CommunityStyle.*;

/** Inspection is local. Only players occupying a cell on the server can start or advance a capture. */
final class WarFrontPanel {
    private static final int ALERT=0xffff9a77, READY=0xffafe1b0;
    private final StateLandScreen host;
    private final CityMapPanel map;
    private final WarFrontOverlay front;
    private UUID inspect, lastWar;
    private CityPlot lastTarget;
    private boolean focusNext;

    WarFrontPanel(StateLandScreen host,CityMapPanel map,WarFrontOverlay front) {
        this.host=host;
        this.map=map;
        this.front=front;
    }

    static Component tr(String key,Object... values) {
        return Component.translatable("gui.createcityexpansioncore.war_front."+key,values);
    }
    void inspect(UUID battle) {
        inspect=battle;
        focusNext=true;
    }

    private Battle current() {
        var mine=front.mine();
        if (mine!=null) return mine;
        if (inspect!=null) for (var b:front.live()) if (inspect.equals(b.id())) return b;
        return null;
    }
    boolean open() { return current()!=null; }
    boolean others() { return !front.live().isEmpty(); }
    void toggle() {
        if (open()) inspect=null;
        else if (others()) inspect(front.live().getFirst().id());
    }
    boolean spectator() { return open() && front.mine()==null; }

    void tick() {
        Battle b=current();
        if (b==null) {
            lastWar=null;
            lastTarget=null;
            return;
        }
        if (!b.id().equals(lastWar)) {
            lastWar=b.id();
            lastTarget=null;
            focusNext=true;
        }
        if (!Objects.equals(b.target(),lastTarget)) {
            lastTarget=b.target();
            if (lastTarget!=null && lastTarget.dimension().equals(map.dimensionId())) focusNext=true;
        }
        if (focusNext && front.synced()) {
            CityPlot cell=focusCell(b);
            if (cell!=null) {
                focus(cell);
                focusNext=false;
            }
        }
    }

    private CityPlot focusCell(Battle b) {
        if (b.target()!=null) return b.target().dimension().equals(map.dimensionId())?b.target():null;
        var cells=front.candidates(b);
        if (cells.isEmpty()) cells=front.contact(b);
        return cells.stream().min(Comparator.comparingDouble(p->Math.hypot(
                p.centerX()-map.centerX(),p.centerZ()-map.centerZ()))).orElse(null);
    }
    private void focus(CityPlot plot) {
        map.restoreView(plot.centerX(),plot.centerZ(),Math.clamp((host.height-50)/275.0,.48,1.65));
    }

    private String name(UUID id) {
        var side=front.view().side(id);
        return side==null ? "—" : side.name();
    }
    private static String time(long deadline,long now) {
        int seconds=WarFrontGeometry.seconds(deadline,now);
        return (seconds/60)+":"+(seconds%60<10?"0":"")+seconds%60;
    }
    private static Component coords(CityPlot p) {
        return tr("coords",p.centerX(),p.centerZ());
    }
    private static Component world(CityPlot cell) {
        return switch(cell.dimension().toString()) {
            case "minecraft:overworld" -> Component.translatable("gui.createcityexpansioncore.world_map.dispatch.overworld");
            case "minecraft:the_nether" -> Component.translatable("gui.createcityexpansioncore.world_map.dispatch.nether");
            case "minecraft:the_end" -> Component.translatable("gui.createcityexpansioncore.world_map.dispatch.end");
            default -> Component.literal(cell.dimension().toString());
        };
    }

    Component hover(GuiGraphics g,CityPlot p,Rect area,int mouseY) {
        Cell cell=front.at(p);
        if (cell==null) return null;
        // Keep the ownership card on the opposite edge from the cursor, even at minimum GUI size.
        int x=area.x()+5,w=Math.min(208,area.width()-10);
        int y=mouseY<area.y()+area.height()/2 ? area.bottom()-44 : area.y()+5;
        if (w>=90 && area.height()>=90) {
            panel(g,x,y,w,39);
            host.text(g,tr("kind."+cell.kind().name().toLowerCase(Locale.ROOT)),x+6,y+4,w-12,MUTED);
            g.fill(x+6,y+15,x+8,y+23,front.color(cell.owner()));
            g.fill(x+6,y+26,x+8,y+34,front.color(cell.controller()));
            host.text(g,tr("owner",name(cell.owner())),x+12,y+15,w-16,TEXT);
            host.text(g,tr("control",name(cell.controller())),x+12,y+26,w-16,
                    cell.owner().equals(cell.controller())?TEXT:ACCENT);
        }
        return coords(p);
    }

    private void row(GuiGraphics g, Battle b, UUID id, int x,int y,int w,int controlled) {
        var font=Minecraft.getInstance().font;
        int hue=front.color(id);
        boolean attacking=b.target()!=null && id.equals(b.turn());
        WorldMapChrome.rounded(g,x,y,w,15,4,attacking ? CommunityPalette.SELECTED : RAISED);
        WorldMapChrome.rounded(g,x+3,y+3,4,9,2,hue);
        String points=Integer.toString(controlled);
        int scoreX=x+w-6-font.width(points);
        g.drawString(font,points,scoreX,y+4,controlled>0?ACCENT:TEXT,false);
        host.text(g,Component.literal(name(id)),x+10,y+4,scoreX-x-14,attacking?ACCENT:TEXT);
    }

    private void key(GuiGraphics g,Rect area,int top,boolean paused) {
        int room=area.bottom()-top;
        if (room<40) return;
        int x=area.x(),w=area.width(),step=room>=55?16:12;
        g.fill(x,top,x+w,top+1,EDGE);
        int y=top+(step==16?8:5);
        g.fill(x,y+3,x+14,y+6,paused?MUTED:ALERT);
        for (int i=0;i<14;i+=6) g.fill(x+i,y+4,x+i+2,y+5,0xffffe7ae);
        host.text(g,tr("key.front"),x+20,y,w-20,TEXT);
        y+=step;
        g.fill(x+2,y-1,x+12,y+9,0x55ffca63);
        g.renderOutline(x+2,y-1,10,10,0xffffdb83);
        g.fill(x+6,y+3,x+8,y+5,0xffffe7ae);
        host.text(g,tr("key.target"),x+20,y,w-20,TEXT);
        y+=step;
        g.fill(x+1,y-1,x+13,y+9,RAISED);
        for (int i=2;i<=10;i+=4) g.fill(x+i,y-1,x+i+2,y+9,MUTED);
        host.text(g,tr("key.occupied"),x+20,y,w-20,TEXT);
    }

    private Component tip(Battle b) {
        if (!front.synced()) return tr("sync");
        if(!b.field().status().isEmpty())return WarScreen.tr("hud.do."+b.field().status());
        if (b.target()!=null && !map.dimensionId().equals(b.target().dimension()))
            return tr("remote",world(b.target()),WarScreen.point(b));
        if (b.phase()==Phase.PAUSED) return WarScreen.waiting(front.view(),b,WarClient.now());
        if (spectator()) return tr("watch");
        if (b.phase()==Phase.PREPARE) return tr("prepare");
        if (b.phase()==Phase.READY) {
            if (b.dominance()!=null && front.view().own().equals(b.dominance().issuer()))
                return WarScreen.tr("power.guard");
            if (front.candidates(b).isEmpty()) return tr("full");
            return tr("choose");
        }
        return tr(b.defenders()>0 ? "contest" : "hold",name(b.turn()));
    }

    private Component phase(Battle b) {
        if (b.phase()==Phase.ATTACK && b.defenders()>0) return tr("contested");
        return WarScreen.phase(b);
    }

    void draw(GuiGraphics g,int x,int w) {
        var b=current();
        if (b==null) return;
        var layout=StateLandLayout.front(host.width,host.height);
        var font=Minecraft.getInstance().font;
        long now=WarClient.now();
        boolean paused=b.phase()==Phase.PAUSED || b.field().waiting();
        boolean contested=!paused && b.phase()==Phase.ATTACK && b.defenders()>0;
        int status=paused || contested ? ALERT : b.target()!=null ? READY : ACCENT;
        row(g,b,b.a(),x,29,w,b.controlledA());
        row(g,b,b.b(),x,46,w,b.controlledB());
        var cell=b.target();
        boolean local=cell!=null && cell.dimension().equals(map.dimensionId());
        String clock=b.field().waiting()?WarPresentation.clock(front.view().updated()+b.field().remaining(),now):WarPresentation.rally(b)?time(b.battleEnds(),now): b.phase()==Phase.PREPARE ? time(b.deadline(),now) :
                cell==null ? tr("control_total",(long)b.controlledA()+b.controlledB()).getString()
                        : WarFrontGeometry.held(b.heldMillis())+" / 3:00";
        int right=x+w-font.width(clock);
        g.drawString(font,clock,right,66,ACCENT,false);
        host.text(g,phase(b),x,66,right-x-4,status);
        if (cell!=null) {
            g.fill(x,78,x+w,83,EDGE);
            int filled=WarFrontGeometry.filled(b.heldMillis(),w);
            int seconds=(int)(b.heldMillis()/1000);
            if(!paused)WarFeedback.bar(g,x,78,w,seconds,contested,!contested && seconds>=165 && seconds<180,
                    com.example.examplemod.client.WarHud.transitionAge());
            else if(filled>0)g.fill(x,78,x+filled,83,MUTED);
            for (int i=1;i<3;i++) g.fill(x+w*i/3,78,x+w*i/3+1,83,INSET);
        } else {
            long total=Math.max(1L,(long)b.controlledA()+b.controlledB());
            int split=x+(int)(b.controlledA()*(long)w/total);
            g.fill(x,78,split,83,front.color(b.a()));
            g.fill(split,78,x+w,83,front.color(b.b()));
            if (split>x && split<x+w) g.fill(split,78,split+1,83,INSET);
        }
        if (layout.details()) {
            host.text(g,b.dominance()==null?tr("world_control"):WarScreen.dominanceText(b,front.view().own()),
                    x,89,w,b.dominance()!=null && b.dominance().active()?ACCENT:TEXT);
            var people=cell==null ? tr("goal") : tr("people",WarIntelClient.forces(front.view(),b,true),WarIntelClient.forces(front.view(),b,false));
            host.text(g,people,x,102,w,MUTED);
        }
        int y=layout.targetLine();
        Component where=b.field().quiet()?WarScreen.tr("field.frozen"):cell!=null ? local?WarScreen.point(b):world(cell) : spectator()?tr("line"):tr("available",front.candidates(b).size());
        host.text(g,where,x,y,w,ACCENT);
        Rect hint=layout.hint();
        Component message=tip(b);
        if(cell!=null && !spectator() && b.phase()==Phase.ATTACK)
            message=WarIntelClient.line(WarIntelClient.get(front.view(),b)).copy().append(" ").append(message);
        if (!layout.details() && cell!=null) {
            message=tr("compact",WarIntelClient.forces(front.view(),b,true),WarIntelClient.forces(front.view(),b,false))
                    .copy().append(" ").append(message);
        }
        if (b.peaceBy()!=null)
            message=tr("peace",name(b.peaceBy())).copy().append(" ").append(message);
        if (cell==null && !layout.details()) message=message.copy().append(" ").append(tr("goal"));
        int lines=host.wrapTip(g,message,hint,paused || contested?ALERT:MUTED);
        int bottom=hint.y()+lines*10+8;
        if (bottom+23<hint.bottom()) {
            for (var event:b.log()) {
                if (event.plot()==null || !map.dimensionId().equals(event.plot().dimension())
                        || !("CAPTURE".equals(event.kind()) || "RESET".equals(event.kind()))) continue;
                g.fill(x,bottom,x+w,bottom+1,EDGE);
                host.text(g,tr("CAPTURE".equals(event.kind())?"taken":"reset"),x,bottom+5,w,ACCENT);
                host.text(g,coords(event.plot()),x,bottom+16,w,MUTED);
                bottom+=30;
                break;
            }
        }
        key(g,hint,bottom,paused);
        host.action(g,layout.aim(),tr(local?"go_cell":"go_front"),null,false,true,
                cell!=null && !local?()->host.showFront(b.id(),cell):
                        !local && front.contact(b).isEmpty()?null:()->focusNext=true);
        host.action(g,layout.center(),tr(spectator()?"leave":"inspect"),spectator()?Icon.CLOSE:Icon.RECEIPT,false,false,
                spectator()?this::toggle:host::openWar);
    }
}
