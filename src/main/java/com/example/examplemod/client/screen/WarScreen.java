package com.example.examplemod.client.screen;
import com.example.examplemod.client.WarIntelClient;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityGazette;
import net.minecraft.client.gui.components.EditBox;
import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarDominance;
import com.example.examplemod.city.WarView.*;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.screen.WarMotion.Mark;
import com.example.examplemod.client.WarClient;
import com.example.examplemod.client.map.WarFrontGeometry;
import com.example.examplemod.client.map.WarFrontOverlay;
import com.example.examplemod.client.map.WarPalette;
import com.example.examplemod.client.screen.AllianceLayout.Rect;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WarPresentation.*;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** Server snapshots drive every state, including presence, elapsed time and contested cells. */
public final class WarScreen extends Screen {
    private enum Tab {
        FRONT(Icon.ALLIANCE), LOG(Icon.RECEIPT), WARS(Icon.STATISTICS), RULES(Icon.PROJECTS);
        final Icon icon;
        Tab(Icon icon) { this.icon=icon; }
    }
    private record Hit(Rect rect, Rect clip, Runnable action) {}
    private record Order(Action action, UUID war, long revision, UUID opponent, long readyAt, Quote quote) {}
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM · HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final int WARN=0xfff0a884, OK=0xffb5d796;
    private static final String[] RULES={"budget","offline","return","quiet","armistice","start","refusals","policy","goals","time","cell","zone","hold","contest","safety","equipment","win",
            "advantage","blockade","ultimatum",
            "peace","control","annex","cost","restore"};
    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private final CommunityUnderline underline = new CommunityUnderline();
    private final SocialHubIcons.HoverMotion motion = new SocialHubIcons.HoverMotion();
    private AllianceLayout layout;
    private WarView view;
    private ResourceLocation dimension;
    private List<Side> sides=List.of();
    private UUID selected, archive,cityScope;
    private Battle battle;
    private Tab tab=Tab.FRONT;
    private Order order;
    private EditBox address;
    private long opened, noticeUntil, now, sentAt, sentToken;
    private String notice="";
    private boolean sent, first=true;
    private int scroll, limit, sidebarScroll, sidebarLimit;
    private Rect clip;
    private double mx,my;

    public WarScreen(Screen parent) { this(parent,null); }
    WarScreen(Screen parent,UUID selected) {
        super(tr("title"));
        this.parent=parent;
        this.selected=selected;
    }

    static Component tr(String key,Object... values) {
        return Component.translatable("gui.createcityexpansioncore.war."+key, values);
    }
    private static String key(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }
    static Component phase(Battle b) {
        if(!b.field().status().isEmpty()) return tr("field."+b.field().status());
        return tr(rally(b)?"muster":"phase."+key(b.phase())); }
    private Side side(UUID id) { return view==null || id==null ? null : view.side(id); }
    private Component name(UUID id) { return side(id)==null ? tr("unknown") : Component.literal(side(id).name()); }
    private UUID own() { return view==null ? null : view.own(); }

    static Component world(ResourceLocation dimension) {
        return switch (dimension.toString()) {
            case "minecraft:overworld" -> Component.translatable("gui.createcityexpansioncore.world_map.dispatch.overworld");
            case "minecraft:the_nether" -> Component.translatable("gui.createcityexpansioncore.world_map.dispatch.nether");
            case "minecraft:the_end" -> Component.translatable("gui.createcityexpansioncore.world_map.dispatch.end");
            default -> Component.literal(dimension.toString());
        };
    }

    private static String money(long amount) {
        return String.format(Locale.ROOT,"%,d",amount).replace(',',' ')+" CR";
    }

    static Component point(Battle battle) {
        var entry=WarFrontOverlay.anchor(battle);
        return entry==null ? tr("target",battle.target().centerX(),battle.target().centerZ())
                : tr("coordinates",entry.getX(),entry.getZ());
    }

    @Override protected void init() {
        layout=AllianceLayout.calculate(width,height);
        opened=Util.getMillis();
        poll();
    }
    @Override public void tick() {
        if (minecraft.level==null || minecraft.player==null) { minecraft.setScreen(null); return; }
        poll();
    }
    private void poll() {
        if (minecraft.level==null) return;
        var level=parent instanceof PolishedWorldMapScreen atlas && atlas.ownsAtlasTool(this)
                ? atlas.warDimension() : minecraft.level.dimension().location();
        if (!level.equals(dimension)) {
            dimension=level;
            order=null;
            first=true;
            view=null;
            battle=null;
            sides=List.of();
            scroll=sidebarScroll=0;
        }
        String reply=sent?WarClient.result(sentToken):null;
        if (reply!=null) {
            sent=false;
            if ("ok".equals(reply)) archive=null;
            showNotice(reply);
            CommunityFx.sound("ok".equals(reply)?"success":"error");
        } else if (sent && Util.getMillis()-sentAt>9_000) {
            sent=false;
            showNotice("timeout");
        }
        WarClient.watch(dimension,cityScope);
        var next=WarClient.view();
        if (next==null || !next.dimension().equals(dimension) || next==view) return;
        var previous=view;
        view=next;
        var mine=view.mine();
        var other=mine==null ? null : mine.other(own());
        var me=side(own());
        if(cityScope!=null && !cityScope.equals(own()))cityScope=null;
        if(!live(mine) && previous!=null && !Objects.equals(previous.own(),own()))selected=null;
        sides=view.sides().stream().filter(s->!s.id().equals(own()))
                .filter(s->me==null || me.city()?me==null || s.city() || s.id().equals(other):
                        !s.city() || !me.id().equals(s.parent()) || s.id().equals(other)).sorted(
                Comparator.comparingInt((Side s)-> s.id().equals(other) && live(mine) ? 0
                        : s.neighbor() && !s.busy() ? 1 : s.busy() ? 2 : 3)
                        .thenComparing(Side::name,String.CASE_INSENSITIVE_ORDER)).toList();
        if (side(selected)==null || Objects.equals(selected,own()) || live(mine) && !Objects.equals(previous==null?null:previous.own(),own()))
            selected=side(other)!=null ? other : sides.isEmpty()?null:sides.getFirst().id();
        if (first && !sides.isEmpty()) {
            int index=sides.indexOf(side(selected));
            sidebarScroll=Math.max(0,index*43-46);
            first=false;
        }
        var prior=battle;
        battle=resolve();
        if (order!=null && (!valid(order) || previous==null || !Objects.equals(previous.own(),own()))) {
            order=null;
            showNotice("stale");
            scroll=0;
        }
        if (order==null && prior!=null && tab==Tab.FRONT && (battle==null || !prior.id().equals(battle.id())
                || live(prior)!=live(battle) || prior.phase()==Phase.OFFER && battle.phase()!=Phase.OFFER)) scroll=0;
        if (tab==Tab.LOG && order==null) scroll=preserveLogPosition(scroll,prior,battle);
    }

