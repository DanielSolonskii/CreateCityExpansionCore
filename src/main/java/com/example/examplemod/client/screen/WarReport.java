package com.example.examplemod.client.screen;

import com.example.examplemod.city.*;
import com.example.examplemod.city.WarView.*;
import com.example.examplemod.city.WarCampaign.Soldier;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.map.MinimapClient;
import java.util.*;
import java.util.function.Function;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WarCeremony.tr;

/** The report is built once per server reply, never by polling the current front. */
final class WarReport {
    private static final int CREAM=0xffffebc2, JADE=0xff87d8b8, COPPER=0xffeda55f;
    private record Stat(WarMotion.Mark mark,Component key,Component value,Component detail,int ink) {}
    private record Hero(Component name,Component badge,int color) {}
    private record Moment(Component when,Component what,int color) {}
    private final List<Hero> heroes=new ArrayList<>(2);
    private final List<Moment> history=new ArrayList<>(3);
    private final List<Stat> stats=new ArrayList<>(3);
    private final WarEpilogue.Summary result;
    private final Component headline,caption;
    private final long appeared;
    private final int tint,left,right;
    private final Font font=Minecraft.getInstance().font;
    private GuiGraphics g;
    private int mx,my;
    private Component hover;

    WarReport(WarView view,Battle b,WarCampaign.Page page,WarSettlement.View map,WarEpilogue.Summary result,
              Function<UUID,String> name,Function<Soldier,Component> award,Function<Soldier,String> label,long time) {
        this.result=result;
        appeared=time;
        tint=WarCeremony.ink(result.tone());
        left=color(view,b.a(),COPPER);right=color(view,b.b(),JADE);
        boolean peace=b.winner()==null;
        headline=peace?tr("pair",name.apply(b.a()),name.apply(b.b())):
                tr("versus",name.apply(b.winner()),name.apply(b.other(b.winner())));
        long minutes=result.duration()/60_000;
        var length=minutes==0?tr("brief"):minutes<60?tr("minutes",minutes):
                minutes<1440?tr("hours",minutes/60,minutes%60):
                WarCampaignScreen.tr("duration",minutes/1440,(minutes/60)%24,minutes%60);
        caption=tr("caption",tr("reason."+result.reason().toLowerCase(Locale.ROOT)),length);
        stats.add(new Stat(WarMotion.Mark.SWORDS,tr("taken"),number(page.captures()),
                tr("retaken",page.returned(),page.repelled()),COPPER));
        Component change=result.pending()?tr("pending"):result.transfers()>0?tr("area",group(result.area())):
                switch(result.disposition()) {
                    case "WAIVE" -> tr("waived");
                    case "LAPSED" -> tr("expired");
                    default -> tr(b.reparations()?"cashOnly":"same");
                };
        stats.add(new Stat(WarMotion.Mark.FLAG,tr(result.pending()?"transfer":"permanent"),
                result.pending()?tr("waiting"):number(result.transfers()),change,JADE));
        Component cash=result.debt()>0?tr("debt",group(result.debt())):
                result.assessed()==0?tr("noCost"):peace?tr("agreed",name.apply(map.terms().from())):tr("paid");
        stats.add(new Stat(WarMotion.Mark.COINS,tr(peace?"compensation":"billed"),tr("cash",group(result.assessed())),
                cash,result.debt()>0?0xffff9977:ACCENT));
        for(var s:new Soldier[]{result.first(),result.second()})if(s!=null) {
            var country=name.apply(s.side());
            heroes.add(new Hero(tr("honour",label.apply(s),country),award.apply(s),
                    s.side().equals(b.a())?left:right));
        }
        // Keep the first breakthrough and the turning point. The header already names the outcome.
        for(var e:result.moments()) {
            boolean opening=e.kind().equals("ACCEPT") || e.kind().equals("FORCED");
            if(opening && result.moments().size()>3)continue;
            Component what=tr("moment."+e.kind().toLowerCase(Locale.ROOT));
            if(!opening && e.state()!=null && !WarEpilogue.decision(e.kind()) && !e.kind().equals("ANNEX"))
                what=tr("by",what,name.apply(e.state()));
            int color=e.state()==null || e.kind().equals("PEACE")?tint:e.state().equals(b.a())?left:right;
            if(history.size()==3)history.remove(2);
            history.add(new Moment(tr("day",1+Math.max(0,WarCampaign.day(e.time())-WarCampaign.day(page.start()))),
                    what,color));
        }
        if(result.transfers()>0 && map!=null && map.terms()!=null) {
            var from=map.terms().from();
            var recipient=b.other(from);
            var changeRow=new Moment(tr("land"),tr("gain",name.apply(recipient),result.transfers()),recipient.equals(b.a())?left:right);
            if(history.size()==3 || result.disposition().equals("ANNEX"))history.removeLast();
            history.add(changeRow);
        }
    }

