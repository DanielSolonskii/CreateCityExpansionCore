package com.example.examplemod.client.screen;
import com.example.examplemod.client.WarIntelClient;

import com.example.examplemod.city.*;
import com.example.examplemod.city.WarSettlement.*;
import com.example.examplemod.city.WarView.*;
import com.example.examplemod.network.CampaignNetwork.*;
import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.example.examplemod.client.screen.CommunityStyle.*;

/** A signed proposal has one direction. Editing always produces a new revision, never an acceptance. */
public final class WarCampaignScreen extends Screen {
    private static final int PAPER=0xffffebc2, RED=0xffff967a, GREEN=0xff87d8b8;
    private static final int[] COLOURS={0xffdb9c54,0xff64b99c};
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM.yyyy  HH:mm").withZone(WarCampaign.TIME_ZONE);
    private static long serial;
    private final Screen parent;
    private final UUID war;
    private final CityPlot inspect;
    private WarView view;
    private Battle battle;
    private WarCampaign.Page report;
    private WarReport finale;
    private View borders;
    private Plan plan;
    private String validity;
    private List<Change> changes=List.of();
    private int tab,scroll,rows,historyPages=1,historyIndex;
    private boolean awaiting,editing,typing,preview=true;
    private long token,sentAt,received;
    private Command confirm;
    private Terms draft,submitted;
    private Component difference;
    private long reviewSince;
    private String result="view";
    private ResourceLocation world;
    private final List<ResourceLocation> worlds=new ArrayList<>();
    private final Map<CityPlot,Cell> cells=new HashMap<>();
    private final Map<CityPlot,String> checks=new HashMap<>();
    private List<CityPlot> returns=List.of();
    private int returnIndex;
    private final List<Hot> buttons=new ArrayList<>();
    private record Hot(Rect r,Runnable action) {}
    private record Row(Component left,Component right,int color) {}
    private Rect map;
    private double cx,cz,unit,dragX,dragY;
    private boolean dragged,dragging;
    private int x,y,w,h,top,bottom,mx,my;
    private GuiGraphics g;
    private Component hover;
    private int member;
    private String numeric="";

