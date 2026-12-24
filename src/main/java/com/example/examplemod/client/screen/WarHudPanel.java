package com.example.examplemod.client.screen;
import com.example.examplemod.client.WarIntelClient;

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
        var facts=s.status();
        var task=facts.task();
        boolean paused=s.phase()==Phase.PAUSED || s.phase()==Phase.PREPARE || facts.delayed();
        boolean target=s.target()!=null;
        boolean contested=s.disputed(),urgent=s.urgent();
        boolean remote=target && !player.level().dimension().location().equals(s.target().dimension());
        boolean small=w<210;
        boolean scope=target && player.isScoping() && !remote && facts.joining()==0 && !paused;
        int h=target?89:51;
        boolean alert=!notice.isEmpty() && h+22<height/2;
        boolean brief=!alert && gained>=0 && h+22<height/2;
        boolean secondary=target && facts.ultimatum()>0;
        if(alert||brief)h+=13;
        if(secondary)h+=12;
        panel(g,x,y,w,h);
        long age=com.example.examplemod.client.WarHud.transitionAge();
        int tone=contested?CORAL:paused?ACCENT:urgent?WarFeedback.GOLD:IVORY;
        int left=x+8,right=x+w-8,inner=right-left;
        g.fill(x+2,y+5,x+4,y+h-5,tone);
        y+=6;
        if(brief||alert) {
            var heading=brief?tr("brief"):tr("notice."+notice);
            var stat=brief?tr("delta",gained,lost):Component.empty();
            int split=right-font.width(stat);
            label(g,font,heading,left,y,split-left-4,ACCENT);
            g.drawString(font,stat,split,y,IVORY,false);
            g.fill(left,y+10,right,y+11,EDGE);
            y+=13;
        }
        boolean field=switch(task){case "link","return","quiet","alone"->true;default->false;};
        Component role=field?WarScreen.tr("field."+task):task.equals("idle")?tr("afk"):
                paused?WarFeedback.tr(facts.clock()>0?"rally":"wait"):
                task.equals("pressure") || task.equals("counter")?WarScreen.tr("action.ultimatum"):
                !target?WarFeedback.tr("ready"):contested?WarFeedback.tr(!s.attacking() && facts.counted()?"stopped":"dispute"):
                facts.counted()?tr(s.attacking()?"attack":"defence"):WarFeedback.tr("direct");
        String time=facts.clock()>0?timer(facts.clock()):!target?"":
                contested&&!small?WarFeedback.tr("saved",timer(s.seconds())).getString():timer(s.seconds())+(small?"":" / 3:00");
        int timerX=right-font.width(time);
        if(target)WarFeedback.counted(g,left+5,y+4,facts.counted(),age);
        int start=left+(target?16:0);
        label(g,font,role,start,y,timerX-start-3,tone);
        g.drawString(font,time,timerX,y,IVORY,false);
        y+=12;
        var bottom=facts.combat()>0?WarFeedback.tr("tag",facts.combat()):WarFeedback.tr(facts.insured()?"gear":"ordinary");
        if(!target) {
            label(g,font,tr("opponent",s.attacking()?s.defenders():s.attackers()),left,y,inner,TEXT);
            label(g,font,WarFeedback.instruction(s),left,y+11,inner,IVORY);
            label(g,font,bottom,left,y+22,inner,facts.combat()>0||!facts.insured()?CORAL:WarFeedback.MINT);
            if(age<320 && WarFeedback.motion() && com.example.examplemod.client.WarHud.transition().equals("RESET")){
                int old=com.example.examplemod.client.WarHud.previousSeconds();
                g.fill(left,y+32,left+(int)(inner*old/180*(320-age)/320),y+34,CORAL);
            }
            return;
        }
        WarFeedback.bar(g,left,y+1,inner,s.seconds(),contested,urgent,age);
        y+=11;
        var intel=com.example.examplemod.client.WarHud.intelligence(s);
        String their=WarIntelClient.estimate(intel),our=Integer.toString(s.allies());
        String attackers=s.attacking()?our:their,defenders=s.attacking()?their:our;
        int mid=(left+right)/2;
        g.fill(mid-2,y,mid-1,y+8,EDGE);
        label(g,font,WarScreen.tr("offense").copy().append(" · "+attackers),left,y,mid-left-4,s.attacking()?IVORY:MUTED);
        label(g,font,WarScreen.tr("defense").copy().append(" · "+defenders),mid+4,y,right-mid-4,s.attacking()?MUTED:IVORY);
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
        boolean gate=!s.target().contains(point.getX(),point.getZ());
        var band=tr(gate?"gate":"floor",point.getY()-6,point.getY()+6);
        int line=right-font.width(band);
        var status=paused?tr("timer.frozen"):contested?WarFeedback.tr(facts.counted()?"active":"away"):
                facts.joining()>0?WarScreen.tr("field.joining"):!facts.counted()?WarFeedback.tr("away"):
                s.seconds()>=180?WarFeedback.tr("still"):tr("timer.left",timer(180-s.seconds()));
        label(g,font,status,left,y,line-left-4,contested||urgent?CORAL:MUTED);
        g.drawString(font,band,line,y,MUTED,false);
        y+=11;
        label(g,font,WarFeedback.instruction(s),left,y,inner,IVORY);
        y+=11;
        if(secondary){
            label(g,font,WarFeedback.tr("pressure",timer(facts.ultimatum())),left,y,inner,ACCENT);
            y+=12;
        }
        if(scope && facts.combat()==0){
            int ticks=player.getTicksUsingItem();
            boolean fresh=intel.seen() && intel.age()<2 || intel.wallAge()<2 || intel.cannonAge()<2;
            label(g,font,WarFeedback.tr(fresh?"reported":"scope"),left,y,inner-62,ACCENT);
            g.fill(right-60,y+2,right,y+5,EDGE);
            g.fill(right-60,y+2,right-60+Math.min(20,ticks)*3,y+5,fresh?WarFeedback.MINT:ACCENT);
        }else{
            int available=inner;
            if(!small && contested && their.equals("?") && font.width(bottom)+font.width(WarFeedback.tr("unknown"))+6<=inner){
                var unknown=WarFeedback.tr("unknown");
                available-=font.width(unknown)+5;
                g.drawString(font,unknown,left+available+5,y,MUTED,false);
            }
            label(g,font,bottom,left,y,available,facts.combat()>0||!facts.insured()?CORAL:WarFeedback.MINT);
        }
    }
}