    private Battle resolve() {
        if (view==null) return null;
        if (archive!=null) {
            for (var entry:view.battles()) if (entry.id().equals(archive)) return entry;
            return null;
        }
        Battle recent=null;
        for (var b:view.battles()) {
            if (!involved(b,selected)) continue;
            if (live(b)) return b;
            if (recent==null && (own()==null || involved(b,own()))) recent=b;
        }
        return recent;
    }
    private void select(UUID state,UUID war) {
        selected=state;
        archive=war;
        battle=resolve();
        setTab(Tab.FRONT);
    }
    private void setTab(Tab t) {
        scroll=0;
        order=null;
        tab=t;
        hits.clear();
    }
    private void showNotice(String key) {
        if (key==null || key.isBlank() || "view".equals(key)) return;
        notice=key;
        noticeUntil=Util.getMillis()+4000;
    }
    private void prepare(Action action) {
        if (WarClient.pending() || !permitted(view,battle,side(selected),action)) return;
        if (action==Action.PEACE_ACCEPT && battle.negotiated()) { campaign(true); return; }
        var p=view.policy();
        boolean offer=action.challenge();
        address=null;
        if (offer && WarClient.canPublish()) {
            address=new EditBox(font,0,0,layout.body().width()-46,16,tr("manifest.title"));
            address.setBordered(false);
            address.setTextColor(TEXT);
            address.setMaxLength(CityGazette.ADDRESS_LIMIT);
            address.setHint(tr("manifest.hint").copy().withColor(MUTED));
        }
        order=new Order(action,action.policy()?p.city():offer?own():battle.id(),
                action.policy()?p.until():offer?side(selected).refusals():battle.revision(),selected,Util.getMillis()+400,
                action==Action.SURRENDER?battle.quote():null);
        scroll=0;
        hits.clear();
    }
    private boolean valid(Order o) {
        if (!Objects.equals(o.opponent(),selected) || !permitted(view,battle,side(selected),o.action())) return false;
        if (o.action().policy()) return view.policy().city().equals(o.war()) && view.policy().until()==o.revision();
        if (o.action().challenge()) return Objects.equals(own(),o.war()) && side(selected).refusals()==o.revision();
        return matches(o.action(),battle,o.war(),o.revision(),o.quote());
    }
    private boolean policyReady() {
        return !order.action().policy() || !view.policy().locked() && view.updated()>=view.policy().until();
    }
    private void submit() {
        if (order==null || !valid(order) || !policyReady() || WarClient.pending() || Util.getMillis()<order.readyAt()) return;
        if (order.action()==Action.SURRENDER && order.quote()==null) return;
        sentToken=WarClient.send(order.action(),order.war(),order.revision(),
                order.action().challenge()?order.opponent():null,order.quote(),
                writing()?address.getValue():"");
        if (sentToken==0) return;
        sent=true;
        sentAt=Util.getMillis();
        setTab(Tab.FRONT);
    }
    private void map() {
        if (!hasFront(battle)) return;
        if (parent instanceof PolishedWorldMapScreen atlas && atlas.ownsAtlasTool(this)) atlas.returnToWarFront(focusedWar(),focusedTarget());
        else PolishedWorldMapScreen.showWarFront(this);
    }

    private void campaign(boolean terms) {
        if (battle!=null && battle.phase()!=Phase.OFFER && order==null && !sent)
            WarCampaignScreen.open(this,view,battle,terms);
    }

