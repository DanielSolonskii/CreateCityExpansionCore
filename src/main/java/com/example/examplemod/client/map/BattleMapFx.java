package com.example.examplemod.client.map;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.WarView;
import com.example.examplemod.client.WarClient;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Map symbols, never level particles or explosions. All motion is a function of server time. */
public final class BattleMapFx {
    private static final int PAPER=0xffffeabe, COAL=0xff261f19, COPPER=0xffeb6837, GOLD=0xffffbd55;
    private static final int[] OFFSETS={0,620,1610};
    private static final double[] DX={1,.866,.5,0,-.5,-.866,-1,-.866,-.5,0,.5,.866};
    private static final double[] DY={0,.5,.866,1,.866,.5,0,-.5,-.866,-1,-.866,-.5};
    private final Map<UUID,BattleTimeline> tracks=new HashMap<>();
    private WarView previous;
    private ResourceLocation dimension;
    private UUID world;

    private static boolean visible(CityMapPanel map,CityPlot p) {
        if (p==null || !map.dimensionId().equals(p.dimension())) return false;
        int x=map.worldToScreenX(p.centerX()),y=map.worldToScreenY(p.centerZ());
        return x>=map.viewportLeft() && x<map.viewportRight() && y>=map.viewportTop() && y<map.viewportBottom();
    }

    /** At most one cue per frame across the atlas. A real transition takes priority over ambience. */
    public void audio(CityMapPanel map,WarFrontOverlay front,UUID worldId,boolean enabled) {
        var view=front.view();
        if (view==null || !view.dimension().equals(map.dimensionId())) return;
        if (!worldId.equals(world) || !map.dimensionId().equals(dimension)) {
            tracks.clear();
            previous=null;
            world=worldId;
            dimension=map.dimensionId();
        }
        long now=WarClient.now();
        boolean fresh=view.updated()<=now && now-view.updated()<BattleTimeline.STALE;
        boolean snapshot=previous!=view;
        if (snapshot) tracks.keySet().removeIf(id->view.battles().stream().noneMatch(b->b.id().equals(id)));
        BattleTimeline.Cue cue=null;
        if (snapshot) for (var b:view.battles()) {
            var clock=tracks.computeIfAbsent(b.id(),id->new BattleTimeline());
            var event=clock.consume(b,dimension,now);
            if (event==null || !enabled || !fresh || !visible(map,event.plot())) continue;
            var candidate=BattleTimeline.cue(event);
            if (b.phase()==WarView.Phase.PAUSED || b.phase()==WarView.Phase.FINISHED && candidate!=BattleTimeline.Cue.CAPTURE)
                continue;
            if (cue==null || candidate==BattleTimeline.Cue.CAPTURE) cue=candidate;
        }
        previous=view;
        boolean close=map.zoom()>=PoliticalTerritories.PARCELS && !map.reducedMotion();
        for (var b:front.live()) {
            var clock=tracks.get(b.id());
            if (clock!=null && clock.volley(b,now,enabled && fresh && close && visible(map,b.target())) && cue==null)
                cue=BattleTimeline.Cue.VOLLEY;
        }
        if (cue!=null) {
            var sound=switch(cue) {
                case VOLLEY -> BattleSound.VOLLEY;
                case ATTACK -> BattleSound.ATTACK;
                case CONTEST -> BattleSound.CONTEST;
                case CAPTURE -> BattleSound.CAPTURE;
                case RESET -> BattleSound.RESET;
            };
            sound.play();
        }
    }

    static void action(GuiGraphics g,WarView.Battle b,int x,int y,int r,long now,int colour) {
        if (b.phase()!=WarView.Phase.ATTACK || b.attackers()==0 || r<10) return;
        if (!BattleTimeline.disputed(b)) {
            // Inward chevrons indicate holding rather than fire.
            int phase=Math.floorMod(now,1650);
            int step=(int)((long)phase*Math.min(11,r/3)/1650);
            int ink=alpha(colour,215-Math.abs(phase-825)/6);
            for (int sign=-1;sign<=1;sign+=2) for (int i=0;i<4;i++) {
                int px=x+sign*(r-5-step+i);
                g.fill(px-1,y-i,px+1,y-i+1,ink);
                g.fill(px-1,y+i,px+1,y+i+1,ink);
            }
            return;
        }
        // Keep the centre, player pointer and timer legible at the smallest battle zoom.
        int maxSize=Math.min(23,Math.max(4,r*46/100));
        if (r<17) {
            int age=Math.floorMod(now,1200);
            ring(g,x,y,3+age*(r-4)/1200,alpha(GOLD,220-age/6));
            return;
        }
        int seed=b.id().hashCode()^b.target().plotX()*31^b.target().plotZ();
        for (int i=0;i<OFFSETS.length;i++) {
            long since=now-OFFSETS[i]+360;
            int age=Math.floorMod(since,BattleTimeline.CYCLE)-360;
            if (age>1460) continue;
            int pattern=Math.floorMod(Math.floorDiv(since,BattleTimeline.CYCLE)+seed,4);
            int quadrant=(pattern+(i==2?3:i))%4;
            int sx=(quadrant&1)==0?-1:1, sy=quadrant<2?-1:1;
            int size=i==0?maxSize:Math.max(4,maxSize*(i==1?7:9)/10);
            int bx=x+sx*(r*45/100), by=y+sy*(r*(i==1?39:47)/100);
            if (age<0) tracer(g,x-sx*(r-4),y-sy*(r/3),bx,by,r,age);
            else explosion(g,bx,by,size,age,quadrant+i);
        }
    }

