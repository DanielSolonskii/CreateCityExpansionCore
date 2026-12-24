package com.example.examplemod.client.screen;

import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.network.ReputationPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;
import net.minecraft.network.chat.Component;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import static com.example.examplemod.client.screen.CityPylonTheme.*;

public final class ReputationScreen {
    private static final Map<CityPylonMenu,ReputationPayload> views=new WeakHashMap<>();
    private static final DecimalFormat NUMBER=new DecimalFormat("0.##",DecimalFormatSymbols.getInstance(Locale.ROOT));
    private static final int BLUE=0xff84c3cc, RED=0xffeb9787, HISTORY=187, PAGE=7;
    private static final int[] ROOFS={10,19,14,29,18,11,22,12};
    private final CityPylonMenu menu;
    private int page;
    boolean details;

    ReputationScreen(CityPylonMenu menu) { this.menu=menu; }

    public static void receive(ReputationPayload packet) {
        var player=Minecraft.getInstance().player;
        if (player!=null && player.containerMenu instanceof CityPylonMenu menu && menu.containerId==packet.container())
            views.put(menu,packet);
    }

    static net.minecraft.network.chat.MutableComponent tr(String key,Object... values) {
        return Component.translatable("gui.createcityexpansioncore.reputation."+key,values);
    }

    void show(boolean expanded) { details=expanded; page=0; }

    private static void gauge(GuiGraphics g,int x,int y,int w,double value,int color,int track) {
        rounded(g,x,y,w,4,2,track);
        int fill=(int)Math.round(w*Math.clamp(value/1000,0,1));
        if (value>0) rounded(g,x,y,Math.max(1,fill),4,2,color);
    }

    private static void skyline(GuiGraphics g,int x) {
        rounded(g,x+61,49,15,15,7,0xffe6ae6e);
        for (int i=0;i<ROOFS.length;i++) {
            int left=x+i*12, roof=82-ROOFS[i];
            g.fill(left,roof,left+11,82,DEEP);
            g.fill(left,roof,left+11,roof+2,LINE);
            for (int y=roof+5;y<80;y+=5) {
                g.fill(left+2,y,left+4,y+2,(i+y)%4!=0?BRASS_TEXT:LINE);
                g.fill(left+7,y,left+9,y+2,(i+y)%5<2?BLUE:LINE);
            }
        }
        g.fill(x-3,82,x+99,84,LINE);
    }

    private static void axis(GuiGraphics g,Font font,CityCenterLayout l,int index,String name,double loss,
                             int color,SocialHubIcons.Icon icon) {
        int w=(l.span()-16)/3, x=l.body()+index*(w+8);
        if (index==2) w=l.width()-x;
        rounded(g,x,102,w,74,5,DEEP);
        g.fill(x+1,111,x+3,167,color);
        icon.draw(g,x+10,111,true,0);
        g.drawString(font,(loss>0?"−":"")+NUMBER.format(loss),x+32,115,loss>0?color:TEXT,false);
        var lines=font.split(tr(name),w-19);
        for (int i=0;i<Math.min(2,lines.size());i++)
            g.drawString(font,lines.get(i),x+11,134+i*10,TEXT,false);
        gauge(g,x+11,162,w-22,loss,color,METAL);
    }

    void render(GuiGraphics g,Font font,CityCenterLayout l,int mx,int my,SocialHubIcons.HoverMotion motion) {
        var view=views.get(menu);
        int x=l.body(),w=l.span();
        rounded(g,x,0,w,92,6,METAL);
        SocialHubIcons.Icon.MEDAL.draw(g,x+12,12,true,0);
        g.drawString(font,fit(font,tr("title"),w-143),x+34,16,TEXT,false);
        var action=l.details();
        SocialHubIcons.paintButton(g,font,action,tr(details?"back":"details"),
                details?SocialHubIcons.Icon.CHAT_BACK:SocialHubIcons.Icon.CHEVRON,motion,
                action.contains(mx,my),true,false,!details,true);
        skyline(g,l.width()-111);
        if (view==null) {
            var connection=Minecraft.getInstance().getConnection();
            boolean supported=connection!=null && connection.hasChannel(ReputationPayload.TYPE);
            g.drawString(font,fit(font,tr(supported?"loading":"unavailable"),w-140),x+14,51,MUTED,false);
            return;
        }
        int accent=view.total()>=750?GREEN:view.total()>=400?BRASS_TEXT:RED;
        String score=NUMBER.format(view.total());
        g.pose().pushPose();
        g.pose().translate(x+13,35,0);
        g.pose().scale(2,2,1);
        g.drawString(font,score,0,0,TEXT,false);
        g.pose().popPose();
        int cap=x+19+2*font.width(score);
        g.drawString(font,"/ 1000",cap,42,MUTED,false);
        int badge=cap+43;
        rounded(g,badge,34,font.width(view.status())+14,18,5,DEEP);
        g.drawString(font,view.status(),badge+7,39,accent,false);
        gauge(g,x+14,59,w-143,view.total(),accent,DEEP);
        var recovery=tr("recovery").append("  ").append(view.paused()?tr("paused"):tr("rate",NUMBER.format(view.daily())));
        g.drawString(font,fit(font,recovery,w-138),x+14,72,view.paused()?BRASS_TEXT:GREEN,false);
        axis(g,font,l,0,"production",view.production(),BRASS_TEXT,SocialHubIcons.Icon.PROJECTS);
        axis(g,font,l,1,"aggression",view.aggression(),RED,SocialHubIcons.Icon.STATISTICS);
        axis(g,font,l,2,"diplomacy",view.diplomacy(),BLUE,SocialHubIcons.Icon.ALLIANCE);
        if (details) history(g,font,l,view,mx,my,motion);
    }

