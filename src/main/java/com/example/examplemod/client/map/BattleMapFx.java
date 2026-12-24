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
        BattleSound sound=null;
        if (snapshot) for (var b:view.battles()) {
            var clock=tracks.computeIfAbsent(b.id(),id->new BattleTimeline());
            var event=clock.consume(b,dimension,now);
            // Opening or panning the atlas must never replay a HUD cue or the end ceremony.
            if (previous==null || event==null || !enabled || !fresh || !visible(map,event.plot())
                    || b.phase()==WarView.Phase.FINISHED || b.phase()==WarView.Phase.PAUSED) continue;
            var cue=BattleTimeline.cue(event);
            if(cue!=null && (sound==null || cue==BattleTimeline.Cue.CAPTURE))sound=switch(cue) {
                case ATTACK -> BattleSound.ATTACK;
                case CONTEST -> BattleSound.CONTEST;
                case CAPTURE -> b.involves(view.own()) && !view.own().equals(event.state())?BattleSound.LOST:BattleSound.CAPTURE;
                case RESET -> BattleSound.RESET;
                case RELEASE -> BattleSound.RELEASE;
            };
        }
        previous=view;
        if(sound!=null)sound.play();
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
        // Shields meet at the edge, never at a fictitious shot or a hidden player's position.
        int age=600;
        for(var e:b.log())if("CONTEST".equals(e.kind()) && b.target().equals(e.plot())){
            age=(int)Math.clamp(now-e.time(),0,600);
            break;
        }
        int gap=Math.min(r/3,Math.max(0,200-age)/18);
        int row=y+Math.max(5,r-7);
        for(int side:new int[]{-1,1}){
            int cx=x+side*(4+gap);
            for(int j=-4;j<=4;j++){
                int width=j<1?3:4-j;
                g.fill(cx-width-1,row+j-1,cx+width+2,row+j+2,COAL);
            }
            for(int j=-4;j<=4;j++){
                int width=j<1?3:4-j;
                g.fill(cx-width,row+j,cx+width+1,row+j+1,side<0?colour:COPPER);
            }
            g.fill(cx-2,row-3,cx+3,row-2,PAPER);
            if(age>180 && age<410){
                int spread=(age-180)/35;
                g.fill(x+side*spread,row-5-spread,x+side*spread+2,row-3-spread,GOLD);
            }
        }
    }

    static void captured(GuiGraphics g,int x,int y,int radius,long age,int colour) {
        if (age<0 || age>=2200 || radius<8) return;
        int reach=Math.min(40,radius+6);
        for (int i=0;i<2;i++) {
            int u=(int)age-i*310;
            if (u>=0 && u<950) ring(g,x,y,4+reach*u/950,alpha(i==0?GOLD:colour,230-u/5));
        }
        int rise=(int)Math.clamp((age-145)/32,0,11);
        int sweep=(int)(2*radius*Math.min(age,550)/550);
        if(age<550) {
            g.fill(x-radius,y-radius,x-radius+sweep,y+radius,alpha(colour,72));
            g.fill(x-radius+sweep-1,y-radius,x-radius+sweep+1,y+radius,GOLD);
        }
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
