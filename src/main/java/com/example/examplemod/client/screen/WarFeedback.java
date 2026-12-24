package com.example.examplemod.client.screen;

import com.example.examplemod.client.WarHud;
import com.example.examplemod.city.WarDominance;
import com.example.examplemod.city.WarTactics;
import com.example.examplemod.city.WarView;
import java.util.UUID;
import com.example.examplemod.client.map.MinimapClient;
import com.example.examplemod.network.WarSignal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.Util;

/** Common field symbols for the desk, atlas and the in-world overlay. */
public final class WarFeedback {
    private WarFeedback(){}
    static final int MINT=0xff84d7b3, GOLD=0xffffc971, HOT=0xffff9773, INK=0xff211d18;
    public static MutableComponent tr(String key,Object... values){
        return Component.translatable("gui.createcityexpansioncore.war.field_ui."+key,values);
    }
    static Component routes(WarDominance d,UUID side){
        boolean score=d.enemy(side).lost()>=WarDominance.MIN_CELLS && d.lead(side)>=d.enemy(side).threshold();
        return tr(d.blockade(side)?score?"both":"siege":score?"score":"neither");
    }
    static Component forecast(WarDominance d,WarView.Cell c,UUID actor){
        var next=WarTactics.after(d,c,actor);
        if(next==null)return Component.empty();
        UUID side=d.active()?d.issuer():actor;
        var line=tr(d.active()?"enemyLead":"ourLead",d.lead(side),next.lead(side));
        if(next.enemy(actor).lost()==next.enemy(actor).size())return line.append(tr("win"));
        if(d.active())return line.append(next.qualifies(side)?tr("remains",routes(next,side)):tr("break"));
        if(next.qualifies(side))return line.append(tr("possible",routes(next,side)));
        return line;
    }
    static boolean motion(){
        return !MinimapClient.settings().reducedMotion && !com.example.examplemod.client.CommunityFx.reduced;
    }
    static void clasp(GuiGraphics g,int x,int y,boolean shut,long age){
        if(!motion())age=800;
        int offset=(int)Math.clamp((shut?200-age:age)/45,0,4);
        for(int d=-1;d<=1;d+=2){
            int a=x+d*(3+offset);
            g.fill(a-3,y-6,a+4,y+6,INK);
            for(int j=-4;j<=4;j++){
                int edge=j<2?2:4-j;
                g.fill(a-edge,y+j,a+edge+1,y+j+1,d<0?MINT:HOT);
            }
            g.fill(a-1,y-3,a+2,y-2,0xffffefd3);
        }
    }
    static void counted(GuiGraphics g,int x,int y,boolean ok,long age){
        int ink=ok?MINT:GOLD;
        int gap=motion()?(int)Math.clamp((160-age)/42,0,3):0;
        for(int d:new int[]{-1,1})for(int v:new int[]{-1,1}){
            int a=x+d*(5+gap),b=y+v*(5+gap);
            g.fill(a,b,a-d*3,b-v,ink);g.fill(a,b,a-d,b-v*3,ink);
        }
        if(ok)for(int j=0;j<7;j++){
            int b=y+2-Math.abs(j-2);
            g.fill(x-3+j,b,x-1+j,b+2,ink);
        }
        else g.fill(x-1,y-1,x+2,y+2,ink);
    }
    static void bar(GuiGraphics g,int x,int y,int width,int value,boolean disputed,boolean urgent,long age){
        int len=com.example.examplemod.client.map.WarFrontGeometry.filled(value*1000L,width);
        int color=disputed?HOT:urgent?GOLD:MINT;
        g.fill(x,y,x+width,y+4,0xff524837);
        g.fill(x,y,x+len,y+4,color);
        if(urgent && motion()){
            int u=(int)(Util.getMillis()%950*len/950);
            g.fill(x+u,y,Math.min(x+len,x+u+7),y+4,0xfffff1c0);
        }
        if(disputed)clasp(g,Math.clamp(x+len,x+10,x+width-10),y+2,true,age);
        else if(age<180 && motion() && WarHud.transition().equals("CLEAR"))
            clasp(g,Math.clamp(x+len,x+10,x+width-10),y+2,false,age);
    }
    static Component instruction(WarSignal s){
        var state=s.status();
        var key=state.task();
        var mc=Minecraft.getInstance();
        if(state.joining()>0)return tr("joining",state.joining());
        if(key.equals("wall"))return tr("wall",mc.options.keyShift.getTranslatedKeyMessage());
        if(key.equals("blocked") && state.height()!=0)
            return tr(state.height()>0?"up":"down",Math.abs(state.height()));
        if(state.counted() && s.attacking() && s.allies()==1)return tr("last");
        if(state.counted() && s.attacking() && s.allies()>1 && !s.disputed())return tr("relief");
        if(key.equals("ready") && WarHud.transitionAge()<3200){
            if("CAPTURE".equals(WarHud.transition()) || "LOST".equals(WarHud.transition()))
                return tr(state.cash()?"cash":"private");
            if("RESET".equals(WarHud.transition()))return tr("reset",WarHud.previousSeconds()/60,
                    String.format(java.util.Locale.ROOT,"%02d",WarHud.previousSeconds()%60));
        }
        return Component.translatable("gui.createcityexpansioncore.war.hud.do."+key,
                s.attacking()?s.defenders():s.attackers());
    }
    static void stamp(GuiGraphics g,int x,int y,long age,int ink){
        int drop=motion()?(int)Math.clamp((220-age)/20,0,11):0;
        y-=drop;
        for(int i=-5;i<=5;i++){
            int r=Math.abs(i)<4?5:Math.abs(i)==4?4:2;
            g.fill(x-r,y+i,x+r+1,y+i+1,ink);
        }
        for(int i=0;i<7;i++){int v=y+1-Math.abs(i-2);g.fill(x+i-3,v,x+i-1,v+2,INK);}
    }
}