    private static Rect arrow(CityCenterLayout l,boolean forward) {
        return new Rect(l.width()-(forward?28:99),HISTORY+1,26,21);
    }

    private static int last(ReputationPayload view) { return Math.max(0,(view.events().size()-1)/PAGE); }

    private static void empty(GuiGraphics g,Font font,CityCenterLayout l,boolean privileged) {
        int x=l.body(),w=l.span();
        int pitch=(l.height()-HISTORY-65)/3;
        for (int i=0;i<3;i++) {
            int top=HISTORY+29+i*pitch;
            int color=i==0?BRASS_TEXT:i==1?RED:BLUE;
            rounded(g,x,top,w,pitch-5,5,DEEP);
            g.fill(x+1,top+7,x+3,top+pitch-12,color);
            g.drawString(font,tr(i==0?"production":i==1?"aggression":"diplomacy"),x+12,top+8,color,false);
            g.drawString(font,fit(font,tr("cause"+i),w-24),x+12,top+23,TEXT,false);
        }
        var icon=privileged?SocialHubIcons.Icon.RECEIPT:SocialHubIcons.Icon.ACCESS;
        icon.draw(g,x+6,l.height()-23,false,0);
        g.drawString(font,fit(font,tr(privileged?"empty":"private"),w-34),x+28,l.height()-19,MUTED,false);
    }

    private void history(GuiGraphics g,Font font,CityCenterLayout l,ReputationPayload view,
                         int mx,int my,SocialHubIcons.HoverMotion motion) {
        int left=l.body(),right=l.width();
        SocialHubIcons.Icon.RECEIPT.draw(g,left+4,HISTORY+3,true,0);
        g.drawString(font,tr(view.events().isEmpty()?"about":"history"),left+27,HISTORY+7,BRASS_TEXT,false);
        if (view.events().isEmpty()) {
            empty(g,font,l,view.privileged());
            return;
        }
        page=Math.min(page,last(view));
        if (last(view)>0) {
            for (boolean forward:new boolean[]{false,true}) {
                var rect=arrow(l,forward);
                boolean enabled=forward?page<last(view):page>0;
                SocialHubIcons.paintButton(g,font,rect,Component.empty(),
                        forward?SocialHubIcons.Icon.NEXT:SocialHubIcons.Icon.CHAT_BACK,motion,
                        rect.contains(mx,my),enabled,false,false,true);
            }
            g.drawCenteredString(font,(page+1)+" / "+(last(view)+1),right-51,HISTORY+8,TEXT);
        }
        int pitch=(l.height()-HISTORY-29)/PAGE;
        for (int i=0;i<PAGE && page*PAGE+i<view.events().size();i++) {
            int top=HISTORY+29+i*pitch,y=top+(pitch-11)/2;
            boolean hovered=mx>=left && mx<right && my>=top && my<top+pitch-3;
            rounded(g,left,top,l.span(),pitch-3,4,hovered?METAL:DEEP);
            String entry=view.events().get(page*PAGE+i);
            int end=entry.lastIndexOf(' ');
            if (end<=12) {
                g.drawString(font,fit(font,Component.literal(entry),l.span()-22),left+11,y,TEXT,false);
                continue;
            }
            String delta=entry.substring(end+1);
            int color=delta.startsWith("+")?GREEN:RED;
            g.fill(left+1,top+4,left+3,top+pitch-7,color);
            g.drawString(font,entry.substring(0,11),left+10,y,MUTED,false);
            String detail=entry.substring(12,end);
            int actor=detail.lastIndexOf(" · ");
            var line=Component.literal(actor<0?detail:detail.substring(0,actor));
            if (actor>=0) line.append(Component.literal(detail.substring(actor)).withColor(BLUE));
            g.drawString(font,fit(font,line,l.span()-139),left+79,y,TEXT,false);
            g.drawString(font,delta,right-10-font.width(delta),y,color,false);
        }
    }

    boolean mouseClicked(CityCenterLayout l,double x,double y) {
        if (l.details().contains(x,y) || !details && l.rating().contains(x,y)) {
            show(!details);
            return true;
        }
        var view=views.get(menu);
        if (!details || view==null) return false;
        if (arrow(l,true).contains(x,y) && page<last(view)) { page++; return true; }
        if (arrow(l,false).contains(x,y) && page>0) { page--; return true; }
        return false;
    }

    boolean mouseScrolled(CityCenterLayout l,double x,double y,double dy) {
        var view=views.get(menu);
        if (!details || view==null || y<HISTORY || y>=l.height() || x<l.body() || x>=l.width() || dy==0) return false;
        page=Math.clamp(page+(dy<0?1:-1),0,last(view));
        return true;
    }
}