    private void label(GuiGraphics g,Component text,int x,int y,int width,int color) {
        g.drawString(font,fit(font,text,width),x,y,color,false);
    }
    private void center(GuiGraphics g,Component text,Rect r,int color) {
        var line=fit(font,text,r.width()-6);
        g.drawString(font,line,r.x()+(r.width()-font.width(line))/2,r.y()+(r.height()-8)/2,color,false);
    }
    private int wrap(GuiGraphics g,Component text,int y,int color) {
        var row=layout.row(y,0);
        g.drawWordWrap(font,text,row.x()+4,y,row.width()-8,color);
        return y+font.wordWrapHeight(text,row.width()-8)+7;
    }
    private void box(GuiGraphics g,Rect r,int color) {
        rounded(g,r.x(),r.y(),r.width(),r.height(),4,color);
    }
    private boolean hover(Rect r) { return r.contains(mx,my) && (clip==null || clip.contains(mx,my)); }
    private void button(GuiGraphics g,Rect r,Component label,boolean enabled,boolean primary,Runnable action) {
        boolean on=enabled && !sent;
        var bounds=new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height());
        if (font.width(label)+31<=r.width()) {
            SocialHubIcons.paintButton(g,font,bounds,label,SocialHubIcons.buttonIcon(label),motion,
                    hover(r),on,false,primary,true);
        } else {
            control(g,bounds,false,on && hover(r),on,primary);
            center(g,label,r,on ? primary ? CommunityPalette.PRIMARY_TEXT : TEXT : CommunityPalette.DISABLED_TEXT);
        }
        if (on) hits.add(new Hit(r,clip,action));
    }
    private void begin(GuiGraphics g,Rect r) {
        clip=r;
        g.flush();
        var b=layout.screen(r,0);
        g.enableScissor(b.x(),b.y(),b.right(),b.bottom());
    }
    private void end(GuiGraphics g,int scroll,int max) {
        g.flush();
        g.disableScissor();
        if (max>0) {
            int h=clip.height(), size=Math.max(12,h*h/(h+max));
            int y=clip.y()+(h-size)*scroll/max;
            g.fill(clip.right()-3,y,clip.right()-1,y+size,ACCENT);
        }
        clip=null;
    }

    @Override public void render(GuiGraphics g,int x,int y,float partial) {
        mx=layout.localX(x);
        my=layout.localY(y);
        now=WarClient.now();
        motion.beginFrame();
        hits.clear();
        g.fill(0,0,width,height,CommunityPalette.SCRIM);
        g.pose().pushPose();
        g.pose().translate(layout.x(),layout.y(),0);
        g.pose().scale(layout.scale(),layout.scale(),1);
        panel(g,0,0,layout.width(),layout.height());
        heading(g);
        sidebar(g);
        tabs(g);
        var body=layout.body();
        box(g,body,INSET);
        begin(g,body);
        int start=body.y()+8-scroll;
        int bottom=order!=null ? review(g,start) : switch(tab) {
            case FRONT -> front(g,start);
            case LOG -> log(g,start);
            case WARS -> wars(g,start);
            case RULES -> rules(g,start);
        };
        limit=Math.max(0,bottom-start+16-body.height());
        scroll=Math.min(limit,scroll);
        end(g,scroll,limit);
        footer(g);
        g.pose().popPose();
    }

    private void heading(GuiGraphics g) {
        box(g,new Rect(12,9,494,40),RAISED);
        WarMotion.draw(g,live(battle)?Mark.SWORDS:view!=null && protectedPair(side(selected))?Mark.SHIELD:Mark.MEDAL,31,29);
        label(g,title,50,16,167,ACCENT);
        var policy=view==null?null:view.policy();
        label(g,policy!=null && policy.neutral()?tr("neutral_name",policy.name()):
                side(own())==null ? tr("watcher") : name(own()),50,31,168,policy!=null && policy.neutral()?OK:TEXT);
        if (noticeUntil>Util.getMillis()) {
            var noticeText=tr("result."+notice);
            label(g,noticeText,224,24,148,"ok".equals(notice)?OK:WARN);
        } else if (live(battle) && involved(battle,own())) {
            boolean incoming=battle.peaceBy()!=null && !battle.peaceBy().equals(own());
            label(g,incoming ? tr("peace_in") : phase(battle),224,16,148,incoming?OK:ACCENT);
            var other=name(battle.other(own()));
            var opponent=tr("opponent",other);
            label(g,font.width(opponent)<=148 ? opponent : other,224,31,148,TEXT);
        } else {
            if (policy!=null && policy.mayor()) {
                var action=policy.neutral()?Action.MOBILIZE:Action.NEUTRALIZE;
                button(g,new Rect(221,16,150,25),tr(policy.neutral()?"policy_on":"policy_off"),
                        order==null && !sent,policy.neutral(),()->prepare(action));
            } else label(g,tr(view!=null && view.commander() ? "commander" : "observer"),224,24,148,MUTED);
        }
        boolean history=battle!=null && !live(battle);
        button(g,new Rect(377,16,121,25),tr(history?"summary":"map"),order==null && (history || hasFront(battle)),
                true,history?()->campaign(false):this::map);
        var close=new Rect(516,13,30,30);
        SocialHubIcons.paintButton(g,font,new WorldMapUiLayout.Rect(close.x(),close.y(),close.width(),close.height()),
                Component.empty(),Icon.CLOSE,motion,hover(close),true,false,false,true);
        hits.add(new Hit(close,null,this::back));
    }

    private void sidebar(GuiGraphics g) {
        var area=layout.sidebar();
        var me=side(own());
        label(g,WarFeedback.tr(me!=null && me.city()?"cityTargets":"targets",sides.size()),area.x()+5,area.y()+8,area.width()-6,ACCENT);
        boolean owing=view!=null && view.debt()>0;
        var r=new Rect(area.x(),area.y()+26,area.width(),area.height()-(owing?59:26)-27);
        button(g,new Rect(area.x(),area.bottom()-23,area.width(),22),WarChronicleScreen.tr("title"),
                order==null && !sent,false,()->WarChronicleScreen.open(this,null,null,false));
        if (owing) {
            label(g,tr("country_debt"),r.x()+5,r.bottom()+6,r.width()-8,MUTED);
            label(g,Component.literal(money(view.debt())),r.x()+5,r.bottom()+19,r.width()-8,WARN);
        }
        box(g,r,INSET);
        sidebarLimit=Math.max(0,sides.size()*43+8-r.height());
        sidebarScroll=Math.min(sidebarScroll,sidebarLimit);
        begin(g,r);
        int y=r.y()+5-sidebarScroll;
        if (sides.isEmpty()) label(g,tr(view==null?"loading":"none"),r.x()+9,y+10,r.width()-15,MUTED);
        for (var s:sides) {
            var row=new Rect(r.x()+5,y,r.width()-10,38);
            if (row.bottom()>r.y() && y<r.bottom()) {
                boolean chosen=s.id().equals(selected);
                box(g,row,chosen?CommunityPalette.SELECTED:hover(row)?RAISED:SURFACE);
                g.fill(row.x()+5,y+7,row.x()+8,y+31,flag(s.id()));
                WarMotion.draw(g,s.city()?Mark.SHIELD:Mark.FLAG,row.x()+19,y+11);
                label(g,name(s.id()),row.x()+33,y+7,row.width()-37,chosen?ACCENT:TEXT);
                label(g,tr(s.neutral()?"neutral_badge":s.truceUntil()>now?"arm.truce":s.recoveryUntil()>now?"arm.heal":s.busy()?"engaged":s.neighbor()?"neighbor":"far",WarIntelClient.roster(view,s)),row.x()+14,y+22,
                        row.width()-19,protectedPair(s)?OK:s.busy()?WARN:MUTED);
                if (order==null) hits.add(new Hit(row,clip,()->select(s.id(),null)));
            }
            y+=43;
        }
        end(g,sidebarScroll,sidebarLimit);
        var mine=view==null?null:view.mine();
        var footer=new Rect(area.x(),layout.footer().y(),area.width(),22);
        var member=view==null?null:view.policy();
        if(!live(mine) && member!=null && member.mayor() && !member.neutral() && me!=null
                && (!me.city() || me.parent()!=null)){
            button(g,footer,WarFeedback.tr(me.city()?"asState":"asCity"),order==null && !sent,true,()->{
                cityScope=me.city()?null:member.city();
                selected=archive=null;
                sidebarScroll=scroll=0;first=true;
                setTab(Tab.FRONT);
                view=null;battle=null;sides=List.of();hits.clear();
                WarClient.watch(dimension,cityScope);
            });
        }else button(g,footer,tr("my_front"),mine!=null && order==null,false,()->select(mine.other(own()),mine.id()));
    }

    private void tabs(GuiGraphics g) {
        if (order!=null) {
            label(g,tr(writing()?"manifest.review":"review"),layout.body().x()+8,66,330,ACCENT);
            return;
        }
        for (var t:Tab.values()) {
            var r=layout.tab(t.ordinal());
            boolean over=hover(r);
            if (over) box(g,r,RAISED);
            float amount=motion.amount(new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height()),over);
            var caption=tr("tab."+key(t));
            int x=r.x()+Math.max(1,(r.width()-font.width(caption)-20)/2);
            t.icon.draw(g,x,r.y()+5,tab==t || over,amount);
            label(g,caption,x+20,r.y()+9,r.right()-x-21,tab==t?ACCENT:over?TEXT:MUTED);
            if (t==tab) underline.draw(g,r.x()+8,r.bottom()-2,r.width()-16);
            else hits.add(new Hit(r,null,()->setTab(t)));
        }
    }

    UUID focusedWar() { return battle==null ? null : battle.id(); }
    CityPlot focusedTarget() { return battle==null ? null : battle.target(); }

    private int flag(UUID id) {
        var state=side(id);
        return state==null?EDGE:WarPalette.color(view,battle,id);
    }
    private void stateCard(GuiGraphics g,Rect row,UUID id,String role) {
        box(g,row,RAISED);
        int x=row.x()+8,y=row.y()+8;
        boolean right=row.x()>layout.body().x()+100;
        int color=flag(id);
        g.fill(row.x()+5,row.y(),row.right()-5,row.y()+2,color);
        WarMotion.banner(g,x+1,y+4,color,right);
        label(g,name(id),x+34,y,row.width()-47,TEXT);
        Side s=side(id);
        var badge=s!=null && s.city() && (role.equals("own") || role.equals("other"))?
                WarFeedback.tr(role.equals("own")?"ourTown":"theirTown"):tr(role);
        label(g,badge,x+34,y+13,row.width()-47,ACCENT);
        if(s!=null) label(g,tr("forces",WarIntelClient.roster(view,s),s.plots()),x,y+30,row.width()-16,s.online()>0?MUTED:WARN);
    }

    private int matchup(GuiGraphics g,int y,UUID left,UUID right,String first,String second,Mark symbol) {
        var row=layout.row(y,54);
        int half=(row.width()-38)/2;
        stateCard(g,new Rect(row.x(),y,half,54),left,first);
        stateCard(g,new Rect(row.right()-half,y,half,54),right,second);
        int middle=row.x()+row.width()/2;
        WarMotion.draw(g,symbol,middle,y+27);
        return y+61;
    }

    private int line(GuiGraphics g,int y,Mark mark,Component text,Component value,int color) {
        var row=layout.row(y,28);
        box(g,row,SURFACE);
        WarMotion.draw(g,mark,row.x()+17,y+14);
        int width=Math.min(font.width(value),row.width()/2);
        int right=row.right()-10-width;
        label(g,text,row.x()+35,y+10,right-row.x()-39,TEXT);
        if(width>0) label(g,value,right,y+10,width,color);
        return y+33;
    }

    private int goal(GuiGraphics g,int y,boolean cash) {
        return line(g,y,cash?Mark.COINS:Mark.FLAG,tr(cash?"action.reparations":"action.declare"),
                tr(cash?"cash_return":"arm.cession"),cash?OK:ACCENT);
    }

    private boolean protectedPair(Side s) {
        var me=side(own());
        return s!=null && me!=null && Math.max(s.truceUntil(),Math.max(s.recoveryUntil(),me.recoveryUntil()))>now;
    }
    private Component remaining(long until) {
        long left=Math.ceilDiv(Math.max(0,until-now),1000L)*1000L;
        return left>=86400000L?tr("arm.days",left/86400000L,clock(left%86400000L,0)):Component.literal(clock(left,0));
    }
    private int protections(GuiGraphics g,int y,Side opponent) {
        var me=side(own());
        if (me==null || opponent==null) return y;
        if(opponent.truceUntil()>now)
            y=line(g,y,Mark.SHIELD,tr("arm.truce"),remaining(opponent.truceUntil()),OK);
        long end=Math.max(me.recoveryUntil(),opponent.recoveryUntil());
        if(end>now)
            y=line(g,y,Mark.RESTORE,tr("arm.recovery",name(end==me.recoveryUntil()?me.id():opponent.id())),remaining(end),OK);
        return y;
    }
    private int choice(GuiGraphics g,int y,Side opponent) {
        if (opponent==null || side(own())==null) return y;
        if(opponent.city() || side(own()).city()){
            y=line(g,y,Mark.COINS,WarFeedback.tr(side(own()).city()?"duel":"raid"),tr("cash_only"),OK);
            return wrap(g,WarFeedback.tr("localWar"),y+2,TEXT);
        }
        boolean small=opponent.marks()<=2 || side(own()).marks()<=2;
        if(small) return line(g,y,Mark.COINS,tr("cash_only"),WarFeedback.tr("small",Math.min(opponent.marks(),side(own()).marks())),OK);
        if(opponent.forcedCash()) return line(g,y,Mark.COINS,tr("cash_only"),tr("arm.cashRefused"),OK);
        return line(g,y,Mark.FLAG,tr("arm.land"),tr("arm.money"),ACCENT);
    }

    private int occupancy(GuiGraphics g,Battle b,int y) {
        boolean scouting=b.phase()==Phase.ATTACK && b.involves(own());
        var row=layout.row(y,scouting?81:63);
        boolean contested=b.defenders()>0, paused=b.phase()==Phase.PAUSED || b.field().waiting();
        int color=paused ? MUTED : contested ? WARN : ACCENT;
        box(g,row,SURFACE);
        int x=row.x()+10, w=row.width()-20;
        WarMotion.draw(g,Mark.TARGET,x+8,y+16);
        label(g,point(b),x+25,y+6,w-143,TEXT);
        boolean local=minecraft.level!=null && minecraft.level.dimension().location().equals(b.target().dimension());
        var area=world(b.target().dimension()).copy();
        var entry=WarFrontOverlay.anchor(b);
        if (entry!=null) area.append("  ·  ").append(tr(b.target().contains(entry.getX(),entry.getZ())?"hud.floor":"hud.gate",
                entry.getY()-6,entry.getY()+6));
        label(g,area,x+25,y+20,w-132,local?MUTED:WARN);
        center(g,tr(rally(b)?"muster":paused?"phase.paused":contested?"contested":"held"),
                new Rect(row.right()-112,y+7,105,19),color);
        int progress=WarFrontGeometry.filled(b.heldMillis(),w);
        box(g,new Rect(x,y+33,w,7),INSET);
        int seconds=(int)(b.heldMillis()/1000);
        if(paused)box(g,new Rect(x,y+34,progress,4),color);
        else WarFeedback.bar(g,x,y+34,w,seconds,contested,!contested && seconds>=165 && seconds<180,
                com.example.examplemod.client.WarHud.transitionAge());
        for (int i=1;i<3;i++) g.fill(x+w*i/3,y+32,x+w*i/3+1,y+41,EDGE);
        label(g,tr("presence",WarIntelClient.forces(view,b,true),WarIntelClient.forces(view,b,false)),x,y+47,w-119,TEXT);
        String elapsed=clock(Math.max(0,b.heldMillis())/1000*1000,0);
        center(g,tr("stopwatch",elapsed),new Rect(row.right()-125,y+42,119,19),color);
        if(scouting){
            var report=WarIntelClient.get(view,b);
            WarMotion.draw(g,Mark.TARGET,x+7,y+69);
            label(g,WarIntelClient.line(report),x+21,y+65,w-22,report.seen()?ACCENT:MUTED);
        }
        return row.bottom()+5;
    }

    private int territory(GuiGraphics g,Battle b,UUID left,int y) {
        UUID right=b.other(left);
        int a=controlled(b,left), c=controlled(b,right);
        long total=(long)a+c;
        if(total==0 || b.phase()==Phase.OFFER) return y;
        var row=layout.row(y,24);
        int x=row.x()+4,w=row.width()-8;
        center(g,tr(b.reparations()?"arm.holdCash":"control"),new Rect(x+42,y,w-84,14),MUTED);
        label(g,Component.literal(Integer.toString(a)),x,y+3,41,TEXT);
        String count=Integer.toString(c);
        g.drawString(font,count,x+w-font.width(count),y+3,TEXT,false);
        int boundary=x+(int)((long)a*w/total);
        if(a>0) g.fill(x,y+16,boundary,y+22,flag(left));
        if(c>0) g.fill(boundary,y+16,x+w,y+22,flag(right));
        if(a>0 && c>0) {
            g.fill(boundary-1,y+14,boundary+1,y+24,TEXT);
            if(b.phase()==Phase.ATTACK) {
                if(left.equals(b.turn()) || b.defenders()>0) WarMotion.march(g,x,y+18,boundary-x,true,0x99fff7da);
                if(right.equals(b.turn()) || b.defenders()>0) WarMotion.march(g,boundary,y+18,x+w-boundary,false,0x99fff7da);
            }
        }
        return y+29;
    }

    static Component dominanceText(Battle b,UUID viewer) {
        var d=b.dominance();
        UUID side=b.b().equals(viewer)?b.b():b.a();
        if(d.active()) {
            boolean paused=b.phase()==Phase.PAUSED || !b.field().status().isEmpty();
            String key=paused?"frozen":!b.involves(viewer)?"timer":side.equals(d.issuer())?"hold":"stop";
            return tr("power."+key,clock(d.remaining(),0));
        }
        if(d.blockade(side)) return tr("power.blockade");
        return tr("power.score",d.lead(side),d.enemy(side).threshold());
    }

    private int dominance(GuiGraphics g,Battle b,UUID left,int y) {
        var d=b.dominance();
        if(d==null) return y;
        var row=layout.row(y,39);
        box(g,row,SURFACE);
        int x=row.x()+32,w=row.width()-42;
        var side=d.active()?d.issuer():left;
        var foe=d.enemy(side);
        boolean threat=d.active()?!left.equals(side):d.qualifies(b.other(left));
        int color=threat?WARN:d.qualifies(side)?OK:ACCENT;
        WarMotion.draw(g,d.active()?Mark.TIMER:threat?Mark.SHIELD:Mark.MEDAL,row.x()+16,y+19);
        var title=dominanceText(b,involved(b,own())?left:null);
        var right=d.active()?name(side):tr("power.cells",foe.lost(),WarDominance.MIN_CELLS);
        int rightWidth=Math.min(w/2,font.width(right));
        label(g,title,x,y+5,w-rightWidth-4,color);
        label(g,right,x+w-rightWidth,y+5,rightWidth,TEXT);
        g.fill(x,y+17,x+w,y+20,EDGE);
        int fill=d.active()?(int)(w*d.elapsed()/WarDominance.DURATION):
                d.blockade(side)?w:Math.clamp(w*d.lead(side)/foe.threshold(),0,w);
        if(fill>0) {
            g.fill(x,y+17,x+fill,y+20,color);
            if(d.active() && b.phase()!=Phase.PAUSED && b.field().status().isEmpty())
                WarMotion.march(g,x,y+18,fill,true,0x88fff7da);
        }
        Component tip;
        if(d.active() && d.blockade(side) && d.lead(side)>=foe.threshold())
            tip=WarFeedback.tr("bothNeeded",d.lead(side),foe.threshold());
        else if(d.active() && d.blockade(side) && d.lead(side)<foe.threshold())
            tip=tr(threat?"power.freeCapital":"power.occupyCapital");
        else if(d.active()) tip=tr(threat?"power.rescue":"power.defend",d.lead(side),foe.threshold());
        else if(threat) tip=tr("power.danger",d.lead(b.other(left)),d.own(left).threshold());
        else if(d.qualifies(side)) tip=tr(side.equals(b.turn()) && b.phase()==Phase.ATTACK?"power.finish":"power.ready");
        else if(foe.capital()==null || foe.centers().size()<2 || d.own(side).capital()==null)
            tip=tr("power.values");
        else tip=tr("power.route",foe.capitalLost()?1:0,foe.lostCenters(),foe.lost(),WarDominance.BLOCKADE_CELLS);
        label(g,tip,x,y+25,w,threat?WARN:MUTED);
        return y+44;
    }

    private Component summary(Battle b) {
        if(b.field().waiting())return Component.literal(clock(b.field().remaining()+view.updated(),now));
        if(b.field().quiet()) return name(b.field().absent());
        if (!live(b)) return b.winner()==null ? outcome(b) : tr("winner",name(b.winner()));
        if (timed(b.phase())) return Component.literal(clock(b.deadline(),now));
        if (b.phase()==Phase.PAUSED) return waiting(view,b,now);
        if (b.peaceBy()!=null) return tr("peace_pending",name(b.peaceBy()));
        if (b.target()!=null) return b.defenders()>0 ? tr("blocked_clock")
                : tr("remaining",clock(Math.max(0,180_000-b.heldMillis()),0));
        if (b.dominance()!=null && b.dominance().active()) return tr("action.ultimatum");
        return tr("unlimited");
    }

    static Component waiting(WarView view,Battle b,long now) {
        if (b.field().quiet())return tr("field.quiet");
        if (b.field().waiting())return phase(b).copy().append(" · "+clock(b.field().remaining(),0));
        if (rally(b)) return tr("muster_clock",clock(b.battleEnds(),now));
        var missing=absent(view,b);
        return missing==null ? tr("awaiting") : tr("awaiting_one",view.side(missing).name());
    }

    private int challengeInfo(GuiGraphics g,int y) {
        var opponent=side(selected);
        if(protectedPair(opponent)) return protections(g,y,opponent);
        String reason=blocked(view,opponent);
        if(!reason.isEmpty() && !reason.equals("cooldown"))
            return wrap(g,tr(reason),y+5,MUTED);
        if(opponent.retryAt()>now)
            y=line(g,y,Mark.TIMER,tr("arm.wait"),remaining(opponent.retryAt()),WARN);
        y=line(g,y,Mark.SWORDS,tr("arm.attempt",opponent.refusals()+1),
                tr(opponent.refusals()==2?"arm.automatic":"arm.reply"),opponent.refusals()==2?WARN:ACCENT);
        y=choice(g,y,opponent);
        var seals=layout.row(y,20);
        for(int i=0;i<2;i++){
            int cx=seals.x()+14+i*18;
            if(opponent.refusals()>i)WarFeedback.stamp(g,cx,y+9,Util.getMillis()-opened-i*95,WARN);
            else g.renderOutline(cx-5,y+4,11,11,EDGE);
        }
        label(g,WarFeedback.tr("seals",opponent.refusals()),seals.x()+48,y+5,seals.width()-52,MUTED);
        y+=22;
        if(opponent.refusals()>0 && opponent.retryAt()>0)
            y=wrap(g,WarFeedback.tr("window",DATE.format(Instant.ofEpochMilli(opponent.retryAt())),
                    DATE.format(Instant.ofEpochMilli(opponent.retryAt()+86_400_000L))),y+2,TEXT);
        if(opponent.refusals()==2) return wrap(g,tr("arm.force"),y+2,WARN);
        if(opponent.refusals()==1)return y;
        return wrap(g,tr("arm.after_refusal"),y+2,MUTED);
    }

    private int front(GuiGraphics g,int y) {
        if (view==null) return wrap(g,tr(Util.getMillis()-opened>8_000?"waiting":"loading"),y+6,MUTED);
        if ("unavailable".equals(view.result())) return wrap(g,tr("result.unavailable"),y+6,WARN);
        if (battle==null) {
            if (archive!=null) return wrap(g,tr("result.missing"),y+5,WARN);
            var me=side(own());
            if (me!=null && side(selected)!=null) {
                var other=side(selected);
                y=matchup(g,y,own(),selected,"own",other.neutral()?"neutral_badge":"other",
                        protectedPair(other) || other.neutral()?Mark.SHIELD:Mark.SWORDS);
            } else if (side(selected)!=null) {
                stateCard(g,layout.row(y,54),selected,"other");
                y+=64;
            }
            return challengeInfo(g,y);
        }
        var b=battle;
        var left=b.b().equals(own())?b.b():b.a();
        var right=b.other(left);
        boolean turn=b.turn()!=null && b.target()!=null;
        Mark emblem=b.phase()==Phase.FINISHED?(b.winner()!=null?Mark.MEDAL:Mark.SHIELD):
                b.phase()==Phase.PAUSED?Mark.TIMER:b.peaceBy()!=null?Mark.SHIELD:Mark.SWORDS;
        if(b.field().waiting())emblem=Mark.LINK;
        if(b.field().quiet())emblem=Mark.MOON;
        y=matchup(g,y,left,right,
                turn ? (left.equals(b.turn())?"offense":"defense") : (left.equals(b.a())?"initiator":"opponent_side"),
                turn ? (right.equals(b.turn())?"offense":"defense") : (right.equals(b.a())?"initiator":"opponent_side"),emblem);
        if (b.phase()==Phase.OFFER) {
            y=goal(g,y,b.reparations());
            y=declaration(g,y);
            y=line(g,y,Mark.TIMER,tr("waiting_for",name(b.b())),summary(b),ACCENT);
            if(!involved(b,own()) || side(selected)==null) return wrap(g,tr("observe"),y,MUTED);
            int leftCount=2-(b.a().equals(own())?side(selected).refusals():side(selected).received());
            y=line(g,y,Mark.SHIELD,tr("arm.left",leftCount),tr("arm.silent"),WARN);
            var issue=acceptIssue(view,side(selected));
            return wrap(g,tr(issue.isEmpty()?"arm.after_refusal":issue),y+3,MUTED);
        }
        if (b.phase()==Phase.FINISHED) {
            boolean mine=involved(b,own()) && side(selected)!=null;
            if (b.winner()!=null) {
                y=line(g,y,Mark.MEDAL,tr("winner",name(b.winner())),
                        tr(b.reparations()?"action.reparations":"action.declare"),ACCENT);
                var result=outcomeLog(b);
                if(result!=null && Set.of("SUPREMACY","BLOCKADE").contains(result.kind()))
                    y=wrap(g,outcome(b),y,OK);
                y=paymentRows(g,y,b);
            } else y=wrap(g,outcome(b),y+3,ACCENT);
            if (mine && protectedPair(side(selected))) {
                y=protections(g,y,side(selected));
                return wrap(g,tr(b.reparations()?"cash_return":"arm.result"),y+3,MUTED);
            }
            return mine?challengeInfo(g,y):y;
        }
        y=territory(g,b,left,y);
        y=dominance(g,b,left,y);
        if(b.field().quiet()) {
            var f=b.field();
            y=line(g,y,Mark.MOON,tr("field.quiet"),name(f.absent()),ACCENT);
            long requestAt=f.since()+3L*86400000, endAt=f.since()+7L*86400000;
            y=line(g,y,Mark.FLAG,tr("field.request"),f.requested()?tr("field.filed"):now<requestAt?remaining(requestAt):tr("field.available"),OK);
            y=line(g,y,Mark.TIMER,tr("field.end"),now<endAt?remaining(endAt):tr(f.requested()?"field.available":"field.need"),ACCENT);
            return wrap(g,tr("field.active"),y+2,MUTED);
        }
        if (b.phase()==Phase.PREPARE || b.phase()==Phase.READY || b.phase()==Phase.PAUSED && b.target()==null)
            y=goal(g,y,b.reparations());
        var row=layout.row(y,21);
        box(g,row,SURFACE);
        center(g,phase(b),new Rect(row.x(),y,116,21),b.phase()==Phase.PAUSED ? WARN : ACCENT);
        center(g,summary(b),new Rect(row.x()+116,y,row.width()-116,21),TEXT);
        y+=26;
        if (b.target()!=null) y=occupancy(g,b,y);
        if (!b.field().status().isEmpty()) return wrap(g,tr("hud.do."+b.field().status()),y+2,ACCENT);
        if (!involved(b,own())) return wrap(g,tr("observe"),y,ACCENT);
        if (b.peaceBy()!=null) return wrap(g,tr(b.negotiated()?"terms_pending":b.peaceBy().equals(own())?"peace_sent":"peace_received"),y,OK);
        if(b.phase()==Phase.READY && b.dominance()!=null && own().equals(b.dominance().issuer()))
            return wrap(g,tr("power.guard"),y+2,ACCENT);
        String hint=b.phase()==Phase.PREPARE?"arm.gather":b.phase()==Phase.PAUSED?(rally(b)?"arm.rally":"arm.pause"):
                b.target()==null?"arm.ready":b.defenders()>0?(own().equals(b.turn())?"arm.push":"arm.hold"):
                own().equals(b.turn())?"arm.stay":"arm.stop";
        if(b.phase()==Phase.PREPARE)return wrap(g,WarFeedback.tr("first"),y+2,TEXT);
        var personal=com.example.examplemod.client.WarHud.current();
        if(b.target()!=null && personal!=null && b.id().equals(personal.war()) && b.target().equals(personal.target())
                && b.phase()==personal.phase() && b.phase()==Phase.ATTACK){
            y=wrap(g,WarFeedback.instruction(personal),y+2,personal.status().counted()?OK:WARN);
            if(personal.status().combat()>0)y=wrap(g,WarFeedback.tr("tag",personal.status().combat()),y,WARN);
            return y;
        }
        return wrap(g,tr(hint),y+2,b.defenders()>0?WARN:TEXT);
    }

    private Component outcome(Battle b) {
        var result=outcomeLog(b);
        return result==null?tr("complete"):tr("log."+result.kind().toLowerCase(Locale.ROOT));
    }
    private int declaration(GuiGraphics g,int y) {
        var article=ReleaseNewsClient.manifesto(battle.id());
        if (article==null) return y;
        y=line(g,y,Mark.FLAG,tr("manifest.review"),Component.literal(article.seal().signer()),ACCENT);
        String message=article.story().detail();
        return message.isBlank() ? y : wrap(g,tr("manifest.quote",message),y+2,TEXT);
    }

    private int log(GuiGraphics g,int y) {
        if (battle==null || battle.log().isEmpty()) return wrap(g,tr("empty_log"),y+8,MUTED);
        y=declaration(g,y);
        for (var entry:battle.log()) {
            CityPlot plot=entry.plot();
            var row=layout.row(y,plot==null ? 39 : 53);
            if (row.bottom()>clip.y() && row.y()<clip.bottom()) {
                box(g,row,SURFACE);
                int x=row.x()+8;
                g.fill(x,y+7,x+3,row.bottom()-7,flag(entry.state()));
                label(g,tr("log."+entry.kind().toLowerCase(Locale.ROOT)),x+10,y+8,205,ACCENT);
                label(g,Component.literal(DATE.format(Instant.ofEpochMilli(entry.time()))),x+218,y+8,122,MUTED);
                if (entry.state()!=null) label(g,name(entry.state()),x+10,y+22,325,TEXT);
                if (plot!=null) {
                    label(g,world(plot.dimension()),x+10,y+36,155,MUTED);
                    label(g,tr("coordinates",plot.centerX(),plot.centerZ()),x+173,y+36,166,MUTED);
                }
            }
            y=row.bottom()+5;
        }
        return y;
    }
    private int wars(GuiGraphics g,int y) {
        if (view==null || view.battles().isEmpty()) return wrap(g,tr("no_wars"),y+8,MUTED);
        for (var b:view.battles()) {
            boolean hasControl=b.phase()!=Phase.OFFER && (b.controlledA()>0 || b.controlledB()>0);
            var row=layout.row(y,hasControl?61:46);
            if (row.bottom()>clip.y() && row.y()<clip.bottom()) {
                box(g,row,hover(row)?RAISED:SURFACE);
                int x=row.x()+8;
                g.fill(x,y+7,x+3,row.bottom()-7,flag(b.a()));
                g.fill(row.right()-11,y+7,row.right()-8,row.bottom()-7,flag(b.b()));
                label(g,name(b.a()),x+10,y+9,151,TEXT);
                label(g,name(b.b()),x+179,y+9,150,TEXT);
                label(g,phase(b),x+10,y+28,107,live(b)?ACCENT:MUTED);
                label(g,summary(b),x+122,y+28,203,b.peaceBy()!=null?OK:MUTED);
                if (hasControl) label(g,tr("control_pair",b.controlledA(),b.controlledB()),x+10,y+43,319,MUTED);
                hits.add(new Hit(row,clip,()->select(b.b().equals(own())?b.a():b.b(),b.id())));
            }
            y=row.bottom()+5;
        }
        return y;
    }

    private int rules(GuiGraphics g,int y) {
        for (String k:RULES) {
            y=wrap(g,tr("topic."+k),y+5,ACCENT);
            y=wrap(g,tr("rule."+k),y,TEXT);
        }
        return y;
    }

    private int paymentRows(GuiGraphics g,int y,Battle result) {
        String[] keys=result==null ? new String[]{"fine","cell","restore"} : new String[]{"fine","damage","city","due"};
        long[] amounts=result==null ? new long[]{10000,2000,1000} :
                new long[]{result.fine(),result.damages(),result.restoration(),result.debt()};
        var row=layout.row(y,39);
        int width=(row.width()+4)/keys.length;
        for(int i=0;i<keys.length;i++) {
            var r=new Rect(row.x()+width*i,y,width-4,38);
            box(g,r,RAISED);
            center(g,tr("arm."+keys[i]),new Rect(r.x(),y+2,r.width(),16),MUTED);
            center(g,Component.literal(money(amounts[i])),new Rect(r.x(),y+18,r.width(),17),
                    i==3 && amounts[i]>0?WARN:ACCENT);
        }
        return y+44;
    }

    private boolean writing() { return order!=null && order.action().challenge() && address!=null; }

    private int manifest(GuiGraphics g,int y) {
        var r=layout.row(y,58);
        box(g,r,CommunityPalette.SELECTED);
        WarMotion.draw(g,Mark.FLAG,r.x()+17,y+14);
        label(g,tr("manifest.title"),r.x()+34,y+10,r.width()-105,ACCENT);
        label(g,Component.literal(address.getValue().length()+" / "+CityGazette.ADDRESS_LIMIT),
                r.right()-60,y+10,58,MUTED);
        rounded(g,r.x()+7,y+24,r.width()-14,26,4,address.isFocused()?ACCENT:EDGE);
        rounded(g,r.x()+8,y+25,r.width()-16,24,3,INSET);
        address.setPosition(r.x()+13,y+33);
        address.render(g,(int)mx,(int)my,0);
        var message=CityGazette.cleanAddress(address.getValue());
        int next=r.bottom()+5;
        if (!message.isEmpty()) next=wrap(g,tr("manifest.quote",message),next,TEXT);
        return wrap(g,tr("manifest.public",name(own())),next,MUTED);
    }

    private int review(GuiGraphics g,int y) {
        var action=order.action();
        boolean atWar=action.challenge() || action==Action.ACCEPT;
        var other=action.policy()?Component.literal(view.policy().name()):name(selected);
        y=line(g,y,action.policy()?Mark.SHIELD:atWar?Mark.SWORDS:Mark.FLAG,tr("action."+key(action)),other,ACCENT);
        if(action==Action.ULTIMATUM) {
            y=dominance(g,battle,own(),y);
            y=line(g,y,Mark.TIMER,tr("topic.ultimatum"),Component.literal(clock(WarDominance.DURATION,0)),ACCENT);
            return wrap(g,tr("confirm.ultimatum"),y+3,TEXT);
        }
        if (action.policy()) {
            var p=view.policy();
            y=line(g,y,Mark.FLAG,tr("arm.cityStatus"),tr(p.neutral()?"arm.in":"arm.out"),ACCENT);
            y=line(g,y,Mark.SWORDS,tr("arm.command"),tr(p.neutral()?"arm.yes":"arm.no"),ACCENT);
            y=line(g,y,Mark.SHIELD,tr("arm.items"),tr(p.neutral()?"arm.keep":"arm.drop"),ACCENT);
            y=wrap(g,WarFeedback.tr("policy"),y+3,TEXT);
            if(p.locked()) return wrap(g,tr("policy_locked"),y+4,WARN);
            if(p.until()>view.updated()) return wrap(g,tr("policy_date",DATE.format(Instant.ofEpochMilli(p.until()))),y+4,WARN);
            return wrap(g,tr("arm.week"),y+3,WARN);
        }
        if(action==Action.REQUEST_END || action==Action.END_ABSENCE) {
            y=line(g,y,Mark.MOON,tr("field.quiet"),name(selected),ACCENT);
            y=line(g,y,Mark.COINS,tr("field.limit"),Component.literal(money(10000)),OK);
            return wrap(g,tr(action==Action.REQUEST_END?"field.file":"field.finish"),y+4,WARN);
        }
        boolean cash=action.challenge()?action==Action.REPARATIONS:battle.reparations();
        if (atWar) {
            if (action.challenge()) {
                if (writing()) y=manifest(g,y);
                y=line(g,y,Mark.TIMER,tr("arm.attempt",order.revision()+1),
                        tr(order.revision()==2?"arm.automatic":"arm.reply"),WARN);
            }
            y=goal(g,y,cash);
            if(side(own())!=null && side(selected)!=null && (side(own()).city() || side(selected).city()))
                y=wrap(g,WarFeedback.tr(side(own()).city()?"cityPays":"statePays"),y+2,WARN);
            y=paymentRows(g,y,null);
            y=wrap(g,tr(action==Action.ACCEPT?"arm.defence":"arm.attack"),y+2,action==Action.ACCEPT?OK:WARN);
            return wrap(g,tr(action==Action.ACCEPT?"arm.begin":order.revision()==2?"arm.force":"arm.after_refusal"),y,MUTED);
        }
        if (action==Action.DECLINE) {
            y=line(g,y,Mark.LOCK,tr("reserve.title"),tr("reserve.two"),ACCENT);
            y=line(g,y,Mark.SHIELD,tr("arm.leftAfter"),Component.literal(String.valueOf(1-side(selected).received())),WARN);
            y=wrap(g,WarFeedback.tr("decline",DATE.format(Instant.ofEpochMilli(now+86_400_000L)),
                    DATE.format(Instant.ofEpochMilli(now+172_800_000L))),y+2,TEXT);
            return wrap(g,tr(side(selected).received()==1?"arm.last":"arm.waitDay"),y+3,WARN);
        }
        if (action==Action.SURRENDER) {
            var quote=order.quote();
            if (quote==null) return wrap(g,tr("quote_wait"),y,WARN);
            boolean defending=Objects.equals(own(),battle.b());
            y=line(g,y,Mark.COINS,tr("arm.bill",money(quote.tariff())),Component.literal(money(quote.total())),ACCENT);
            y=line(g,y,Mark.SHIELD,tr("quote.available"),Component.literal(money(quote.available())),TEXT);
            y=line(g,y,Mark.TIMER,tr("arm.payNow",money(quote.total()-quote.debt())),tr("arm.debt",money(quote.debt())),
                    quote.debt()>0?WARN:OK);
            y=wrap(g,tr(defending?"arm.defence":"arm.attack"),y+1,WARN);
            return wrap(g,tr(cash?"arm.endCash":"arm.endLand"),y,TEXT);
        }
        y=wrap(g,tr("confirm."+key(action)),y+4,TEXT);
        if (action==Action.PEACE_ACCEPT || action==Action.PEACE_OFFER)
            y=line(g,y,Mark.SHIELD,tr("arm.truce"),tr("arm.seven"),OK);
        return y;
    }

    private Rect foot(int i,int length) {
        var rect=layout.footer();
        int w=(rect.width()-6*(length-1))/length;
        return new Rect(rect.x()+i*(w+6),rect.y(),w,rect.height());
    }
    private void orderButton(GuiGraphics g,Action action,Rect r,boolean primary) {
        var icon=switch(action){
            case DECLARE -> Icon.CITY;
            case REPARATIONS -> Icon.SAVINGS;
            case ACCEPT, PEACE_ACCEPT -> Icon.CHECK;
            case DECLINE, WITHDRAW -> Icon.CLOSE;
            case SURRENDER -> Icon.LEAVE;
            default -> Icon.ACTION;
        };
        var caption=tr("action."+key(action));
        boolean on=permitted(view,battle,side(selected),action) && !sent;
        if (font.width(caption)+31>r.width()) { button(g,r,caption,on,primary,()->prepare(action)); return; }
        SocialHubIcons.paintButton(g,font,new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height()),
                caption,icon,motion,hover(r),on,false,primary,true);
        if(on) hits.add(new Hit(r,clip,()->prepare(action)));
    }
    private void footer(GuiGraphics g) {
        var rect=layout.footer();
        if (order!=null) {
            button(g,foot(0,2),tr("back"),true,false,this::back);
            boolean read=scroll>=limit;
            Component action=order.action().challenge()?WarFeedback.tr(order.revision()==2?"start":"send"):
                    order.action()==Action.ULTIMATUM?WarFeedback.tr("issue"):tr("action."+key(order.action()));
            button(g,foot(1,2),!policyReady()?tr("policy_unavailable"):read?action:tr("read"),read && policyReady() && Util.getMillis()>=order.readyAt()
                    && valid(order) && (order.action()!=Action.SURRENDER || order.quote()!=null),true,this::submit);
        } else if (sent) {
            center(g,tr("sending"),rect,MUTED);
        } else if (tab==Tab.LOG && battle!=null && battle.phase()!=Phase.OFFER) {
            button(g,foot(0,2),tr("to_front"),true,false,()->setTab(Tab.FRONT));
            button(g,foot(1,2),tr("campaign"),true,true,()->campaign(false));
        } else if (tab!=Tab.FRONT) {
            button(g,rect,tr("to_front"),true,false,()->setTab(Tab.FRONT));
        } else if (view==null) {
            center(g,tr("loading"),rect,MUTED);
        } else if (archive!=null && battle==null) {
            button(g,rect,tr("tab.wars"),true,false,()->setTab(Tab.WARS));
        } else if (live(battle) && involved(battle,own())) {
            if (battle.phase()==Phase.OFFER && view.commander()) {
                if (battle.a().equals(own())) orderButton(g,Action.WITHDRAW,rect,false);
                else {
                    orderButton(g,Action.DECLINE,foot(0,2),false);
                    orderButton(g,Action.ACCEPT,foot(1,2),true);
                }
            } else if (battle.phase()==Phase.OFFER) center(g,tr("authority"),rect,MUTED);
            else {
                boolean local=battle.target()!=null && dimension.equals(battle.target().dimension());
                if (!view.commander()) {
                    button(g,foot(0,2),tr("campaign"),true,false,()->campaign(false));
                    button(g,foot(1,2),tr(local?"show_cell":"to_map"),true,true,this::map);
                } else {
                    orderButton(g,Action.SURRENDER,foot(0,3),false);
                    button(g,foot(1,3),tr(battle.peaceBy()==null?"negotiate":"terms"),true,battle.peaceBy()!=null,()->campaign(true));
                    if(permitted(view,battle,side(selected),Action.REQUEST_END))
                        orderButton(g,Action.REQUEST_END,foot(2,3),true);
                    else if(permitted(view,battle,side(selected),Action.END_ABSENCE))
                        orderButton(g,Action.END_ABSENCE,foot(2,3),true);
                    else if(permitted(view,battle,side(selected),Action.ULTIMATUM))
                        orderButton(g,Action.ULTIMATUM,foot(2,3),true);
                    else button(g,foot(2,3),tr("campaign"),true,battle.peaceBy()==null,()->campaign(false));
                }
            }
        } else if (hasFront(battle)) {
            button(g,foot(0,2),tr("campaign"),true,false,()->campaign(false));
            button(g,foot(1,2),tr("watch_front"),true,true,this::map);
        } else if (battle!=null && battle.phase()==Phase.FINISHED) {
            boolean canDeclare=blocked(view,side(selected)).isEmpty();
            boolean settled=battle.negotiated() || battle.winner()!=null || battle.log().stream().anyMatch(e->"PEACE".equals(e.kind()));
            boolean land=permitted(view,battle,side(selected),Action.DECLARE);
            int n=1+(canDeclare?1:0)+(land?1:0)+(settled?1:0);
            button(g,foot(0,n),tr("campaign"),true,!settled,()->campaign(false));
            if (settled) button(g,foot(1,n),tr("settlement"),true,true,()->campaign(true));
            if (land) orderButton(g,Action.DECLARE,foot(n-2,n),false);
            if (canDeclare) orderButton(g,Action.REPARATIONS,foot(n-1,n),false);
        } else if (battle!=null && !involved(battle,own())) {
            button(g,rect,tr("tab.wars"),true,false,()->setTab(Tab.WARS));
        } else if (blocked(view,side(selected)).isEmpty()) {
            boolean land=permitted(view,battle,side(selected),Action.DECLARE);
            if (land) orderButton(g,Action.DECLARE,foot(0,2),true);
            orderButton(g,Action.REPARATIONS,land?foot(1,2):rect,!land);
        } else {
            button(g,rect,tr("tab.rules"),true,false,()->setTab(Tab.RULES));
        }
    }

    private void back() {
        if (order!=null) { order=null; scroll=0; hits.clear(); }
        else onClose();
    }
    @Override public void onClose() {
        if (parent instanceof PolishedWorldMapScreen atlas && atlas.ownsAtlasTool(this)) atlas.closeAtlasTool();
        else minecraft.setScreen(parent);
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if (button!=0) return true;
        double px=layout.localX(x), py=layout.localY(y);
        if (writing()) {
            boolean inside=layout.body().contains(px,py) && px>=address.getX()-5 && px<address.getX()+address.getWidth()+5
                    && py>=address.getY()-8 && py<address.getY()+16;
            address.setFocused(inside);
            if (inside) {
                address.mouseClicked(Math.clamp(px,address.getX(),address.getX()+address.getWidth()-1),address.getY()+3,button);
                return true;
            }
        }
        for (int i=hits.size()-1;i>=0;i--) {
            Hit hit=hits.get(i);
            if (!hit.rect().contains(px,py) || hit.clip()!=null && !hit.clip().contains(px,py)) continue;
            CommunityFx.sound("click");
            hit.action().run();
            return true;
        }
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        int shift=(int)Math.round(dy*28);
        if (layout.sidebar().contains(layout.localX(x),layout.localY(y))) sidebarScroll=Math.clamp(sidebarScroll-shift,0,sidebarLimit);
        else scroll=Math.clamp(scroll-shift,0,limit);
        return true;
    }
    @Override public boolean charTyped(char character,int mods) {
        return writing() && address.isFocused() && address.charTyped(character,mods);
    }
    @Override public boolean keyPressed(int code,int scan,int mods) {
        if (writing() && address.isFocused()) {
            if (code==256 || code==257 || code==335) {address.setFocused(false);return true;}
            if (address.keyPressed(code,scan,mods)) return true;
        }
        if (code==256) { back(); return true; }
        if (code==267 || code==264) { scroll=Math.min(limit,scroll+(code==267?160:28)); return true; }
        if (code==266 || code==265) { scroll=Math.max(0,scroll-(code==266?160:28)); return true; }
        return super.keyPressed(code,scan,mods);
    }
    @Override public boolean isPauseScreen() { return false; }
}
