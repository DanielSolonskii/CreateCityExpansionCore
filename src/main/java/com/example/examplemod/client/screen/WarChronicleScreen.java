package com.example.examplemod.client.screen;

import com.example.examplemod.city.ChronicleNetwork.*;
import com.example.examplemod.city.WarCampaign;
import com.example.examplemod.city.WarChronicle.*;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.example.examplemod.client.screen.CommunityStyle.*;

/** A newspaper, its state editions and the medal case share one read-only response. */
public final class WarChronicleScreen extends Screen {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(WarCampaign.TIME_ZONE);
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(WarCampaign.TIME_ZONE);
    private static final int CREAM=0xffffe8b6, JADE=0xff87d8b8, COPPER=0xffeda55f;
    private static long serial;
    private final Screen parent;
    private final List<Hit> hits=new ArrayList<>();
    private record Hit(Rect rect,Runnable action){}
    private UUID player,filter;
    private boolean shelf;
    private Request pending;
    private Page page;
    private long since,opened;
    private int mx,my,offset;
    private Medal selected;
    private Component hover;
    private GuiGraphics g;

    static Component tr(String key,Object... values) {
        return Component.translatable("gui.createcityexpansioncore.chronicle."+key,values);
    }
    static Component txt(String text){return Component.literal(text);}
    WarChronicleScreen(Screen parent,UUID player,boolean shelf) {
        super(tr("title"));this.parent=parent;this.player=player;this.shelf=shelf;
    }
    static void open(Screen parent,UUID player,UUID war,boolean shelf){
        var client=Minecraft.getInstance();
        if(client.player==null)return;
        var scene=new WarChronicleScreen(parent,player==null?client.player.getUUID():player,shelf);
        if (parent instanceof SocialHubScreen hub) hub.suspendForChild();
        PolishedWorldMapScreen.switchToolOrScreen(parent,scene);
        scene.request(war,0);
    }
    private void request(UUID focus,int index){
        send(new Request(++serial,player,filter,focus,index));
    }
    private void send(Request request) {
        pending=request;
        since=Util.getMillis();
        PacketDistributor.sendToServer(request);
    }
    static Request retry(Request previous) {
        return new Request(++serial,previous.player(),previous.state(),previous.war(),previous.page());
    }
    boolean expects(Reply reply) {
        return pending!=null && pending.token()==reply.token() && pending.player().equals(reply.page().player());
    }
    public static void accept(Reply reply) {
        if(PolishedWorldMapScreen.foreground(Minecraft.getInstance().screen) instanceof WarChronicleScreen s
                && s.expects(reply))s.display(reply.page());
    }
    void display(Page p){
        page=p;pending=null;offset=0;opened=Util.getMillis();
        selected=p.awards().isEmpty()?Medal.ASSAULT:p.awards().getFirst().medal();
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){PolishedWorldMapScreen.switchToolOrScreen(this,parent);}
    @Override public boolean mouseClicked(double x,double y,int b){
        if(b==0)for(var hit:hits)if(hit.rect().contains(x,y)){
            CommunityFx.sound("click");hit.action().run();return true;
        }
        return super.mouseClicked(x,y,b);
    }
    private void label(Component c,int x,int y,int w,int color,boolean center){
        if(w<=4)return;
        String s=WorldMapChrome.fit(font,c,w);
        if(font.width(c)>w && mx>=x && mx<x+w && my>=y-1 && my<=y+10)hover=c;
        g.drawString(font,s,x+(center?(w-font.width(s))/2:0),y,color,false);
    }
    private void button(int x,int y,int w,Component label,boolean primary,Runnable action) {
        var r=new Rect(x,y,w,19);
        boolean over=r.contains(mx,my);
        control(g,r,false,over,action!=null,primary);
        label(label,x+3,y+6,w-6,action==null?MUTED:over?ACCENT:TEXT,true);
        if(action!=null)hits.add(new Hit(r,action));
    }
    private void slab(int x,int y,int w,int h){
        WorldMapChrome.rounded(g,x,y,w,h,4,EDGE);
        WorldMapChrome.rounded(g,x+1,y+1,w-2,h-2,3,INSET);
    }
    private void title(Component c,int x,int y,int w,int color){
        float s=font.width(c)*1.5<=w?1.5f:1;
        g.pose().pushPose();g.pose().translate(x+w/2f,y,0);g.pose().scale(s,s,1);
        String line=WorldMapChrome.fit(font,c,(int)(w/s));
        g.drawString(font,line,-font.width(line)/2,0,color,false);g.pose().popPose();
        if(font.width(c)>w && mx>x && mx<x+w && my>=y && my<y+14)hover=c;
    }
    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partial){
        g=graphics;mx=mouseX;my=mouseY;hits.clear();hover=null;
        int w=Math.min(width-26,750),h=Math.min(height-26,402),x=(width-w)/2,y=(height-h)/2;
        g.fill(0,0,width,height,0x990c0906);
        panel(g,x-7,y-7,w+14,h+14);
        WarMotion.draw(g,WarMotion.Mark.MEDAL,x+11,y+10);
        int half=Math.min(88,(w-54)/4);
        label(tr("title"),x+26,y+6,w-60-half*2,ACCENT,false);
        button(x+w-30-half*2,y,half,tr("paper"),!shelf,()->shelf=false);
        button(x+w-26-half,y,half,tr("medals"),shelf,()->shelf=true);
        button(x+w-22,y,22,txt("×"),false,this::onClose);
        if(pending!=null || page==null){
            boolean late=Util.getMillis()-since>=3000;
            label(tr(late?"late":"loading"),x,y+h/2-12,w,MUTED,true);
            var previous=pending;
            if(late && previous!=null)button(x+w/2-55,y+h/2+6,110,tr("retry"),true,()->{
                if (pending==previous) send(retry(previous));
            });
        }else{
            if(shelf)caseView(x,y+24,w,h-24);else news(x,y+24,w,h-24);
            long elapsed=Util.getMillis()-opened;
            if(!CommunityFx.reduced && elapsed<240)
                g.fill(x,y+23,x+w,y+h,((int)(96*(240-elapsed)/240)<<24)|(SURFACE&0xffffff));
        }
        if(hover!=null)g.renderTooltip(font,font.split(hover,Math.min(w-12,280)),mx,my);
        g=null;
    }
    private void switchState(UUID state){
        filter=state;request(null,0);
    }
    private void news(int x,int y,int w,int h) {
        var i=page.issue();
        int bottom=y+h-19;
        if(i==null){
            WarMotion.draw(g,WarMotion.Mark.FLAG,x+w/2,y+h/2-31);
            title(tr("empty"),x,y+h/2-12,w,CREAM);
            label(tr("empty_note"),x,y+h/2+9,w,MUTED,true);
            button(x,bottom,104,tr("world"),false,()->switchState(null));
            button(x+w-104,bottom,104,tr("medals"),true,()->shelf=true);
            return;
        }
        int head=Math.clamp(h/4,48,82);
        slab(x,y,w,head);
        g.fill(x+13,y,x+w-13,y+1,ACCENT);
        WarMotion.banner(g,x+12,y+head/2-8,COPPER,false);
        WarMotion.banner(g,x+w-33,y+head/2-8,JADE,true);
        var latest=i.events().getLast();
        var result=i.events().stream().filter(e->com.example.examplemod.city.WarEpilogue.decision(e.kind())).findFirst().orElse(null);
        Component headline;
        if(i.transferred()>0 && i.from()!=null)headline=tr("border",i.from().equals(i.a())?i.second():i.first(),i.transferred());
        else if(result==null)headline=tr(latest.kind().equals("DECLARE")?"challenge":"active",i.first(),i.second());
        else if(result.kind().equals("PEACE"))headline=tr("peace",i.first(),i.second());
        else headline=tr("won",i.name(result.state()),i.a().equals(result.state())?i.second():i.first());
        label(tr("edition",page.total()-page.index(),DATE.format(Instant.ofEpochMilli(i.stamp()))),x+38,y+head/2-20,w-76,ACCENT,true);
        title(headline,x+37,y+head/2-7,w-74,CREAM);
        label(tr("facts",i.captures(),i.repelled(),i.roll().size()),x+8,y+head/2+11,w-16,MUTED,true);
        int t=y+head+4,ch=bottom-t-4,l=(w-4)*54/100,r=x+l+4,rw=w-l-4;
        slab(x,t,l,ch);slab(r,t,rw,ch);
        label(tr("events"),x+10,t+7,l-18,ACCENT,false);
        int rows=i.events().size(),row=(ch-23)/rows;
        for(int k=0;k<rows;k++) {
            var e=i.events().get(k);
            int cy=t+21+row*k+row/2;
            if(k+1<rows)g.fill(x+11,cy,x+12,cy+row,EDGE);
            int ink=i.a().equals(e.state())?COPPER:i.b().equals(e.state())?JADE:ACCENT;
            g.fill(x+9,cy-2,x+14,cy+3,ink);
            boolean full=l>=262;
            int space=full?76:38;
            String time=CLOCK.format(Instant.ofEpochMilli(e.time()));
            label(txt(full?time:time.substring(0,5)),x+19,cy-4,space,MUTED,false);
            var what=e.kind().equals("DECLARE")?tr("declared"):
                    WarCeremony.tr("moment."+e.kind().toLowerCase(Locale.ROOT));
            if(e.state()!=null && Set.of("CAPTURE","LIBERATE","REPEL","REPULSE","ULTIMATUM").contains(e.kind()))
                what=WarCeremony.tr("by",what,i.name(e.state()));
            label(what,x+19+space,cy-4,l-26-space,TEXT,false);
        }
        int visible=Math.max(1,Math.min(5,(ch-24)/31));
        label(tr("roll"),r+9,t+7,rw-50,ACCENT,false);
        if(i.roll().isEmpty()) {
            WarMotion.draw(g,WarMotion.Mark.MEDAL,r+rw/2,t+ch/2-6);
            label(tr(i.end()>0?"no_new":"later"),r+6,t+ch/2+13,rw-12,MUTED,true);
        } else {
            if(i.roll().size()>visible)button(r+rw-49,t+3,45,txt((offset/visible+1)+"/"+Math.ceilDiv(i.roll().size(),visible)+" ›"),false,
                    ()->offset=offset+visible>=i.roll().size()?0:offset+visible);
            int count=Math.min(visible,i.roll().size()-offset);
            int rh=(ch-24)/Math.max(1,count);
            for(int j=0;j<count;j++){
                var m=i.roll().get(j+offset);int cy=t+22+rh*j+rh/2;
                var area=new Rect(r+4,cy-rh/2,rw-8,rh);
                if(area.contains(mx,my))WorldMapChrome.rounded(g,area.x(),area.y(),area.width(),area.height(),3,RAISED);
                hits.add(new Hit(area,()->{player=m.player();shelf=true;request(i.war(),page.index());}));
                var medal=Arrays.stream(Medal.values()).filter(v->(m.marks()&v.bit)!=0).findFirst().orElse(Medal.ASSAULT);
                ChronicleArt.draw(g,medal,r+20,cy,true,1);
                String name=m.name().isBlank()?"#"+m.player().toString().substring(0,6):m.name();
                label(txt(name+" · "+i.name(m.side())),r+38,cy-10,rw-45,CREAM,false);
                var award=tr("medal."+medal.key()).copy();
                if(Integer.bitCount(m.marks())>1)award.append("  +"+(Integer.bitCount(m.marks())-1));
                label(award,r+38,cy+2,rw-45,i.a().equals(m.side())?COPPER:JADE,false);
            }
        }
        button(x,bottom,24,txt("‹"),false,page.index()==0?null:()->request(null,page.index()-1));
        button(x+27,bottom,24,txt("›"),false,page.index()+1>=page.total()?null:()->request(null,page.index()+1));
        int col=(w-55-82-9)/3;
        button(x+55,bottom,col,tr("world"),filter==null,()->switchState(null));
        button(x+58+col,bottom,col,txt(i.first()),i.a().equals(filter),()->switchState(i.a()));
        button(x+61+2*col,bottom,col,txt(i.second()),i.b().equals(filter),()->switchState(i.b()));
        button(x+w-82,bottom,82,tr(page.report()?"report":"archive"),false,page.report()?()->WarCampaignScreen.showReport(i.war(),this):null);
    }
    private void caseView(int x,int y,int w,int h){
        String name=page.name();
        if(minecraft.player!=null && minecraft.player.getUUID().equals(player))name=minecraft.player.getGameProfile().getName();
        if(name.isBlank())name="#"+player.toString().substring(0,6);
        label(tr("owner",name),x+4,y+5,w/2-5,CREAM,false);
        label(tr("totals",page.tours(),page.awards().size()),x+w/2,y+5,w/2-4,ACCENT,true);
        int detail=h>=255?71:57;
        int tile=(h-24-detail)/2;
        int base=y+20;
        var earned=new EnumMap<Medal,Award>(Medal.class);
        for(var a:page.awards())earned.put(a.medal(),a);
        for(var medal:Medal.values()){
            int k=medal.ordinal(),l=x+(w+4)*(k%4)/4,r=x+(w+4)*(k%4+1)/4-4;
            int t=base+tile*(k/4),size=tile-4;
            var area=new Rect(l,t,r-l,size);
            boolean on=selected==medal,over=area.contains(mx,my),got=earned.containsKey(medal);
            control(g,area,on,over,true,false);
            if(got)g.fill(l+9,t,r-9,t+1,JADE);
            int bob=over && !CommunityFx.reduced?-1:0;
            float scale=Math.clamp((size-19)/27f,.65f,2.4f);
            ChronicleArt.draw(g,medal,(l+r)/2,t+(size-13)/2+bob,got,scale);
            label(tr("medal."+medal.key()),l+3,t+size-13,r-l-6,got?CREAM:MUTED,true);
            hits.add(new Hit(area,()->selected=medal));
        }
        int t=base+tile*2;
        slab(x,t,w,y+h-t);
        var grant=earned.get(selected);
        label(tr("medal."+selected.key()),x+10,t+7,w-134,ACCENT,false);
        label(tr("rule."+selected.key()),x+10,t+(detail>60?26:21),w-20,TEXT,false);
        int bottom=y+h-24;
        if(grant!=null) {
            label(tr("origin",DATE.format(Instant.ofEpochMilli(grant.date())),grant.state(),grant.rival()),
                    x+10,bottom+6,w-119,JADE,false);
            button(x+w-103,bottom,96,tr("source"),true,()->{filter=null;shelf=false;request(grant.war(),0);});
        } else {
            label(selected==Medal.VETERAN?tr("progress",Math.min(3,page.tours())):tr("locked"),
                    x+10,bottom+7,w-20,MUTED,false);
        }
        if(minecraft.player!=null && !player.equals(minecraft.player.getUUID()))
            button(x+w-107,t+2,101,tr("mine"),false,()->{player=minecraft.player.getUUID();request(null,page.index());});
    }
}