    private static int color(WarView v,UUID id,int fallback) {
        var side=v.side(id);
        return side==null || (side.color()&0xffffff)==0?fallback:side.color()|0xff000000;
    }
    private static String group(long n){return String.format(Locale.ROOT,"%,d",n).replace(',',' ');}
    private static Component number(long n){return Component.literal(group(n));}
    private void label(Component c,int x,int y,int w,int ink) {
        if(w<=4)return;
        String s=WorldMapChrome.fit(font,c,w);
        if(font.width(c)>w && mx>=x && mx<x+w && my>=y-1 && my<y+10)hover=c;
        g.drawString(font,s,x,y,ink,false);
    }
    private void center(Component c,int x,int y,int w,int ink,float scale) {
        if(w<=4)return;
        scale=Math.max(1,Math.min(scale,(float)w/Math.max(1,font.width(c))));
        var s=WorldMapChrome.fit(font,c,(int)(w/scale));
        if(font.width(c)>w && mx>=x-w/2 && mx<x+w/2 && my>=y-1 && my<y+11)hover=c;
        g.pose().pushPose();
        g.pose().translate(x,y,0);
        g.pose().scale(scale,scale,1);
        g.drawString(font,s,-font.width(s)/2,0,ink,false);
        g.pose().popPose();
    }
    private void slab(int x,int y,int w,int h) {
        WorldMapChrome.rounded(g,x,y,w,h,4,EDGE);
        WorldMapChrome.rounded(g,x+1,y+1,w-2,h-2,3,INSET);
    }
    Component draw(GuiGraphics graphics,int x,int y,int w,int height,int mouseX,int mouseY) {
        g=graphics;mx=mouseX;my=mouseY;hover=null;
        boolean still=CommunityFx.reduced || MinimapClient.settings().reducedMotion;
        double reveal=still?1:1-Math.pow(1-Math.clamp((Util.getMillis()-appeared)/650.0,0,1),3);
        int hero=Math.clamp(height/3,44,98),meter=Math.clamp(height/4,38,70);
        if(height<145){hero=39;meter=34;}
        int mid=x+w/2,cy=y+hero/2;
        slab(x,y,w,hero);
        int span=(int)((w/2-9)*reveal);
        g.fill(mid-span,y+1,mid+span,y+2,tint);
        g.fill(mid-span,y+hero-2,mid+span,y+hero-1,tint);
        int gap=w>=385?60:34;
        if(w>=385) {
            int move=(int)((1-reveal)*10);
            WarMotion.banner(g,x+13+move,cy-12,left,false);
            WarMotion.banner(g,x+w-37-move,cy-12,right,true);
        }
        WarCeremony.symbol(g,result.tone(),x+gap-13,cy);
        WarCeremony.symbol(g,result.tone(),x+w-gap+13,cy);
        int size=w-2*gap;
        int rise=hero>=68?25:hero>=50?19:15;
        center(WarCeremony.title(result.tone()),mid,cy-rise,size,tint,hero>=68?2f:hero>=50?1.5f:1f);
        center(headline,mid,cy-3,size,CREAM,hero>=78?1.25f:1);
        center(caption,mid,cy+rise-8,size,MUTED,1);
        y+=hero+4;
        for(int i=0;i<3;i++) {
            int l=x+(w+4)*i/3,r=x+(w+4)*(i+1)/3-4;
            var stat=stats.get(i);
            slab(l,y,r-l,meter);
            int pad=r-l>=119?26:6;
            if(pad>6)WarMotion.draw(g,stat.mark(),l+14,y+meter/2);
            int space=r-l-pad-5;
            center(stat.key(),(l+r)/2,y+Math.max(3,meter/7),r-l-9,MUTED,1);
            int valueY=y+meter/2-(meter>=45?6:4);
            center(stat.value(),l+pad+space/2,valueY,space,stat.ink(),meter>=45?1.5f:1);
            center(stat.detail(),(l+r)/2,y+meter-Math.max(11,meter/7+8),r-l-9,TEXT,1);
        }
        y+=meter+4;
        int h=height-hero-meter-8, half=(w-4)/2;
        if(h>=35) {
            column(x,y,half,h,tr("names"));
            column(x+half+4,y,w-half-4,h,tr("moments"));
            int head=h>=72?19:14;
            int row=(h-head)/Math.max(1,heroes.size());
            if(heroes.isEmpty())label(tr("none"),x+8,y+head+3,half-15,MUTED);
            for(int i=0;i<heroes.size();i++) {
                var person=heroes.get(i);
                int t=y+head+i*row+row/2;
                int pad=row>=21?28:8;
                if(pad>8)WarMotion.draw(g,WarMotion.Mark.MEDAL,x+15,t);
                label(person.name(),x+pad,t-(row>=23?10:4),half-pad-5,CREAM);
                if(row>=23)label(person.badge(),x+pad,t+2,half-pad-5,person.color());
            }
            int l=x+half+4,room=w-half-4;
            int lines=Math.min(history.size(),Math.max(1,(h-head)/11));
            int stride=(h-head)/Math.max(1,lines);
            for(int i=0;i<lines;i++){
                var e=history.get(history.size()-lines+i);
                int t=y+head+i*stride+stride/2;
                if(i+1<lines)g.fill(l+10,t,l+11,t+stride,EDGE);
                g.fill(l+8,t-2,l+13,t+3,e.color());
                int offset=Math.min(62,Math.max(43,font.width(e.when())+6));
                label(e.when(),l+18,t-4,offset-3,MUTED);
                label(e.what(),l+18+offset,t-4,room-24-offset,TEXT);
            }
        }
        g=null;
        return hover;
    }
    private void column(int x,int y,int w,int h,Component title) {
        slab(x,y,w,h);
        label(title,x+8,y+(h>=72?6:3),w-14,ACCENT);
        int at=x+14+font.width(title);
        if(at<x+w-9)g.fill(at,y+(h>=72?10:7),x+w-8,y+(h>=72?11:8),EDGE);
    }
}