    /** A short parabolic trail ends on the same beat as the distant boom. */
    private static void tracer(GuiGraphics g,int ax,int ay,int bx,int by,int radius,int age) {
        for (int j=7;j>=0;j--) {
            double u=(age+360-j*13)/360.0;
            if (u<0) continue;
            int x=(int)Math.round(ax+(bx-ax)*u);
            int y=(int)Math.round(ay+(by-ay)*u-1.25*radius*u*(1-u));
            if (j==0) g.fill(x-2,y-2,x+3,y+3,0x88fa732c);
            g.fill(x-1,y-1,x+1,y+1,j==0?PAPER:alpha(GOLD,210-j*25));
        }
    }

    private static void explosion(GuiGraphics g,int x,int y,int size,int age,int seed) {
        if (age<560) {
            double t=age/560.0;
            int radius=(int)(size*(.15+1.10*t*(2-t)));
            ring(g,x,y,radius,alpha(PAPER,(int)(210*(1-t))));
        }
        // Rising, staggered smoke puffs with warm lower edges.
        for (int i=0;i<4;i++) {
            int elapsed=age-75-i*65;
            if (elapsed<0 || elapsed>=1160) continue;
            double t=elapsed/1160.0;
            int px=x+(int)(size*((i%2==0?-.24:.27)+t*.42));
            int py=y-(int)(size*(.05+t*(i%2==0?1.12:.84)));
            int r=Math.max(1,(int)(size*(.16+.33*t+i*.027)));
            int a=(int)(202*(1-t));
            puff(g,px,py,r,alpha(COAL,a));
            puff(g,px,py-r/3,Math.max(1,r-1),alpha(0xff918271,a*3/4));
        }
        if (age>=780) return;
        double t=age/780.0;
        for (int j=0;j<DX.length;j++) {
            double distance=size*(.35+((j*7+seed)%5)*.16)*t*2.35;
            int dx=(int)Math.round(DX[j]*distance);
            int dy=(int)Math.round(DY[j]*distance+size*(1.16*t*t-.72*t));
            int a=(int)(245*(1-t));
            g.fill(x+dx-1,y+dy-1,x+dx+1,y+dy+1,alpha(j%3==0?COAL:GOLD,a));
            if (j%3!=0) g.fill(x+dx*4/5,y+dy*4/5,x+dx*4/5+1,y+dy*4/5+1,alpha(COPPER,a));
        }
        if (age>465) return;
        double glow=age<90?.26+.74*age/90.0:1-(age-90)/375.0;
        int r=Math.max(1,(int)(size*glow));
        puff(g,x,y,r,alpha(COPPER,(int)(115*glow)));
        for (int i=0;i<6;i++) {
            int j=(seed+2*i)%12;
            int cx=x+(int)(DX[j]*r*.53),cy=y+(int)(DY[j]*r*.53);
            int radius=Math.max(1,(int)(r*(.32+.14*(i%2))));
            puff(g,cx,cy,radius+1,alpha(0xffb34521,(int)(225*glow)));
            puff(g,cx,cy,radius,i%2==0?COPPER:0xffff983c);
        }
        puff(g,x,y,Math.max(1,r*2/3),GOLD);
        if (age<300) puff(g,x,y,Math.max(1,r*2/5),PAPER);
    }

    static void captured(GuiGraphics g,int x,int y,int radius,long age,int colour) {
        if (age<0 || age>=2200 || radius<8) return;
        int reach=Math.min(40,radius+6);
        for (int i=0;i<2;i++) {
            int u=(int)age-i*310;
            if (u>=0 && u<950) ring(g,x,y,4+reach*u/950,alpha(i==0?GOLD:colour,230-u/5));
        }
        int rise=(int)Math.min(11,age/42);
        int a=(int)Math.clamp((2200-age)/3,0,255);
        int top=y-5-rise;
        g.fill(x-4,top-1,x-1,y+6,alpha(COAL,a));
        g.fill(x-3,top,x-2,y+5,alpha(PAPER,a));
        int wave=(int)(age/110)%6;
        for (int i=0;i<10;i++) {
            int h=top+Math.abs((i+wave)%6-3)/2;
            g.fill(x-2+i,h,x-1+i,h+7,alpha(COAL,a));
            g.fill(x-2+i,h+1,x-1+i,h+6,alpha(colour,a));
            g.fill(x-2+i,h+1,x-1+i,h+2,alpha(PAPER,a));
        }
    }

    private static void puff(GuiGraphics g,int x,int y,int r,int colour) {
        int c=Math.max(1,r/2);
        g.fill(x-c,y-r,x+c+1,y-c,colour);
        g.fill(x-r,y-c,x+r+1,y+c+1,colour);
        g.fill(x-c,y+c+1,x+c+1,y+r+1,colour);
    }
    private static void ring(GuiGraphics g,int x,int y,int r,int colour) {
        int last=r;
        for (int h=0;h<=r;h++) {
            int w=(int)Math.round(Math.sqrt(r*r-h*h));
            for (int d=-1;d<=1;d+=2) {
                if (d<0 && h==0) continue;
                g.fill(x+w,y+d*h,x+last+1,y+d*h+1,colour);
                g.fill(x-last,y+d*h,x-w+1,y+d*h+1,colour);
            }
            last=w;
        }
    }
    private static int alpha(int colour,int a) { return (colour&0xffffff)|(a<<24); }
}