    private WarCampaignScreen(Screen parent,UUID war,CityPlot plot,int tab) {
        super(tr("title")); this.parent=parent;this.war=war;inspect=plot;this.tab=tab;
    }
    static void open(Screen parent,WarView view,Battle b,boolean terms) {
        var next=new WarCampaignScreen(parent,b.id(),null,terms?3:0);
        next.view=view; next.battle=b;
        PolishedWorldMapScreen.switchToolOrScreen(parent,next);
        next.request(Command.VIEW,0);
    }
    /** Only the explicit /war report command opens a screen. Public news never changes focus. */
    public static void showReport(UUID id) {
        var client=Minecraft.getInstance();
        if(client.player==null || client.level==null)return;
        var parent=client.screen instanceof net.minecraft.client.gui.screens.ChatScreen?null:client.screen;
        showReport(id,parent);
    }
    static void showReport(UUID id,Screen parent) {
        var next=new WarCampaignScreen(parent,id,null,0);
        PolishedWorldMapScreen.switchToolOrScreen(parent,next);
        next.request(Command.VIEW,0);
    }
    static void history(Screen parent,CityPlot plot) {
        var screen=new WarCampaignScreen(parent,new UUID(0,0),plot,4);
        Minecraft.getInstance().setScreen(screen);
        screen.request(Command.VIEW,0);
    }
    private void request(Command command,int page) {
        if (awaiting || minecraft==null || minecraft.player==null) return;
        sentAt=Util.getMillis(); awaiting=true;token=++serial;
        Terms body=switch(command) {
            case ANNEX,PROPOSE -> draft;
            case ACCEPT -> borders.terms();
            default -> null;
        };
        submitted=command==Command.VIEW?null:draft;
        confirm=null;typing=false;
        if (inspect!=null) historyIndex=page;
        PacketDistributor.sendToServer(new Order(token,war,command,borders==null?0:borders.revision(),body,inspect,page));
    }
    public static void accept(Reply reply) {
        if (PolishedWorldMapScreen.foreground(Minecraft.getInstance().screen) instanceof WarCampaignScreen screen && screen.token==reply.token())
            screen.apply(reply);
    }
    private void apply(Reply packet) {
        boolean resolving=battle!=null && (!ended() || borders!=null && borders.until()>0);
        awaiting=false;received=Util.getMillis();
        view=packet.view();report=packet.page();changes=packet.changes();historyPages=packet.historyPages();
        battle=view.battles().stream().filter(b->b.id().equals(war)).findFirst().orElse(null);
        borders=packet.settlement();result=packet.result();
        difference=null;
        if("stale".equals(result) && submitted!=null && borders!=null){
            var current=borders.terms();
            difference=current==null?WarFeedback.tr("gone"):
                    submitted.equals(current)?WarFeedback.tr("recheck"):
                    WarFeedback.tr("replaced",name(submitted.from()),submitted.amount(),submitted.plots().size(),
                            name(current.from()),current.amount(),current.plots().size());
        }
        submitted=null;
        plan=null;validity=null;
        scroll=0;map=null;unit=0;dragging=false;confirm=null;typing=false;
        worlds.clear();cells.clear();checks.clear();
        returns=List.of();returnIndex=0;
        if (borders!=null) {
            var dims=new TreeSet<ResourceLocation>();
            for(var c:borders.cells()) {cells.put(c.plot(),c);dims.add(c.plot().dimension());}
            worlds.addAll(dims);
            boolean annex=borders.winner()!=null;
            UUID from=annex?borders.other(borders.winner()):own()!=null && battle!=null && battle.involves(own())?own():borders.a();
            draft=borders.terms()!=null?borders.terms():new Terms(from,0,List.of());
            editing=canWrite() && (annex || borders.proposedBy()==null);
            if(canWrite() && !battle.reparations()) {
                returns=borders.heritage().stream().filter(p->{
                    var c=cells.get(p);
                    return c!=null && !own().equals(c.owner())
                            && plan().check(new Terms(c.owner(),0,List.of(p))).equals("ok");
                }).sorted(Comparator.comparing(CityPlot::dimension).thenComparing(Comparator.naturalOrder())).toList();
            }
            world=!draft.plots().isEmpty()?draft.plots().getFirst().dimension():
                    dims.contains(view.dimension())?view.dimension():worlds.isEmpty()?view.dimension():worlds.getFirst();
        }
        var outcome=WarEpilogue.describe(battle,report,borders,own());
        finale=outcome==null?null:new WarReport(view,battle,report,borders,outcome,
                this::name,this::award,this::label,received);
        if(finale!=null) {
            if(resolving && "ok".equals(result))select(0);
            if(tab==0)WarCeremony.read(war);
        }
    }
    private UUID own(){return view==null?null:view.own();}
    private long now(){return view==null?0:view.updated()+Math.max(0,Util.getMillis()-received);}
    private boolean ended(){return battle!=null && battle.phase()==Phase.FINISHED;}
    private boolean canWrite() {
        return borders!=null && battle!=null && view.commander() && battle.involves(own())
                && (ended()?own().equals(borders.winner()) && borders.until()>now():battle.phase()!=Phase.OFFER);
    }
    static Component tr(String key,Object... values){
        return Component.translatable("gui.createcityexpansioncore.campaign."+key,values);
    }
    private static Component error(String key){return Component.translatable("gui.createcityexpansioncore.treaty.error."+key);}
    private static Component txt(String text){return Component.literal(text);}
    private String name(UUID id){
        var side=view==null || id==null?null:view.side(id);
        return side==null?tr("old").getString():side.name();
    }
    private static String time(long millis){
        long seconds=Math.max(0,millis)/1000;
        return String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);
    }
    private static String duration(long millis) {
        long minutes=Math.max(0,millis)/60_000;
        return tr("duration",minutes/1440,(minutes/60)%24,minutes%60).getString();
    }
    private static String date(long t){return DATE.format(Instant.ofEpochMilli(t));}
    private static Component coords(CityPlot p){return tr("coords",WarScreen.world(p.dimension()),p.centerX(),p.centerZ());}
    private void text(Component c,int x,int y,int width,int ink) {
        if(width<=4) return;
        var line=WorldMapChrome.fit(font,c,width);
        if (font.width(c)>width && mx>=x && mx<x+width && my>=y-1 && my<y+10) hover=c;
        g.drawString(font,line,x,y,ink,false);
    }
    private void box(int x,int y,int width,int height,int colour){WorldMapChrome.rounded(g,x,y,width,height,4,colour);}
    private void button(int x,int y,int width,Component label,boolean on,boolean primary,Runnable action){
        if (width<6) return;
        var r=new Rect(x,y,width,18);
        boolean over=r.contains(mx,my),enabled=action!=null && !awaiting;
        CommunityStyle.control(g,r,on,over,enabled,primary);
        String s=WorldMapChrome.fit(font,label,width-6);
        if (over && font.width(label)>width-6) hover=label;
        g.drawString(font,s,x+(width-font.width(s))/2,y+5,enabled?(on?ACCENT:TEXT):MUTED,false);
        if(enabled) buttons.add(new Hot(r,action));
    }
    private void select(int i){tab=i;scroll=0;typing=false;confirm=null;dragging=false;map=null;}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){
        if(confirm!=null) {confirm=null;scroll=0;return;}
        if(typing){typing=false;return;}
        PolishedWorldMapScreen.switchToolOrScreen(this,parent);
    }
    @Override public void tick(){
        if(awaiting && Util.getMillis()-sentAt>7500){awaiting=false;result="timeout";}
    }
    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partial) {
        g=graphics;mx=mouseX;my=mouseY;hover=null;buttons.clear();map=null;
        w=Math.min(815,width-12);h=Math.min(476,height-12);
        x=(width-w)/2;y=(height-h)/2;
        g.fill(0,0,width,height,0x990c0906);
        panel(g,x,y,w,h);
        x+=9;w-=18;y+=8;h-=16;
        int right=x+w;
        boolean finished=tab==0 && finale!=null && confirm==null;
        text(inspect!=null?tr("plot"):finished?tr("finale.heading"):tr("title"),x,y+5,Math.min(w/2,135),ACCENT);
        if(finished) {
            int margin=Math.min(138,font.width(tr("finale.heading"))+15);
            if(w>310)text(txt(date(report.end())),x+margin,y+5,w-margin-179,MUTED);
            button(right-170,y,78,WarChronicleScreen.tr("short"),false,false,
                    ()->WarChronicleScreen.open(this,null,war,false));
        } else if(battle!=null && w>360) {
            int margin=Math.min(138,font.width(tr("title"))+17);
            text(txt(name(battle.a())+"   /   "+name(battle.b())),x+margin,y+5,w-margin-98,TEXT);
        }
        button(right-88,y,62,tr("refresh"),false,false,()->request(Command.VIEW,0));
        button(right-22,y,22,txt("×"),false,false,this::onClose);
        top=y+24;bottom=y+h-24;
        if (confirm==null && inspect==null && !finished) {
            for(int i=0;i<4;i++) {
                int k=i,l=x+i*(w+3)/4,r=x+(i+1)*(w+3)/4-3;
                button(l,top,r-l,tr(i==3?(ended()?"borders":"terms"):"tab"+i),tab==i,false,()->select(k));
            }
            top+=24;
        } else if(inspect!=null) {
            text(coords(inspect),x,top+3,w,TEXT);top+=19;
        }
        if (confirm!=null) review();
        else if(inspect!=null) transfers();
        else if(battle==null || report==null) text(tr(awaiting?"loading":"unavailable"),x,top+10,w,MUTED);
        else switch(tab) {
            case 0 -> {if(finished)finalReport();else summary();}
            case 1 -> journal();
            case 2 -> soldiers();
            case 3 -> settlement();
        }
        if(confirm==null) {
            Component status=awaiting?tr("loading"):result.equals("view")?tr(tab==3?"use":inspect==null?"info":"memory"):
                    result.equals("timeout")?tr("timeout"):error(result);
            if(finished && !awaiting && (result.equals("view") || result.equals("ok"))) {
                var rival=battle.involves(own())?view.side(battle.other(own())):null;
                status=borders!=null && borders.until()>0?
                        (borders.until()>now()?tr("finale.until",date(borders.until())):tr("finale.refresh")):
                        rival!=null && rival.truceUntil()>now() && rival.truceUntil()<=report.end()+7L*86_400_000?
                        WarScreen.tr("campaign_arm",date(rival.truceUntil())):tr("finale.footer");
            }
            if(tab==3 && battle!=null && battle.reparations() && !awaiting && result.equals("view"))
                status=WarScreen.tr("cash_map");
            if(tab==3 && borders!=null && !awaiting && result.equals("view") && borders.until()>0) {
                long remaining=Math.max(0,borders.until()-now()+999)/1000;
                status=tr("deadline",date(borders.until()),String.format(Locale.ROOT,"%02d:%02d:%02d",
                        remaining/3600,(remaining/60)%60,remaining%60));
            }
            int room=w-65;
            if(tab==1 || inspect!=null) {
                int index=inspect!=null?historyIndex:report==null?0:report.index();
                int pages=inspect!=null?historyPages:report==null?1:report.pages();
                if(pages>1) {
                    room-=106;
                    button(x+room,bottom+5,21,txt("‹"),false,false,index>0?()->request(Command.VIEW,index-1):null);
                    text(txt((index+1)+" / "+pages),x+room+27,bottom+10,47,TEXT);
                    button(x+room+77,bottom+5,21,txt("›"),false,false,index+1<pages?()->request(Command.VIEW,index+1):null);
                }
            }
            if(difference!=null && "stale".equals(result))status=difference;
            text(status,x,bottom+10,room-4,result.equals("view")?MUTED:result.equals("ok")?GREEN:RED);
            button(right-61,bottom+5,61,tr("back"),false,false,this::onClose);
        }
        if (hover!=null) g.renderTooltip(font,font.split(hover,Math.min(290,width-28)),mx,my);
        g=null;
    }
    private void list(List<Row> lines,int left,int top,int width,int available) {
        int step=available>=192?23:19,capacity=Math.max(1,available/step);
        rows=Math.max(0,lines.size()-capacity);scroll=Math.clamp(scroll,0,rows);
        for(int i=0;i<capacity && i+scroll<lines.size();i++) {
            var r=lines.get(i+scroll);
            int yy=top+i*step;
            if(i%2==0) box(left,yy,width-3,step-1,INSET);
            int ww=Math.min(width*54/100,font.width(r.right()));
            int indent=6;
            if (width>235 && (tab==2 || tab==0) && confirm==null && inspect==null) {
                var icon=tab==2?switch(i+scroll) {
                    case 0 -> WarMotion.Mark.MEDAL;
                    case 1 -> WarMotion.Mark.TIMER;
                    case 2 -> WarMotion.Mark.FLAG;
                    case 3,4 -> WarMotion.Mark.SHIELD;
                    case 5 -> WarMotion.Mark.SWORDS;
                    default -> WarMotion.Mark.TARGET;
                }:null;
                if(icon!=null) {
                    g.pose().pushPose();
                    g.pose().translate(left+13,yy+step/2,0);
                    g.pose().scale(.75f,.75f,1);
                    WarMotion.draw(g,icon,0,0);
                    g.pose().popPose();
                    indent=27;
                }
            }
            text(r.left(),left+indent,yy+(step-9)/2,width-ww-indent-14,r.color());
            text(r.right(),left+width-ww-10,yy+(step-9)/2,ww+1,TEXT);
        }
        if(rows>0) {
            int length=Math.max(8,available*capacity/lines.size());
            int at=top+(available-length)*scroll/rows;
            g.fill(left+width-2,top,left+width,top+available,EDGE);
            g.fill(left+width-2,at,left+width,at+length,ACCENT);
        }
    }
    private void transfers() {
        var out=new ArrayList<Row>();
        for(var c:changes) out.add(new Row(txt((c.fromName().isBlank()?name(c.from()):c.fromName())+" → "+
                (c.toName().isBlank()?name(c.to()):c.toName())),
                tr(c.returned()?"byReturn":c.peace()?"byPeace":"byVictory",date(c.time())),ACCENT));
        if(out.isEmpty()) out.add(new Row(tr(awaiting?"loading":"unchanged"),txt(""),MUTED));
        list(out,x,top,w,bottom-top);
    }
    private void finalReport() {
        int height=bottom-top-23;
        rows=0;
        var tip=finale.draw(g,x,top,w,height,mx,my);
        if(tip!=null)hover=tip;
        int group=(w-8)/3;
        button(x,bottom-18,group,tr("finale.history"),false,false,()->select(1));
        button(x+group+4,bottom-18,group,tr("finale.people",report.soldiers().size()),false,false,()->select(2));
        boolean pending=borders!=null && borders.until()>now();
        boolean gained=borders!=null && borders.terms()!=null && !borders.terms().plots().isEmpty();
        var label=tr(pending && canWrite()?"finale.choose":gained?"finale.borders":"finale.map");
        button(x+2*group+8,bottom-18,w-2*group-8,label,false,true,borders==null?null:()->select(3));
    }
    private void summary() {
        int at=top;int room=bottom-top;
        int head=room>240?56:38;
        box(x,at,w,head,INSET);
        boolean victory=battle.winner()!=null;
        Component lead=victory?tr("won",name(battle.winner())):ended()?tr("finished"):tr("running");
        var rival=battle.involves(own())?view.side(battle.other(own())):null;
        boolean truce=rival!=null && rival.truceUntil()>now();
        WarMotion.draw(g,truce?WarMotion.Mark.SHIELD:victory?WarMotion.Mark.MEDAL:
                ended()?WarMotion.Mark.FLAG:WarMotion.Mark.SWORDS,x+19,at+head/2);
        text(lead,x+39,at+7,w-48,PAPER);
        text(tr("period",date(report.start()),duration((report.end()==0?now():report.end())-report.start())),x+39,at+21,w-48,MUTED);
        if(head>42) text(truce?WarScreen.tr("campaign_arm",date(rival.truceUntil())):
                tr(ended()?"normalGear":"gear"),x+39,at+36,w-48,truce || !ended()?GREEN:MUTED);
        at+=head+6;
        int area=borders==null || borders.terms()==null?0:borders.terms().plots().size();
        long value=battle.damages()+battle.fine()+battle.restoration();
        if (!victory && ended() && borders!=null && borders.terms()!=null) value=borders.terms().amount();
        var out=new ArrayList<Row>();
        if (room>275 && borders!=null && count(borders.a())+count(borders.b())>0) {
            UUID a=borders.a(),b=borders.b();
            int delta=ended() && borders.terms()!=null?(borders.terms().from().equals(a)?-area:area):0;
            int first=count(a)+delta,second=count(b)-delta;
            int split=Math.clamp((int)((long)w*first/Math.max(1,first+second)),0,w);
            text(txt(name(a)+"  ·  "+first),x,at+3,w/2-3,COLOURS[0]);
            String other=WorldMapChrome.fit(font,txt(name(b)+"  ·  "+second),w/2-3);
            text(txt(other),x+w-font.width(other),at+3,font.width(other)+1,COLOURS[1]);
            if (split>0) g.fill(x,at+15,x+split,at+18,COLOURS[0]);
            if (split<w) g.fill(x+split,at+15,x+w,at+18,COLOURS[1]);
            at+=25;
        }
        if(truce && head<=42) out.add(new Row(WarScreen.tr("arm.truce"),txt(date(rival.truceUntil())),GREEN));
        out.add(new Row(WarScreen.tr("goal"),WarScreen.tr(battle.reparations()?"action.reparations":"action.declare"),ACCENT));
        out.add(new Row(tr("wins"),tr("winsCount",report.captures(),report.returned()),ACCENT));
        out.add(new Row(tr("repelled"),txt(String.valueOf(report.repelled())),TEXT));
        if (ended()) {
            out.add(new Row(tr("added"),tr("area",area,area*2500),ACCENT));
            out.add(new Row(tr("payments"),tr("cash",value,battle.debt()),TEXT));
            if(borders!=null && borders.until()>now()) out.add(new Row(tr("settling"),txt(date(borders.until())),RED));
        }
        if(!report.soldiers().isEmpty()) {
            var best=report.soldiers().stream().max(Comparator.comparingLong(s->s.saves()*1_000_000L+
                    s.captures()*100_000L+s.stops()*80_000L+s.attack()+s.defence())).orElseThrow();
            out.add(new Row(award(best),txt(label(best)),GREEN));
        }
        out.add(new Row(ended()?tr("participants"):WarIntelClient.tr("own"),txt(String.valueOf(report.soldiers().size())),TEXT));
        list(out,x,at,w,bottom-at-24);
        button(x,bottom-18,(w-5)/2,tr("tab2"),false,false,()->select(2));
        button(x+(w+5)/2,bottom-18,w-(w+5)/2,tr(ended()?"borders":"terms"),false,true,()->select(3));
    }
    private void journal() {
        var out=new ArrayList<Row>();
        long day=Long.MIN_VALUE;
        for(var e:report.events()) {
            long d=WarCampaign.day(e.time());
            if(d!=day){
                day=d;
                int a=0,b=0,stops=0;
                for(var entry:report.days()) if (entry.date()==day) {
                    if(battle.a().equals(entry.state())) a=entry.captures();else b=entry.captures();
                    stops+=entry.repelled();
                }
                out.add(new Row(txt(date(e.time()).substring(0,10)),tr("day",a,b,stops),ACCENT));
            }
            var event=switch(e.kind()){
                case "LIBERATE"->tr("liberate");
                case "REPEL"->tr("repel");
                default->WarScreen.tr("log."+e.kind().toLowerCase(Locale.ROOT));
            };
            var who=e.state()==null?"":"  ·  "+name(e.state());
            out.add(new Row(txt(date(e.time()).substring(12)+"   "+event.getString()+who),
                    e.plot()==null?txt(""):coords(e.plot()),TEXT));
        }
        list(out,x,top,w,bottom-top);
    }
    private String label(WarCampaign.Soldier s) {return s.name().isBlank()?tr("member").getString():s.name();}
    private Component award(WarCampaign.Soldier s) {
        return tr("award."+(s.saves()>0?"saviour":s.returns()>0?"return":s.stops()>0?"wall":s.captures()>0?"attack":
                s.artillery()>0?"gun":s.attack()+s.defence()>=600_000?"veteran":"member"));
    }
    private void soldiers() {
        var people=report.soldiers();
        if(people.isEmpty()){text(ended()?tr("empty"):WarIntelClient.tr("classified"),x,top+12,w,MUTED);return;}
        member=Math.clamp(member,0,people.size()-1);
        int column=w*37/100;
        int cap=Math.max(1,(bottom-top-21)/21);
        text(ended()?tr("byTime",people.size()):WarIntelClient.tr("own"),x,top+3,column-3,ACCENT);
        rows=Math.max(0,people.size()-cap); scroll=Math.clamp(scroll,0,rows);
        for(int i=0;i<cap && i+scroll<people.size();i++) {
            int index=scroll+i;
            var soldier=people.get(index);
            button(x,top+20+i*21,column-7,txt(label(soldier)),index==member,false,()->member=index);
        }
        var s=people.get(member);
        var out=new ArrayList<Row>();
        out.add(new Row(award(s),txt(name(s.side())),ACCENT));
        out.add(new Row(tr("times"),txt(time(s.attack())+" / "+time(s.defence())),TEXT));
        out.add(new Row(tr("captures"),txt(s.captures()+" / "+s.returns()),TEXT));
        out.add(new Row(tr("defences"),txt(s.stops()+" / "+s.saves()),GREEN));
        out.add(new Row(tr("assists"),txt(String.valueOf(s.assists())),TEXT));
        out.add(new Row(tr("kills"),txt(s.kills()+" / "+s.losses()),TEXT));
        out.add(new Row(tr("artillery"),txt(String.valueOf(s.artillery())),TEXT));
        int pos=scroll,count=rows;
        scroll=0; list(out,x+column,top,w-column,bottom-top);scroll=pos;rows=count;
    }
    private Plan plan() {
        if(plan==null) plan=borders.prepare();
        return plan;
    }
    private void update(Terms next) {
        if(!next.equals(draft)) checks.clear();
        draft=next;validity=null;result="view";
    }
    private void selectReturn() {
        if(!canWrite() || !editing || returns.isEmpty())return;
        var p=returns.get(returnIndex++%returns.size());
        update(new Terms(cells.get(p).owner(),0,List.of(p)));
        world=p.dimension();cx=p.plotX()+.5;cz=p.plotZ()+.5;
        unit=Math.clamp(map==null?18:map.height()/7,9,36);
        typing=false;preview=true;
    }
    private void review(Command op){confirm=op;typing=false;scroll=0;map=null;reviewSince=Util.getMillis();}
    private int count(UUID side) {
        return plan().count(side);
    }
    private void review(){
        var choice=confirm==Command.WAIVE?new Terms(draft.from(),0,List.of()):draft;
        int n=choice.plots().size();
        box(x,top,w,32,INSET);
        WarFeedback.stamp(g,x+w-14,top+12,Util.getMillis()-reviewSince,confirm==Command.PROPOSE?ACCENT:RED);
        text(tr("confirm."+confirm.name().toLowerCase(Locale.ROOT)),x+7,top+6,w-34,PAPER);
        text(tr(confirm==Command.PROPOSE?"signature":confirm==Command.WAIVE?"noLand":
                confirm==Command.REJECT || confirm==Command.WITHDRAW?"continue":"binding"),x+7,top+18,w-14,RED);
        var summary=new ArrayList<Row>();
        UUID from=choice.from(),to=borders.other(from);
        if(choice.white()) summary.add(new Row(tr(ended()?"noLand":"white"),txt(""),ACCENT));
        else {
            boolean give=from.equals(own());
            summary.add(new Row(WarFeedback.tr(give?"give":"get"),txt(name(give?to:from)),give?RED:GREEN));
            if(choice.amount()>0)summary.add(new Row(WarFeedback.tr("transfer"),tr("money",choice.amount()),TEXT));
            if(n!=0)summary.add(new Row(tr(n==1 && borders.heritage().contains(choice.plots().getFirst())?"reclaim":"added"),
                    tr("area",n,n*2500),TEXT));
            if(borders.restitution(choice) && cells.get(choice.plots().getFirst()).controller().equals(from))
                summary.add(new Row(tr("consent"),tr("free"),GREEN));
            if(n>0){
                summary.add(new Row(txt(name(from)),tr("shift",count(from),count(from)-n),RED));
                summary.add(new Row(txt(name(to)),tr("shift",count(to),count(to)+n),GREEN));
            }
        }
        if(ended()) summary.add(new Row(tr("payments"),tr("cash",battle.damages()+battle.fine()+battle.restoration(),battle.debt()),TEXT));
        else if(choice.amount()>0 && from.equals(own()))
            summary.add(new Row(tr("treasury"),tr("money",borders.treasury()),TEXT));
        var old=borders.terms();
        if(confirm==Command.PROPOSE && old!=null && !old.equals(choice)){
            if(!old.from().equals(from) && !choice.white())summary.add(0,new Row(WarFeedback.tr("payer"),txt(name(from)),ACCENT));
            if(choice.amount()!=old.amount())summary.add(0,new Row(WarFeedback.tr("amount"),
                    txt(old.amount()+" → "+choice.amount()+" CR"),ACCENT));
            if(!choice.plots().equals(old.plots())){
                long same=choice.plots().stream().filter(old.plots()::contains).count();
                summary.add(0,new Row(WarFeedback.tr("landDelta"),txt("+"+(n-same)+"  /  −"+(old.plots().size()-same)),ACCENT));
            }
        }
        for(int i=0;i<n;i++) summary.add(new Row(tr("cell",i+1),coords(choice.plots().get(i)),TEXT));
        list(summary,x,top+37,w,bottom-top-37);
        button(x,bottom+5,(w-5)/2,tr("back"),false,false,()->{confirm=null;scroll=0;});
        var verb=switch(confirm){
            case PROPOSE -> WarFeedback.tr("offer");
            case ACCEPT -> WarFeedback.tr("sign");
            default -> tr(confirm.name().toLowerCase(Locale.ROOT));
        };
        button(x+(w+5)/2,bottom+5,w-(w+5)/2,canWrite()?verb:tr("finale.refresh"),false,true,
                canWrite()?()->request(confirm,0):null);
    }
    private void settlement(){
        if(borders==null) {text(tr("noMap"),x,top+6,w,MUTED);return;}
        int panel=Math.clamp(w*38/100,Math.min(w/2,179),284);
        int right=x+w-panel;
        int leftWidth=right-x-6;
        int floor=bottom-22;
        boolean write=canWrite();
        boolean editor=write && editing;
        int controls=top;
        boolean cash=battle.reparations();
        boolean quick=editor && !cash && !returns.isEmpty() && (draft.white() || draft.amount()==0
                && draft.plots().size()==1 && returns.contains(draft.plots().getFirst()));
        int group=quick?(leftWidth-6)/3:(leftWidth-4)/2;
        button(x,controls,cash?leftWidth:group,WarScreen.world(world),false,false,worlds.size()>1?()->{
            world=worlds.get((worlds.indexOf(world)+1)%worlds.size());unit=0;
        }:null);
        if(!cash) button(x+group+3,controls,quick?group:leftWidth-group-3,
                tr(quick?(preview?"newLine":"oldLine"):(preview?"after":"before")),preview,false,()->preview=!preview);
        if(quick) button(x+2*group+6,controls,leftWidth-2*group-6,tr("restore",returns.size()),false,true,this::selectReturn);
        map=new Rect(x,top+21,leftWidth,Math.max(28,floor-top-51));
        box(map.x(),map.y(),map.width(),map.height(),INSET);
        if(unit==0) fit();
        drawCells();
        var over=mousePlot();
        var cell=cells.get(over);
        int line=map.bottom()+4;
        if (cash) {
            text(WarScreen.tr("cash_return"),x,line,leftWidth,ACCENT);
            text(cell==null?WarScreen.tr("cash_legend"):tr("owners",name(cell.owner()),name(cell.controller())),x,line+11,leftWidth,MUTED);
        } else if(cell==null) {
            text(tr(quick?"heritageKey":"legend"),x,line,leftWidth,ACCENT);
            text(tr(quick && !ended()?"heritageHint":"legend2"),x,line+11,leftWidth,MUTED);
        } else {
            String reason=check(over);
            text(tr("owners",name(cell.owner()),name(cell.controller())),x,line,leftWidth,TEXT);
            var why=draft.plots().contains(over)?tr("chosen"):reason.equals("ok")?
                    tr(borders.heritage().contains(over)?"reclaim":"possible"):error(reason);
            text(txt("X "+over.centerX()+"   Z "+over.centerZ()+"  ·  "+why.getString()),x,line+11,leftWidth,
                    reason.equals("ok")?GREEN:RED);
        }
        box(right,top,panel,floor-top-3,INSET);
        int l=right+6, col=panel-12, at=top+6;
        boolean offer=borders.proposedBy()!=null;
        UUID from=draft.from(),to=borders.other(from);
        int n=draft.plots().size();
        boolean compact=floor-top<181;
        text(ended()?tr(borders.until()>now()?"settling":"legal"):offer?
                editing?tr("editTerms"):tr("author",name(borders.proposedBy())):tr("peace"),l,at,col,ACCENT);at+=compact?12:17;
        Component direction=write?WarFeedback.tr(from.equals(own())?"giveTo":"getFrom",name(from.equals(own())?to:from)):
                txt(name(from)+" → "+name(to));
        if(editor && !ended()){
            button(l,at,col,font.width(direction)+25>col?tr("payer",name(from)):direction.copy().append("  ⇄"),false,false,
                    ()->{typing=false;update(new Terms(to,draft.amount(),List.of()));});
            at+=21;
        }else {
            text(font.width(direction)>col?tr("recipient",name(to)):direction,l,at,col,TEXT);at+=compact?12:16;
        }
        int a=count(from),b=count(to);
        text(battle.reparations()?WarScreen.tr("cash_only"):tr("choice",n,borders.limit(from),2500*n),l,at,col,PAPER);
        at+=compact?12:16;
        if(!cash) for(int i=0;i<2;i++){
            UUID id=i==0?from:to;
            int ink=COLOURS[id.equals(borders.a())?0:1];
            String value=i==0?a+" → "+(a-n):b+" → "+(b+n);
            int end=l+col-font.width(value);
            g.fill(l,at,l+4,at+8,ink);
            text(txt(name(id)),l+8,at,end-l-12,TEXT);
            g.drawString(font,value,end,at,ink,false);
            at+=compact?11:14;
        }
        if(!cash && !compact && a+b>0){
            int cut=(int)((long)col*(a-n)/Math.max(1,a+b));
            if(cut>0)g.fill(l,at,l+cut,at+3,COLOURS[from.equals(borders.a())?0:1]);
            if(cut<col)g.fill(l+cut,at,l+col,at+3,COLOURS[to.equals(borders.a())?0:1]);
            at+=10;
        }
        if(ended()) {
            text(tr("cost",battle.winner()==null?draft.amount():battle.damages()+battle.fine()+battle.restoration()),l,at,col,ACCENT);
            at+=compact?12:16;
            text(tr("debt",battle.debt()),l,at,col,MUTED);
            at+=compact?12:16;
        } else {
            if(editor) {
                button(l,at,col,typing?txt(numeric+"▏ CR"):tr("amount",draft.amount()),typing,false,()->{
                    typing=!typing;numeric="";
                });
                at+=21;
            } else {
                text(draft.white()?tr("white"):tr("cost",draft.amount()),l,at,col,GREEN);
                at+=15;
            }
            if(write && (typing || draft.amount()>0 && from.equals(own()))) {
                text(tr("funds",borders.treasury()),l,at,col,MUTED);at+=compact?11:15;
            }
        }
        if(at+10<floor-25) text(cash?WarScreen.tr("cash_hint"):tr(a+b==0?"noState":editor?(ended()?"permanent":typing?"enter":"direction"):
                ended()?"closed":"read"),l,at,col,MUTED);
        at+=18;
        if (at+29<floor-25 && n>0) {
            g.fill(l,at,l+col,at+1,EDGE);
            at+=7;
            for (int i=0;i<n && at+11<floor-25;i++,at+=12) {
                var p=draft.plots().get(i);
                text(txt((i+1)+"   "+coords(p).getString()),l,at,col,ACCENT);
            }
        }
        if(editor && floor-25>=at) {
            button(l,floor-25,col,tr("reset"),false,false,()->{
                typing=false;update(new Terms(from,0,List.of()));
            });
        }
        if(!write){
            button(x,floor+3,w,tr(ended()?"tab0":"read"),false,false,()->select(0));return;
        }
        int gap=4;
        if(editor) {
            boolean annex=ended();
            if(validity==null)validity=plan().check(draft);
            String valid=validity;
            boolean ready="ok".equals(valid) && (annex?n>0:!draft.equals(borders.terms()));
            if(annex || offer)
                button(x,floor+3,leftWidth,tr(annex?"waive":"original"),false,false,()->{
                    if(annex) review(Command.WAIVE);
                    else {editing=false;typing=false;update(borders.terms());}
                });
            else button(x,floor+3,leftWidth,tr("white"),false,false,()->{
                update(new Terms(own(),0,List.of()));review(Command.PROPOSE);
            });
            button(right,floor+3,panel,!valid.equals("ok")?error(valid):tr(annex?"annex":offer?"counter":"propose"),
                    false,true,ready?()->review(annex?Command.ANNEX:Command.PROPOSE):null);
        }else if(offer) {
            boolean mine=own().equals(borders.proposedBy());
            int mid=(w+gap)/(mine?2:3);
            button(x,floor+3,mid-gap,tr(mine?"withdraw":"reject"),false,false,()->review(mine?Command.WITHDRAW:Command.REJECT));
            button(x+mid,floor+3,mid-gap,tr(mine?"edit":"counter"),false,false,()->editing=true);
            if(!mine)button(x+2*mid,floor+3,w-2*mid,tr("accept"),false,true,()->review(Command.ACCEPT));
        }
    }

    private void fit(){
        int l=Integer.MAX_VALUE,t=l,r=Integer.MIN_VALUE,b=r;
        for(var p:cells.keySet()) if(p.dimension().equals(world)){
            l=Math.min(l,p.plotX());t=Math.min(t,p.plotZ());r=Math.max(r,p.plotX());b=Math.max(b,p.plotZ());
        }
        if(l>r) {unit=10;cx=cz=0;return;}
        cx=(l+r+1)*.5;cz=(t+b+1)*.5;
        unit=Math.clamp(Math.min((map.width()-10.0)/(r-l+1),(map.height()-10.0)/(b-t+1)),.00001,38);
    }
    private int gx(int plot){return map.x()+map.width()/2+(int)Math.round((plot-cx)*unit);}
    private int gz(int plot){return map.y()+map.height()/2+(int)Math.round((plot-cz)*unit);}
    private CityPlot mousePlot(){
        if(map==null || !map.contains(mx,my)) return null;
        return new CityPlot(world,(int)Math.floor(cx+(mx-map.x()-map.width()/2)/unit),
                (int)Math.floor(cz+(my-map.y()-map.height()/2)/unit));
    }
    private UUID future(Cell c) {
        return c==null?null:preview && draft.plots().contains(c.plot())?borders.other(draft.from()):c.owner();
    }
    private String check(CityPlot p) {
        if(draft.plots().contains(p))return "ok";
        return checks.computeIfAbsent(p,key->{
            var c=cells.get(key);
            if(c==null || c.kind()!=Kind.STATE)return "private";
            if(!c.owner().equals(draft.from()))return "owner";
            var test=new ArrayList<>(draft.plots());test.add(key);
            return plan().check(new Terms(draft.from(),draft.amount(),test));
        });
    }
    private void drawCells(){
        g.enableScissor(map.x(),map.y(),map.right(),map.bottom());
        var under=mousePlot();
        for (var c:cells.values()){
            var p=c.plot();
            if(!world.equals(p.dimension()))continue;
            int px=p.plotX(),pz=p.plotZ();
            int a=gx(px),b=gz(pz),r=Math.max(a+1,gx(px+1)),d=Math.max(b+1,gz(pz+1));
            if(a>map.right() || b>map.bottom() || r<map.x() || d<map.y()) continue;
            var owner=future(c);
            boolean first=borders.a().equals(owner),chosen=draft.plots().contains(p);
            int colour=COLOURS[first?0:1];
            g.fill(a,b,r,d,chosen && preview?0xffab7f36:first?0xff694c35:0xff305449);
            if(!c.owner().equals(c.controller()) && !(chosen && preview) && unit>=4) {
                int ink=c.controller().equals(borders.a())?0xb7e5a56d:0xb76ad9b7;
                for(int v=b;v<d;v+=5) g.fill(a,v,r,Math.min(d,v+2),ink);
            }
            if(unit>=5){
                g.renderOutline(a,b,r-a,d-b,0x55221c15);
                if(c.kind()!=Kind.STATE) {
                    int xx=(a+r)/2,zz=(b+d)/2;
                    g.fill(xx-2,zz-2,xx+2,zz+2,PAPER);
                }
                if(!owner.equals(future(cells.get(p.offset(-1,0)))))g.fill(a,b,a+1,d,colour);
                if(!owner.equals(future(cells.get(p.offset(1,0)))))g.fill(r-1,b,r,d,colour);
                if(!owner.equals(future(cells.get(p.offset(0,-1)))))g.fill(a,b,r,b+1,colour);
                if(!owner.equals(future(cells.get(p.offset(0,1)))))g.fill(a,d-1,r,d,colour);
                if(chosen || p.equals(under) || editing && !battle.reparations() && check(p).equals("ok"))
                    g.renderOutline(a+1,b+1,r-a-2,d-b-2,p.equals(under)?0xffffffff:chosen?0xffffe39b:0xffe6b353);
                if(!chosen && borders.heritage().contains(p) && unit>=7) {
                    int xx=(a+r)/2,zz=(b+d)/2;
                    g.fill(xx-2,zz-2,xx+3,zz+3,INSET);
                    g.fill(xx-1,zz,xx+2,zz+1,HistoricAtlas.GOLD);
                    g.fill(xx,zz-1,xx+1,zz+2,HistoricAtlas.GOLD);
                }
                if (chosen && unit>=15 && preview) {
                    String index=Integer.toString(draft.plots().indexOf(p)+1);
                    g.drawString(font,index,(a+r-font.width(index))/2,(b+d-8)/2,PAPER,true);
                }
            }
        }
        g.disableScissor();
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){
        if(map!=null && map.contains(x,y)){
            double old=unit;
            unit=Math.clamp(unit*Math.pow(1.35,dy),.00001,65);
            cx+=(x-map.x()-map.width()/2)*(1/old-1/unit);
            cz+=(y-map.y()-map.height()/2)*(1/old-1/unit);
            return true;
        }
        scroll=Math.clamp(scroll-(int)Math.signum(dy)*2,0,rows);
        return true;
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(awaiting) return true;
        if(button==0)for(var h:buttons)if(h.r.contains(x,y)){h.action.run();return true;}
        if(map!=null && map.contains(x,y)) {
            typing=false;
            if(button==1){fit();return true;}
            dragX=x;dragY=y;dragging=true;dragged=false;return true;
        }
        return super.mouseClicked(x,y,button);
    }
    @Override public boolean mouseDragged(double x,double y,int b,double dx,double dy){
        if(map!=null && dragging) {
            if(Math.hypot(x-dragX,y-dragY)>2) dragged=true;
            if(dragged){cx-=dx/unit;cz-=dy/unit;}
            return true;
        }
        return false;
    }
    @Override public boolean mouseReleased(double x,double y,int button){
        if(dragging && map!=null){
            dragging=false;mx=(int)x;my=(int)y;
            var p=mousePlot();
            if(!dragged && canWrite() && editing && !battle.reparations() && p!=null && cells.containsKey(p)) {
                var picks=new ArrayList<>(draft.plots());
                if(!picks.remove(p)){
                    String reason=check(p);
                    if(!reason.equals("ok")){result=reason;return true;}
                    picks.add(p);
                }
                update(new Terms(draft.from(),draft.amount(),picks));preview=true;
            }
            return true;
        }
        return false;
    }
    @Override public boolean charTyped(char c,int modifiers) {
        if(typing && c>='0' && c<='9' && numeric.length()<10) {
            String next=numeric+c;
            long coins=Long.parseLong(next);
            if(coins<=WarSettlement.MAX_AMOUNT){numeric=next;update(new Terms(draft.from(),coins,draft.plots()));}
            return true;
        }
        return false;
    }
    @Override public boolean keyPressed(int code,int scan,int mods){
        if(typing) {
            if(code==259) {
                numeric=numeric.isEmpty()?"":numeric.substring(0,numeric.length()-1);
                update(new Terms(draft.from(),numeric.isEmpty()?0:Long.parseLong(numeric),draft.plots()));
            }
            if(code==257 || code==335 || code==256) typing=false;
            return true;
        }
        return super.keyPressed(code,scan,mods);
    }
}
