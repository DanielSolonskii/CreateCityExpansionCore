package com.example.examplemod.client.screen;

import com.example.examplemod.city.WarView.Phase;
import com.example.examplemod.client.map.MinimapClient;
import com.example.examplemod.client.map.MinimapLayout;
import com.example.examplemod.network.WarSignal;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import static com.example.examplemod.client.screen.CommunityStyle.*;

/** Readable over terrain at both GUI scales. Reserves the minimap corner and crosshair. */
public final class WarHudPanel {
    private static final int CORAL=0xffff916b, IVORY=0xffffe7b0;
    private WarHudPanel() {}
    private static Component tr(String key,Object... values) {
        return Component.translatable("gui.createcityexpansioncore.war.hud."+key,values);
    }
    private static String timer(int sec) { return sec/60+":"+(sec%60<10?"0":"")+sec%60; }
    private static void label(GuiGraphics g,Font f,Component text,int x,int y,int w,int color) {
        if (w>8) g.drawString(f,WorldMapChrome.fit(f,text,w),x,y,color,false);
    }

    public static void draw(GuiGraphics g,WarSignal s,int gained,int lost,String notice) {
        var mc=Minecraft.getInstance();
        var player=mc.player;
        var font=mc.font;
        var prefs=MinimapClient.settings();
        int screen=g.guiWidth(),height=g.guiHeight();
        var map=MinimapLayout.view(screen,height,prefs.size,prefs.corner);
        int limit=screen-18-(prefs.enabled && map.size()>=64?map.frameWidth()+8:0);
        int w=Math.min(278,limit);
        if (w<142 || height<165) return;
        int x=prefs.enabled && prefs.corner!=0?screen-8-w:8,y=8;
        boolean target=s.target()!=null;
        boolean paused=s.phase()==Phase.PAUSED || s.phase()==Phase.PREPARE || s.directive().equals("return");
        boolean contested=s.allies()>0 && s.foes()>0;
        boolean urgent=target && !paused && s.seconds()>=165;
        boolean remote=target && !player.level().dimension().location().equals(s.target().dimension());
        boolean small=w<221;
        boolean namedSides=target && height>=210 && w>=178;
        int h=target?namedSides?79:68:40;
        boolean brief=gained>=0 && h+30<height/2-9;
        boolean alert=!brief && !notice.isEmpty() && h+21<height/2;
        if (brief || alert) h+=13;
        panel(g,x,y,w,h);
        int tone=paused?ACCENT:contested || urgent?CORAL:IVORY;
        int left=x+8,right=x+w-8,inner=right-left;
        g.fill(x+2,y+5,x+4,y+h-5,tone);
        y+=6;
        if (brief || alert) {
            var heading=brief?tr("brief"):tr("notice."+notice);
            var stat=brief?tr("delta",gained,lost):Component.empty();
            int split=right-font.width(stat);
            label(g,font,heading,left,y,split-left-4,ACCENT);
            g.drawString(font,stat,split,y,IVORY,false);
            g.fill(left,y+10,right,y+11,EDGE);
            y+=13;
        }
        boolean onPoint=switch (s.directive()) { case "hold","last","fight","defend" -> true; default -> false; };
        var role=s.directive().equals("idle")?tr("afk"):paused?tr(s.waitSeconds()>0?"assembly":"paused")
                :target && !onPoint?WarScreen.tr("phase.attack"):target?
                tr((s.attacking()?"attack":"defence")+(contested?".contested":"")):tr("ready");
        boolean special=switch(s.directive()) {
            case "joining","combat","link","return","quiet","alone" -> true;
            default -> false;
        };
        if(special)role=WarScreen.tr("field."+s.directive());
        var time=s.waitSeconds()>0?timer(s.waitSeconds()):target?
                (small || paused?timer(s.seconds()):timer(s.seconds())+" / 3:00"):"";
        int timerX=right-font.width(time);
        if(special && s.waitSeconds()>0) {
            int length=switch(s.directive()) { case "combat" -> 20; case "return" -> 15; default -> 30; };
            int progress=Math.clamp(s.waitSeconds(),0,length);
            g.fill(left,y-4,left+inner*progress/length,y-2,s.directive().equals("combat")?CORAL:ACCENT);
        }
        label(g,font,role,left,y,timerX-left-4,tone);
        g.drawString(font,time,timerX,y,IVORY,false);
        y+=11;
        if (!target) {
            label(g,font,tr("opponent",s.attacking()?s.defenders():s.attackers()),left,y,inner,TEXT);
            var help=tr("do."+s.directive(),s.attacking()?s.defenders():s.attackers());
            label(g,font,help,left,y+11,inner,IVORY);
            return;
        }
        int length=(int)Math.clamp((long)s.seconds()*inner/180,0,inner);
        g.fill(left,y,right,y+3,EDGE);
        int bar=urgent && !prefs.reducedMotion && Util.getMillis()%950<280?IVORY:tone;
        if (length>0) g.fill(left,y,left+length,y+3,bar);
        y+=6;
        int mid=(left+right)/2;
        int attackers=s.attacking()?s.allies():s.foes(),defenders=s.attacking()?s.foes():s.allies();
        g.fill(mid-2,y,mid-1,y+(namedSides?19:8),EDGE);
        if (namedSides) {
            label(g,font,WarScreen.tr("offense").copy().append(" · "+attackers),left,y,mid-left-6,MUTED);
            label(g,font,WarScreen.tr("defense").copy().append(" · "+defenders),mid+4,y,right-mid-4,MUTED);
            y+=11;
        }
        label(g,font,Component.literal((namedSides?"":attackers+"  ")+s.attackers()),left,y,mid-left-6,s.attacking()?IVORY:CORAL);
        label(g,font,Component.literal((namedSides?"":defenders+"  ")+s.defenders()),mid+4,y,right-mid-4,s.attacking()?CORAL:IVORY);
        y+=11;
        var point=s.anchor();
        if (remote) {
            label(g,font,tr("other",WarSignal.world(s.target().dimension()),point.getX(),point.getZ()),left,y,inner,IVORY);
        } else {
            double dx=point.getX()+.5-player.getX(),dz=point.getZ()+.5-player.getZ();
            int distance=(int)Math.round(Math.sqrt(point.distToCenterSqr(player.position())));
            float bearing=(float)Math.toDegrees(Math.atan2(-dx,dz))-player.getYRot();
            if (distance>1) {
                var matrix=g.pose();
                matrix.pushPose();
                matrix.translate(left+4,y+4,0);
                matrix.mulPose(Axis.ZP.rotationDegrees(bearing));
                for (int i=0;i<5;i++) g.fill(-i,i-4,i+1,i-3,ACCENT);
                g.fill(-1,0,2,5,ACCENT);
                matrix.popPose();
            } else g.renderOutline(left,y,8,8,ACCENT);
            var area=tr("coords",distance,point.getX(),point.getZ());
            label(g,font,area,left+13,y,inner-13,TEXT);
            label(g,font,Component.literal(s.locality()),left+font.width(area)+21,y,inner-font.width(area)-21,ACCENT);
        }
        y+=11;
        String reason=contested && !paused?"disputed":"left";
        boolean gate=!s.target().contains(point.getX(),point.getZ());
        var status=contested && !paused && !small?WarScreen.tr("phase.paused").copy().append(" · ")
                .append(tr("timer.left",timer(Math.max(0,180-s.seconds()))))
                :tr("timer."+reason,timer(Math.max(0,180-s.seconds())));
        if(special && paused)status=WarScreen.tr("phase.paused");
        var band=tr(gate?"gate":"floor",point.getY()-6,point.getY()+6);
        int line=right-font.width(band);
        label(g,font,status,left,y,line-left-4,contested || urgent?CORAL:MUTED);
        g.drawString(font,band,line,y,MUTED,false);
        y+=11;
        var action=tr("do."+s.directive(),s.directive().equals("waiting")?
                (s.attacking()?s.defenders():s.attackers()):timer(s.seconds()));
        label(g,font,action,left,y,inner,IVORY);
    }
}
