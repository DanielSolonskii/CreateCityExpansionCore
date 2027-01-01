package com.example.examplemod.client.screen;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.city.CityMember;
import com.example.examplemod.network.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.map.CityEmblemRenderer;
import com.example.examplemod.client.map.DispatchMotion;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.*;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;
import static com.example.examplemod.client.screen.WorldMapChrome.WARNING;
/** Shared community workspace; existing profile, chat and map screens remain the same trusted views. */
public final class CommunityScreen extends Screen {
    private final Screen parent;private CommunityLayout layout;private CompoundTag state=new CompoundTag();private UUID pending,city,member,inviteTarget;private int section,scroll,page,memberPage,chosenRole=-1;private long requested,last,transition,opened;private String result="loading";private boolean rolePicker,inContent;private int contentHeight;private double lineLeft=Double.NaN,lineRight;private long motionAt;
    private final List<Hit> hits=new ArrayList<>();private record Hit(CommunityLayout.Rect r,Runnable run,boolean enabled,boolean content){}
    private Runnable membershipAction;private Component membershipQuestion;
    private CommunityRequestPayload.Action lastAction=CommunityRequestPayload.Action.VIEW;
    private CommunityScreen(Screen parent){super(tr("title"));this.parent=parent;}
    public static void open(Screen parent) {
        if (SocialHubScreen.current() == null) SocialHubScreen.openLast(parent);
        else CommunityDashboard.open(parent);
    }
    public static void openOwnCity(Screen parent){var v=new CommunityScreen(parent);v.section=3;v.ownCityOnReply=true;v.ownCityMode=true;SocialHubScreen.show(parent,v,SocialHubScreen.Section.CITY);}
    public static void openRelations(Screen parent){var v=new CommunityScreen(parent);v.section=3;v.ownCityOnReply=true;v.ownCityMode=true;v.relationsMode=true;SocialHubScreen.show(parent,v,SocialHubScreen.Section.CITY);}
    public static void openCity(Screen parent,UUID id){var v=new CommunityScreen(parent);v.section=3;v.city=id;SocialHubScreen.show(parent,v,SocialHubScreen.Section.CITY);}
    private boolean ownCityOnReply,ownCityMode,relationsMode;private int relationsPage;
    public boolean homeView(){return section==0&&inviteTarget==null;}
    public boolean settingsView(){return section==5;}
    public boolean ownCityView(){return ownCityMode;}
    public static void openMember(Screen parent,UUID target){var v=new CommunityScreen(parent);v.section=3;v.member=target;SocialHubScreen.show(parent,v,v.section==3?SocialHubScreen.Section.CITY:SocialHubScreen.Section.HOME);}
    public static void openRoles(Screen parent,UUID target){var v=new CommunityScreen(parent);v.section=3;v.member=target;v.rolePicker=true;SocialHubScreen.show(parent,v,v.section==3?SocialHubScreen.Section.CITY:SocialHubScreen.Section.HOME);}
    public static void invite(Screen parent,UUID target){var v=new CommunityScreen(parent);v.inviteTarget=target;v.section=0;SocialHubScreen.show(parent,v,v.section==3?SocialHubScreen.Section.CITY:SocialHubScreen.Section.HOME);}
    public static void settings(Screen parent){var v=new CommunityScreen(parent);v.section=5;SocialHubScreen.show(parent,v,v.section==3?SocialHubScreen.Section.CITY:SocialHubScreen.Section.HOME);}
    public static void accept(CommunityStatePayload p){SocialHubScreen.acceptCommunity(p);var v=SocialHubScreen.find(CommunityScreen.class,s->s.pending!=null&&p.data().hasUUID("Request")&&s.pending.equals(p.data().getUUID("Request")));if(v==null)return;
        v.pending=null;v.last=net.minecraft.Util.getMillis();v.result=p.data().getString("Result");if(v.result.equals("busy"))return;v.state=p.data();v.page=v.state.getInt("Page");v.memberPage=v.state.getInt("MemberPage");v.relationsPage=v.state.getInt("RelationsPage");if(v.ownCityOnReply){v.ownCityOnReply=false;if(v.state.hasUUID("OwnCity"))v.city=v.state.getUUID("OwnCity");}
        if((v.rolePicker||v.section==3&&v.member!=null)&&v.state.hasUUID("City"))v.city=v.state.getUUID("City");
        if(v.ownCityMode&&!v.state.hasUUID("OwnCity")&&v.state.getList("Memberships",10).isEmpty()){v.city=null;v.member=null;v.rolePicker=false;}
        if(v.result.equals("ok")&&v.lastAction==CommunityRequestPayload.Action.KICK){v.rolePicker=false;v.member=null;v.scroll=0;}
        if(!v.lastActionView){CommunityFx.sound(v.result.equals("ok")?"success":"error");v.transition=v.last;}v.lastActionView=true;
    }
    private boolean lastActionView=true;
    private static Component tr(String key,Object...args){return Component.translatable("gui.createcityexpansioncore.community."+key,args);}
    @Override protected void init(){layout=CommunityLayout.calculate(width,height);var hub=SocialHubScreen.geometry(this);if(hub!=null)layout=new CommunityLayout(620,hub.pageHeight(),hub.scale(),hub.pageX(620),hub.pageY(),true);CommunityFx.load();if(opened==0){opened=transition=net.minecraft.Util.getMillis();CommunityFx.sound("open");}pending=null;request(CommunityRequestPayload.Action.VIEW,null,null,memberPage);}
    private void request(CommunityRequestPayload.Action a,UUID target,UUID token,int value){if(pending!=null)return;pending=UUID.randomUUID();requested=net.minecraft.Util.getMillis();lastAction=a;lastActionView=a==CommunityRequestPayload.Action.VIEW;PacketDistributor.sendToServer(new CommunityRequestPayload(pending,a,city,a==CommunityRequestPayload.Action.VIEW&&target==null?member:target,token,value,relationsMode?relationsPage:page,""));}
    @Override public void tick(){if(minecraft.player==null||minecraft.getConnection()==null){minecraft.setScreen(null);return;}long now=net.minecraft.Util.getMillis();if(pending!=null&&now-requested>8000){pending=null;result="timeout";}if(pending==null&&membershipAction==null&&now-last>5000)request(CommunityRequestPayload.Action.VIEW,null,null,memberPage);}
    private float offset(){return 7*(1-CommunityFx.ease((net.minecraft.Util.getMillis()-opened)/180.0));}
    private void section(int s){section=s;scroll=0;transition=net.minecraft.Util.getMillis();chosenRole=-1;rolePicker=false;CommunityFx.sound("click");}
    private void label(GuiGraphics g,Component text,int x,int y,int width,int color){if(inContent)contentHeight=Math.max(contentHeight,y+11+scroll-layout.body().y());g.drawString(font,fit(font,text,Math.max(1,width)),x,y,color,false);}
    private final SocialHubIcons.HoverMotion hoverMotion = new SocialHubIcons.HoverMotion();
    private void button(GuiGraphics g,CommunityLayout.Rect r,Component label,Runnable run,boolean enabled,boolean primary,double mx,double my){
        var bounds = new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height());
        SocialHubIcons.paintButton(g,font,bounds,SocialHubIcons.buttonCaption(label),SocialHubIcons.buttonIcon(label),
                hoverMotion,layout.hit(r,inContent,mx,my),enabled,false,primary);
        if(inContent)contentHeight=Math.max(contentHeight,r.bottom()+scroll-layout.body().y());hits.add(new Hit(r,run,enabled,inContent));
    }
    private void row(GuiGraphics g,int y,SocialHubIcons.Icon icon,Component title,Component subtitle,Runnable action,double mx,double my) {
        var r=layout.row(y,42);
        boolean over=layout.hit(r,true,mx,my);
        float hover = highlightRow(g,r,over,false);
        icon.draw(g,r.x()+10,y+13,over,hover);
        label(g,title,r.x()+36,y+8,r.width()-68,TEXT);
        label(g,subtitle,r.x()+36,y+25,r.width()-68,MUTED);
        SocialHubIcons.Icon.CHEVRON.draw(g,r.right()-24,y+13,over,hover);
        contentHeight=Math.max(contentHeight,r.bottom()+scroll-layout.body().y());
        hits.add(new Hit(r,action,true,true));
    }

    private boolean viewingCity() {
        return section==3 && !rolePicker && city!=null && state.hasUUID("City") && city.equals(state.getUUID("City"));
    }

    private Component cityRole(CompoundTag entry) {
        if(entry.getBoolean("Additional")) return Component.translatable("role.createcityexpansioncore.operator_manager");
        return Component.translatable("role.createcityexpansioncore."+state.getString("OwnRole").toLowerCase(Locale.ROOT));
    }

    private float highlightRow(GuiGraphics g, CommunityLayout.Rect r, boolean hovered, boolean selected) {
        var bounds = new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height());
        float hover = CommunityFx.reduced ? (hovered ? 1 : 0) : hoverMotion.amount(bounds,hovered);
        int fill = selected ? 0xFF3C3529 : DispatchMotion.tint(INSET,RAISED,hover);
        rounded(g,r.x(),r.y(),r.width(),r.height(),4,fill);
        int half = Math.round((r.height()/2f-6)*(selected ? 1 : hover));
        int mid = r.y()+r.height()/2;
        if (half>0) g.fill(r.x(),mid-half,r.x()+2,mid+half,ACCENT);
        return CommunityFx.reduced ? 0 : hover;
    }

    private static final int[] ROOFLINE = {9,15,12,23,17,11,14};

    private void skyline(GuiGraphics g, int x, int ground) {
        long age = net.minecraft.Util.getMillis()-opened;
        for (int i=0;i<ROOFLINE.length;i++) {
            int left = x+i*12;
            int height = Math.round(ROOFLINE[i]*CommunityFx.ease((age-i*38)/320.0));
            if (height<2) continue;
            int roof = ground-height;
            g.fill(left,roof,left+11,ground,0xFF17262A);
            g.fill(left,roof,left+11,roof+2,0xFF75918A);
            for (int floor=0;floor*5+6<=height;floor++) {
                int y = ground-floor*5-4;
                int lit = (i+floor)%3;
                g.fill(left+2,y,left+4,y+2,lit==0 ? 0xFFFFCE83 : 0xFF526669);
                g.fill(left+7,y,left+9,y+2,lit==1 ? 0xFFFFCE83 : 0xFF526669);
            }
        }
        g.fill(x-3,ground,x+86,ground+1,0xFF75918A);
        if (CommunityFx.reduced || age>500) {
            int mast = x+41;
            int wave = !CommunityFx.reduced && (age/420)%2==0 ? 1 : 0;
            g.fill(mast,ground-31,mast+1,ground-23,ACCENT);
            g.fill(mast+1,ground-31,mast+5,ground-27,0xFFFFCE83);
            g.fill(mast+5,ground-31+wave,mast+9,ground-27+wave,ACCENT);
        }
    }

    private void heading(GuiGraphics g) {
        boolean cityPage = section==3 && !rolePicker;
        int right = layout.width()-(layout.embedded()?12:132);
        rounded(g,12,5,right-12,38,5,cityPage ? 0xFF29403E : RAISED);
        if (cityPage) skyline(g,right-99,39);
        if (!viewingCity()) {
            var icon = settingsView() ? SocialHubIcons.Icon.SETTINGS : rolePicker ? SocialHubIcons.Icon.REPRESENTATIVE
                    : cityPage ? SocialHubIcons.Icon.CITY : SocialHubIcons.Icon.HOME;
            icon.draw(g,24,16,true,0);
            var title = settingsView() ? tr("settings") : rolePicker ? tr("role_title")
                    : cityPage ? (ownCityMode ? SocialHubScreen.tr("section.city") : tr("cities")) : tr("title");
            label(g,title,50,20,right-50-(cityPage?112:12),TEXT);
            return;
        }
        var profile=CityPublicDirectory.profile(city);
        if (profile!=null) CityEmblemRenderer.draw(g,profile.identity(),profile.colour(),16,7,1);
        else SocialHubIcons.Icon.CITY.draw(g,24,15,true,0);
        int width=right-57-112;
        label(g,Component.literal(state.getString("Name")),57,11,width,TEXT);
        Component subtitle=tr("residents",state.getInt("MemberTotal"));
        for(Tag raw:state.getList("Memberships",10)) {
            var entry=(CompoundTag)raw;
            if (city.equals(entry.getUUID("Id"))) {
                subtitle=cityRole(entry).copy().append("  ·  ").append(subtitle);
                break;
            }
        }
        label(g,subtitle,57,27,width,0xFFB7DCCD);
    }

    private void cityChoice(GuiGraphics g,CompoundTag entry,int y,double mx,double my) {
        UUID id=entry.getUUID("Id");
        boolean current=id.equals(city);
        var r=layout.row(y,28);
        var bounds=new WorldMapUiLayout.Rect(r.x(),y,r.width(),r.height());
        Component name=Component.literal(entry.getString("Name")).append("  ·  ").append(cityRole(entry));
        SocialHubIcons.paintButton(g,font,bounds,name,current?SocialHubIcons.Icon.CHECK:SocialHubIcons.Icon.CITY,
                hoverMotion,layout.hit(r,true,mx,my),pending==null||current,current,false);
        contentHeight=Math.max(contentHeight,r.bottom()+scroll-layout.body().y());
        hits.add(new Hit(r,()->{
            city=id; member=null; memberPage=scroll=relationsPage=0; rolePicker=relationsMode=false;
            request(CommunityRequestPayload.Action.VIEW,null,null,0);
        },pending==null&&!current,true));
    }

    private void resident(GuiGraphics g,CompoundTag t,UUID id,int y,double mx,double my) {
        var r=layout.row(y,42);
        boolean over=layout.hit(r,true,mx,my), online=t.getBoolean("Online");
        float hover = highlightRow(g,r,over,id.equals(member));
        var info=minecraft.getConnection()==null?null:minecraft.getConnection().getPlayerInfo(id);
        PlayerFaceRenderer.draw(g,info==null?DefaultPlayerSkin.get(id):info.getSkin(),r.x()+9,y+8,26);
        int x=r.x()+45;
        label(g,Component.literal(ClientPlayerNames.display(id,t.getString("Name"))),x,y+8,r.width()-182,TEXT);
        label(g,Component.translatable("role.createcityexpansioncore."+t.getString("Role").toLowerCase(Locale.ROOT)),
                x,y+25,r.width()-182,MUTED);
        int color=online?0xFF88C4A9:MUTED;
        rounded(g,r.right()-123,y+18,5,5,2,color);
        label(g,SocialHubScreen.tr(online?"online":"offline"),r.right()-112,y+17,82,color);
        SocialHubIcons.Icon.CHEVRON.draw(g,r.right()-24,y+13,over,hover);
        contentHeight=Math.max(contentHeight,r.bottom()+scroll-layout.body().y());
        hits.add(new Hit(r,()->{
            member=id; chosenRole=-1;
            SocialHubScreen.inspect(id);
            request(CommunityRequestPayload.Action.VIEW,id,null,memberPage);
        },true,true));
    }

    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float pt){double mx=layout.localX(mouseX),my=layout.localY(mouseY)-offset();hits.clear();hoverMotion.beginFrame();if(!SocialHubScreen.embedded(this))g.fill(0,0,width,height,0x88090E10);g.pose().pushPose();g.pose().translate(layout.x(),layout.y(),0);g.pose().scale(layout.scale(),layout.scale(),1);g.pose().translate(0,offset(),0);panel(g,0,0,layout.width(),layout.height());
        heading(g);if(!SocialHubScreen.embedded(this)){button(g,layout.settings(),tr("settings"),()->section(5),true,false,mx,my);button(g,layout.close(),Component.literal("×"),this::onClose,true,false,mx,my);}
        double a=CommunityFx.ease((net.minecraft.Util.getMillis()-transition)/180.0);
        if(!SocialHubScreen.embedded(this)){
        String[] nav={"home","players","messages","cities","profile"};for(int i=0;i<5;i++){final int index=i;button(g,layout.nav(i),tr(nav[i]),()->{if(index==1)PlayerProfileScreen.openSearch(this);else if(index==2)SocialScreen.open(this,null);else if(index==4)PlayerProfileScreen.open(this,minecraft.player.getUUID());else section(index);},true,false,mx,my);}
        var selected=layout.nav(section==5?0:section);long motionNow=net.minecraft.Util.getMillis();double blend=CommunityFx.reduced?1:1-Math.exp(-Math.min(50,motionAt==0?16:motionNow-motionAt)/55.0);motionAt=motionNow;
        if(Double.isNaN(lineLeft)){lineLeft=selected.x()+6;lineRight=selected.right()-6;}lineLeft+=(selected.x()+6-lineLeft)*blend;lineRight+=(selected.right()-6-lineRight)*blend;
        g.fill((int)Math.round(lineLeft),selected.bottom()-2,(int)Math.round(lineRight),selected.bottom()-1,ACCENT);
        }
        var body=layout.body();rounded(g,body.x(),body.y(),body.width(),body.height(),5,SURFACE);var clip=layout.screen(body,offset());g.flush();g.enableScissor(clip.x(),clip.y(),clip.right(),clip.bottom());
        contentHeight=0;inContent=true;try{if(rolePicker)roles(g,mx,my);else if(section==5)settings(g,mx,my);else if(section==3)cities(g,mx,my);else home(g,mx,my);
            if(a<1)g.fill(body.x(),body.y(),body.right(),body.bottom(),((int)(75*(1-a))<<24)|(SURFACE&0xFFFFFF));
        }finally{inContent=false;g.flush();g.disableScissor();}
        scroll=Math.clamp(scroll,0,Math.max(0,contentHeight-body.height()));
        if(contentHeight>body.height()) {
            int thumb = Math.max(16,body.height()*body.height()/contentHeight);
            int top = body.y()+(body.height()-thumb)*scroll/(contentHeight-body.height());
            g.fill(body.right()-4,body.y(),body.right()-2,body.bottom(),INSET);
            g.fill(body.right()-4,top,body.right()-2,top+thumb,ACCENT);
        }
        boolean directory = section==3 && city==null && !ownCityMode && !rolePicker;
        boolean showStatus = (!result.equals("ok") && !(state.isEmpty() && section==3 && !rolePicker))
                || directory && state.getInt("Total")>12;
        if(showStatus) {
            var status = result.equals("ok") ? Component.literal((page+1)+" / "+Math.max(1,(state.getInt("Total")+11)/12))
                    : tr("result."+result);
            label(g,status,54,layout.height()-25,layout.width()-108,result.equals("ok")||result.equals("loading")?MUTED:WARNING);
        }
        boolean canChooseCity = section==3 && city!=null && (!ownCityMode || state.getList("Memberships",10).size()>1);
        if (rolePicker || canChooseCity || directory && page>0) {
            button(g,layout.footer(false),Component.literal("‹"),()->{
                if(rolePicker) {rolePicker=false; chosenRole=-1;}
                else if(city!=null) {
                    city=null;member=null;relationsMode=false;state.remove("City");
                } else {page--;request(CommunityRequestPayload.Action.VIEW,null,null,0);}
                scroll=0;
            },pending==null,false,mx,my);
        }
        if(directory && (page+1)*12<state.getInt("Total"))
            button(g,layout.footer(true),Component.literal("›"),()->{page++;scroll=0;request(CommunityRequestPayload.Action.VIEW,null,null,0);},pending==null,false,mx,my);
        if(membershipAction!=null){hits.clear();g.fill(0,0,layout.width(),layout.height(),0xBD0B1012);var r=layout.membershipModal();panel(g,r.x(),r.y(),r.width(),r.height());label(g,tr("membership.confirm"),r.x()+12,r.y()+12,r.width()-24,ACCENT);g.drawWordWrap(font,membershipQuestion,r.x()+12,r.y()+34,r.width()-24,TEXT);button(g,layout.membershipConfirm(false),tr("membership.cancel"),()->membershipAction=null,true,false,mx,my);button(g,layout.membershipConfirm(true),tr("membership.proceed"),()->{var action=membershipAction;membershipAction=null;action.run();},pending==null,true,mx,my);}
        g.flush();g.pose().popPose();
    }
    private void home(GuiGraphics g,double mx,double my){int y=layout.body().y()+12-scroll;label(g,tr("greeting",SocialHubScreen.playerName(state.getString("SelfName"))),layout.body().x()+12,y,layout.body().width()-24,TEXT);y+=23;
        row(g,y,SocialHubIcons.Icon.MESSAGES,tr("messages_count",state.getInt("Unread")),tr("open_messages"),()->SocialScreen.open(this,null),mx,my);y+=49;
        row(g,y,SocialHubIcons.Icon.FRIENDS,tr("requests_count",state.getInt("FriendRequests")),tr("open_friends"),()->SocialScreen.openRequests(this),mx,my);y+=49;
        row(g,y,SocialHubIcons.Icon.ALLIANCE,AllianceScreen.tr("title"),AllianceScreen.tr("community_entry"),()->AllianceScreen.open(this,null),mx,my);y+=49;
        if(state.hasUUID("OwnCity")){row(g,y,SocialHubIcons.Icon.CITY,tr("membership.my_city",state.getString("OwnName")),tr("membership.my_city_hint"),()->{city=state.getUUID("OwnCity");section(3);request(CommunityRequestPayload.Action.VIEW,null,null,0);},mx,my);y+=49;}
        if(state.getInt("CouncilVotes")>0&&state.hasUUID("AllianceId")){row(g,y,SocialHubIcons.Icon.ALLIANCE,SocialHubScreen.tr("pending_votes",state.getInt("CouncilVotes")),Component.literal(state.getString("AllianceName")),()->AllianceScreen.openCouncil(this,state.getUUID("AllianceId")),mx,my);y+=49;}
        if(state.getInt("AllianceInvites")>0){row(g,y,SocialHubIcons.Icon.ALLIANCE,SocialHubScreen.tr("alliance_invites",state.getInt("AllianceInvites")),SocialHubScreen.tr("alliance_invite_hint"),()->AllianceScreen.open(this,null),mx,my);y+=49;}
        if(inviteTarget!=null){button(g,layout.row(y,26),tr("invite_player"),()->request(CommunityRequestPayload.Action.INVITE,inviteTarget,null,0),pending==null&&state.hasUUID("OwnCity")&&state.getBoolean("CanInvite"),true,mx,my);y+=34;}
        for(Tag raw:state.getList("Invites",Tag.TAG_COMPOUND)){var t=(CompoundTag)raw;var r=layout.row(y,76);rounded(g,r.x(),r.y(),r.width(),r.height(),4,INSET);label(g,tr(t.getBoolean("Incoming")?"city_invite":"outgoing",t.getString("Name"),ClientPlayerNames.display(t.getUUID("Target"),t.getString("Player"))),r.x()+10,y+9,r.width()-20,ACCENT);label(g,Component.literal(t.contains("Inviter")?ClientPlayerNames.display(null,t.getString("Inviter")):""),r.x()+10,y+26,r.width()-20,MUTED);
            UUID cityId=t.getUUID("City");int bx=r.x()+8,by=y+45;button(g,new CommunityLayout.Rect(bx,by,110,23),tr("open_city"),()->{city=cityId;section(3);request(CommunityRequestPayload.Action.VIEW,null,null,0);},pending==null,false,mx,my);
            if(t.getBoolean("Incoming")){button(g,new CommunityLayout.Rect(bx+118,by,106,23),tr("decline"),()->respond(t,false),pending==null,false,mx,my);button(g,new CommunityLayout.Rect(bx+232,by,106,23),tr("accept"),()->respond(t,true),pending==null,true,mx,my);}else button(g,new CommunityLayout.Rect(bx+118,by,106,23),tr("revoke"),()->{city=cityId;request(CommunityRequestPayload.Action.REVOKE,t.getUUID("Target"),t.getUUID("Token"),0);},pending==null,false,mx,my);y+=84;
        }
        for(Tag raw:state.getList("Projects",Tag.TAG_COMPOUND)){var t=(CompoundTag)raw;row(g,y,SocialHubIcons.Icon.PROJECTS,Component.literal(t.getString("Title")),Component.translatable("gui.createcityexpansioncore.projects.status."+t.getString("Status").toLowerCase(Locale.ROOT)),this::openMap,mx,my);y+=49;}
        if(state.getList("Invites",10).isEmpty()&&state.getList("Projects",10).isEmpty())g.drawWordWrap(font,tr("calm"),layout.body().x()+12,y+10,layout.body().width()-24,MUTED);
    }
    private void openMap(){com.example.examplemod.client.CityPublicDirectory.open(null);minecraft.setScreen(SocialHubScreen.retainMap(new PolishedWorldMapScreen(com.example.examplemod.client.CityWorldMapSession.INSTANCE)));}
    private void respond(CompoundTag t,boolean accept){city=t.getUUID("City");request(accept?CommunityRequestPayload.Action.ACCEPT:CommunityRequestPayload.Action.DECLINE,null,t.getUUID("Token"),0);}
    private void cities(GuiGraphics g,double mx,double my){int y=layout.body().y()+12-scroll;
        if (state.isEmpty()) {
            label(g,tr("result."+result),layout.body().x()+12,y,layout.body().width()-24,MUTED);
            return;
        }
        var memberships=state.getList("Memberships",10);
        boolean choices=ownCityMode&&(memberships.size()>1||!state.hasUUID("OwnCity"));
        if (ownCityMode && !relationsMode && minecraft.getConnection() != null
                && minecraft.getConnection().getCommands().getRoot().getChild("cities") != null) {
            button(g,layout.row(y,26),tr("recruitment"),()->{
                if (minecraft.getConnection() == null) return;
                minecraft.setScreen(new net.minecraft.client.gui.screens.ChatScreen(""));
                minecraft.getConnection().sendCommand("cities");
            },true,true,mx,my);
            y+=34;
        }
        if(city!=null && !viewingCity()) {
            label(g,SocialHubScreen.tr(pending==null?"unavailable":"loading"),layout.body().x()+12,y,layout.body().width()-24,MUTED);
            y+=24;
        }
        if(viewingCity() && !state.getString("Description").isBlank()) {
            var lines=font.split(Component.literal(state.getString("Description")),layout.body().width()-24);
            for(int i=0;i<Math.min(3,lines.size());i++)g.drawString(font,lines.get(i),layout.body().x()+12,y+i*11,MUTED,false);
            y+=Math.min(3,lines.size())*11+12;
        }
        if(choices) {
            label(g,tr("choose_city"),layout.body().x()+12,y,layout.body().width()-24,MUTED);
            y+=17;
            for(Tag raw:memberships) {
                cityChoice(g,(CompoundTag)raw,y,mx,my);
                y+=34;
            }
            y+=5;
        }
        if(city!=null&&!viewingCity() || city==null&&ownCityMode&&!memberships.isEmpty())return;
        if(city==null&&ownCityMode&&!state.hasUUID("OwnCity")){
            label(g,SocialHubScreen.tr("no_city_title"),layout.body().x()+12,y,layout.body().width()-24,ACCENT);y+=26;
            var intro=SocialHubScreen.tr("no_city_body");
            g.drawWordWrap(font,intro,layout.body().x()+12,y,layout.body().width()-24,TEXT);
            y+=font.wordWrapHeight(intro,layout.body().width()-24)+18;
            button(g,layout.row(y,26),SocialHubScreen.tr("browse_cities"),()->ownCityMode=false,pending==null,true,mx,my);y+=34;
            button(g,layout.row(y,26),SocialHubScreen.tr("founding_help"),()->minecraft.setScreen(OnboardingHelpScreen.recipe(minecraft.screen)),true,false,mx,my);y+=34;
            button(g,layout.row(y,26),SocialHubScreen.tr("invitations"),()->section(0),true,false,mx,my);return;
        }
        if(city==null){for(Tag raw:state.getList("Cities",10)){var t=(CompoundTag)raw;row(g,y,SocialHubIcons.Icon.CITY,Component.literal(t.getString("Name")),tr("city_summary",t.getInt("Members"),t.getInt("Level")),()->{city=t.getUUID("Id");scroll=0;memberPage=0;request(CommunityRequestPayload.Action.VIEW,null,null,0);},mx,my);y+=49;}return;}
        var actions = layout.row(y, 25);
        if (WallScreen.enhanced()) {
            UUID cityId = city;
            String name = state.getString("Name");
            var share = new CommunityLayout.Rect(actions.right() - 112, y, 112, actions.height());
            button(g, share, CommunityPage.tr("wall.share"),
                    () -> WallScreen.share(this, WallRequestPayload.LinkKind.CITY, cityId, name), true, false, mx, my);
            actions = new CommunityLayout.Rect(actions.x(), y, actions.width() - share.width() - 8, actions.height());
        }
        button(g, actions, AllianceScreen.tr("city_entry"), () -> AllianceScreen.open(this, city), pending == null, false, mx, my);
        y += 33;
        if(state.hasUUID("OwnCity")&&city.equals(state.getUUID("OwnCity"))){button(g,layout.row(y,25),SocialHubScreen.tr(relationsMode?"members_back":"city_relations"),()->{relationsMode=!relationsMode;relationsPage=0;scroll=0;request(CommunityRequestPayload.Action.RELATIONS,null,null,0);},pending==null,false,mx,my);y+=33;if(relationsMode){relations(g,y,mx,my);return;}}
        label(g,tr("residents",state.getInt("MemberTotal")),layout.body().x()+12,y+4,layout.body().width()-24,ACCENT);
        y+=22;
        for(Tag raw:state.getList("Members",10)) {
            var t=(CompoundTag)raw;
            UUID id=t.getUUID("Id");
            boolean selected=id.equals(member);
            resident(g,t,id,y,mx,my);
            y+=49;
            if(selected){int x=layout.body().x()+12;button(g,new CommunityLayout.Rect(x,y,115,24),tr("open_profile"),()->{if(!SocialHubScreen.inspect(id))PlayerProfileScreen.open(this,id);},true,false,mx,my);button(g,new CommunityLayout.Rect(x+123,y,105,24),tr("write"),()->SocialScreen.open(this,id),!id.equals(minecraft.player.getUUID()),false,mx,my);if(t.getBoolean("Assignable"))button(g,new CommunityLayout.Rect(x+236,y,118,24),tr("change_role"),()->{rolePicker=true;scroll=0;},true,true,mx,my);y+=33;y=membershipActions(g,y,mx,my);}
        }
        if(state.getInt("MemberTotal")>16) {
            button(g,layout.row(y,24),tr("next_members"),()->{
                memberPage=(memberPage+1)%((state.getInt("MemberTotal")+15)/16);
                scroll=0;
                request(CommunityRequestPayload.Action.VIEW,null,null,memberPage);
            },pending==null,false,mx,my);
            y+=33;
        }
        if(state.hasUUID("OwnCity")&&city.equals(state.getUUID("OwnCity"))) {
            boolean owner=state.getString("OwnRole").equals("OWNER");
            var r=layout.row(y+14,25);
            g.fill(r.x(),y+4,r.right(),y+5,EDGE);
            button(g,r,tr("membership.leave"),()->confirmMembership(tr("membership.leave_confirm",state.getString("Name")),
                    ()->request(CommunityRequestPayload.Action.LEAVE,null,null,0)),pending==null&&!owner,false,mx,my);
            if(owner) {
                var hint=tr("membership.owner_hint");
                g.drawWordWrap(font,hint,r.x(),r.bottom()+8,r.width(),MUTED);
                contentHeight=Math.max(contentHeight,r.bottom()+12+font.wordWrapHeight(hint,r.width())+scroll-layout.body().y());
            }
        }
    }
    private void relations(GuiGraphics g,int y,double mx,double my){
        button(g,layout.row(y,25),DiplomacyScreen.tr("title"),
                () -> com.example.examplemod.diplomacy.DiplomacyClient.open(null),pending==null,true,mx,my);
        y+=33;
        Component hint=SocialHubScreen.tr("relations_hint");g.drawWordWrap(font,hint,layout.body().x()+12,y,layout.body().width()-24,MUTED);y+=font.wordWrapHeight(hint,layout.body().width()-24)+12;
        boolean manage=state.getBoolean("Manage")&&state.getBoolean("PylonAccess");
        for(Tag raw:state.getList("Relations",10)){var t=(CompoundTag)raw;var r=layout.row(y,91);rounded(g,r.x(),r.y(),r.width(),r.height(),4,INSET);label(g,Component.literal(t.getString("Name")),r.x()+10,y+9,r.width()-130,TEXT);label(g,Component.translatable("gui.createcityexpansioncore.relations.status."+t.getString("Status")),r.x()+10,y+26,r.width()-130,ACCENT);label(g,SocialHubScreen.tr(t.getBoolean("IncomingAccess")?"incoming_access":"no_incoming_access"),r.x()+10,y+43,r.width()-20,MUTED);
            int half=(r.width()-26)/2;UUID target=t.getUUID("Id");int trust=t.getBoolean("Trust")?0:1,access=t.getBoolean("Access")?0:1;
            button(g,new CommunityLayout.Rect(r.right()-116,y+8,108,23),DiplomacyScreen.tr("title"),
                    () -> com.example.examplemod.diplomacy.DiplomacyClient.open(target),pending==null,false,mx,my);
            button(g,new CommunityLayout.Rect(r.x()+8,y+61,half,23),Component.translatable("gui.createcityexpansioncore.relations."+(trust==1?"add":"remove")),()->request(CommunityRequestPayload.Action.SET_TRUST,target,null,trust),pending==null&&manage,false,mx,my);
            button(g,new CommunityLayout.Rect(r.x()+18+half,y+61,half,23),SocialHubScreen.tr(access==1?"allow_land":"deny_land"),()->confirmMembership(SocialHubScreen.tr(access==1?"allow_land_confirm":"deny_land_confirm",t.getString("Name")),()->request(CommunityRequestPayload.Action.SET_TERRITORY,target,null,access)),pending==null&&manage,t.getBoolean("Access"),mx,my);y+=99;
        }
        if(state.getInt("RelationsTotal")==0){label(g,SocialHubScreen.tr("no_other_cities"),layout.body().x()+12,y,layout.body().width()-24,MUTED);y+=25;}
        if(!manage){g.drawWordWrap(font,tr("membership.pylon_hint"),layout.body().x()+12,y,layout.body().width()-24,MUTED);y+=font.wordWrapHeight(tr("membership.pylon_hint"),layout.body().width()-24)+10;}
        if(state.getInt("RelationsTotal")>16){int half=(layout.body().width()-34)/2;int px=layout.body().x()+12;button(g,new CommunityLayout.Rect(px,y,half,24),Component.literal("‹"),()->{relationsPage--;scroll=0;request(CommunityRequestPayload.Action.RELATIONS,null,null,0);},pending==null&&relationsPage>0,false,mx,my);button(g,new CommunityLayout.Rect(px+half+10,y,half,24),Component.literal("›"),()->{relationsPage++;scroll=0;request(CommunityRequestPayload.Action.RELATIONS,null,null,0);},pending==null&&(relationsPage+1)*16<state.getInt("RelationsTotal"),false,mx,my);}
    }
    private void roles(GuiGraphics g,double mx,double my) {
        int y=layout.body().y()+12-scroll;
        if(!state.getBoolean("Manage")) {
            Component status=state.isEmpty() ? tr("result."+result) : tr("result.permission");
            label(g,status,layout.body().x()+12,y,layout.body().width()-24,MUTED);
            return;
        }
        if(member!=null && state.hasUUID("Selected") && member.equals(state.getUUID("Selected"))) {
            var target=Component.literal(ClientPlayerNames.display(member,state.getString("SelectedName"))).append("  ·  ").append(state.getString("Name"));
            label(g,target,layout.body().x()+12,y,layout.body().width()-24,ACCENT);
            y+=22;
        }
        for(var role:CityMember.Role.values()) {
            if(role==CityMember.Role.OPERATOR_MANAGER || role==CityMember.Role.OWNER) continue;
            String key=role.name().toLowerCase(Locale.ROOT);
            Component rights=tr("rights."+key);
            int height=Math.max(47,font.wordWrapHeight(rights,layout.body().width()-40)+35);
            var r=layout.row(y,height);
            boolean selected=chosenRole==role.ordinal();
            highlightRow(g,r,pending==null && layout.hit(r,true,mx,my),selected);
            label(g,Component.translatable("role.createcityexpansioncore."+key),r.x()+10,y+9,
                    r.width()-40,selected ? ACCENT : TEXT);
            if(selected) SocialHubIcons.Icon.CHECK.draw(g,r.right()-26,y+5,true,0);
            g.drawWordWrap(font,rights,r.x()+10,y+25,r.width()-20,MUTED);
            hits.add(new Hit(r,()->chosenRole=role.ordinal(),pending==null,true));
            y+=r.height()+7;
        }
        button(g,layout.row(y,26),tr("assign_role"),()->{request(CommunityRequestPayload.Action.ROLE,member,null,chosenRole);rolePicker=false;scroll=0;},pending==null&&chosenRole>=0,true,mx,my);y+=34;membershipActions(g,y,mx,my);
    }
    private void confirmMembership(Component text,Runnable action){membershipQuestion=text;membershipAction=action;}
    private int membershipActions(GuiGraphics g,int y,double mx,double my){
        if(member==null||!state.hasUUID("Selected")||!member.equals(state.getUUID("Selected")))return y;
        if(state.getBoolean("CanKick")){UUID target=member;button(g,layout.row(y,25),tr("membership.kick"),()->confirmMembership(tr("membership.kick_confirm",ClientPlayerNames.display(member,state.getString("SelectedName")),state.getString("Name")),()->request(CommunityRequestPayload.Action.KICK,target,null,0)),pending==null,false,mx,my);y+=33;}
        if(state.getBoolean("CanTransfer")){UUID target=member;button(g,layout.row(y,25),tr("membership.transfer"),()->confirmMembership(tr("membership.transfer_confirm",state.getString("Name"),ClientPlayerNames.display(member,state.getString("SelectedName"))),()->request(CommunityRequestPayload.Action.TRANSFER,target,null,0)),pending==null,false,mx,my);y+=33;}
        if(state.getBoolean("Manage")&&!state.getBoolean("PylonAccess")){g.drawWordWrap(font,tr("membership.pylon_hint"),layout.body().x()+12,y,layout.body().width()-24,MUTED);y+=font.wordWrapHeight(tr("membership.pylon_hint"),layout.body().width()-24)+8;}
        return y;
    }
    private final Map<String, DispatchMotion.Transition> toggles = new HashMap<>();

    private int groupLabel(GuiGraphics g, int y, String key) {
        var row = layout.row(y, 22);
        var title = tr("settings_group." + key);
        label(g, title, row.x() + 2, y + 6, row.width() - 4, ACCENT);
        g.fill(row.x() + 12 + font.width(title), y + 10, row.right(), y + 11, EDGE);
        return y + 23;
    }

    private int setting(GuiGraphics g, int y, String key, boolean value, boolean enabled,
                        Runnable action, double mx, double my) {
        var row = layout.row(y, 25);
        boolean over = enabled && layout.hit(row, true, mx, my);
        highlightRow(g, row, over, false);
        label(g, tr("setting." + key), row.x() + 10, y + 8, row.width() - 60, enabled ? TEXT : MUTED);
        var motion = toggles.computeIfAbsent(key, k -> new DispatchMotion.Transition(value ? 1 : 0));
        double t = motion.value(value ? 1 : 0, System.nanoTime(), CommunityFx.reduced, 155);
        int x = row.right() - 37;
        rounded(g, x, y + 5, 28, 15, 7, DispatchMotion.tint(EDGE, 0xff547746, t));
        rounded(g, x + 3 + (int)Math.round(13 * t), y + 8, 9, 9, 4, value ? 0xffe0f6c1 : MUTED);
        hits.add(new Hit(row, action, enabled, true));
        return y + 29;
    }

    private void settings(GuiGraphics g, double mx, double my) {
        int y = groupLabel(g, layout.body().y() + 5 - scroll, "interface");
        y = setting(g, y, "reduced", CommunityFx.reduced, true, () -> {
            CommunityFx.reduced = !CommunityFx.reduced;
            CommunityFx.save();
        }, mx, my);
        var volume = layout.row(y, 25);
        int start = volume.right() - VOLUME_WIDTH - 15;
        volumeTrack = new CommunityLayout.Rect(start - 6, y, VOLUME_WIDTH + 12, 25);
        boolean over = draggingVolume || layout.hit(volumeTrack, true, mx, my);
        highlightRow(g, volume, over, false);
        label(g, tr("setting.volume", Math.round(100 * CommunityFx.volume)), volume.x() + 10, y + 8,
                start - volume.x() - 24, TEXT);
        int knob = start + Math.round(VOLUME_WIDTH * CommunityFx.volume);
        g.fill(start, y + 11, start + VOLUME_WIDTH, y + 14, EDGE);
        g.fill(start, y + 11, knob, y + 14, ACCENT);
        rounded(g, knob - 5, y + 7, 11, 11, 5, over ? TEXT : ACCENT);
        y = setting(g, y + 29, "messages", CommunityFx.messageSound, true, () -> {
            CommunityFx.messageSound = !CommunityFx.messageSound;
            CommunityFx.save();
        }, mx, my);
        var feedback = CommunityFx.feedback;
        for (var option : com.example.examplemod.client.CommunityFeedbackSettings.Option.values()) {
            if (option == com.example.examplemod.client.CommunityFeedbackSettings.Option.PROJECT_BANNERS)
                y = groupLabel(g, y + 4, "notifications");
            y = setting(g, y, option.key(), feedback.enabled(option), true,
                    () -> { feedback.toggle(option); CommunityFx.save(); }, mx, my);
        }
        y = setting(g, y, "snooze", feedback.snoozed(System.currentTimeMillis()), true,
                () -> { feedback.toggleSnooze(System.currentTimeMillis()); CommunityFx.save(); }, mx, my);
        y = groupLabel(g, y + 4, "telegram");
        String[] keys = {"telegram", "preview", "offline", "quiet"};
        String[] fields = {"Telegram", "Preview", "OfflineOnly", "Quiet"};
        for (int i = 0; i < keys.length; i++) {
            int index = i;
            y = setting(g, y, keys[i], state.getBoolean(fields[i]), pending == null,
                    () -> request(CommunityRequestPayload.Action.PREFERENCE, null, null, index), mx, my);
        }
        int width = layout.body().width() - 24;
        g.drawWordWrap(font, tr("privacy"), layout.body().x()+12, y+6, width, MUTED);
        contentHeight = y + font.wordWrapHeight(tr("privacy"), width) + 18 + scroll - layout.body().y();
    }
    private static final int VOLUME_WIDTH = 128;
    private CommunityLayout.Rect volumeTrack;
    private boolean draggingVolume;

    private void updateVolume(double localX) {
        double ratio = (localX - volumeTrack.x() - 6) / VOLUME_WIDTH;
        CommunityFx.volume = Math.round(Math.clamp(ratio, 0.0, 1.0) * 100) / 100f;
    }

    void finishVolumeDrag() {
        if (!draggingVolume) return;
        draggingVolume = false;
        CommunityFx.save();
        CommunityFx.sound("click");
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button != 0 || !draggingVolume) return super.mouseDragged(x, y, button, dx, dy);
        updateVolume(layout.localX(x));
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button != 0 || !draggingVolume) return super.mouseReleased(x, y, button);
        updateVolume(layout.localX(x));
        finishVolumeDrag();
        return true;
    }

    @Override public boolean mouseClicked(double x,double y,int button){if(button!=0)return false;
        // Screen.render receives whole GUI pixels. Sample the same pixel before inverting the page transform.
        double mx=layout.localX(Math.floor(x)),my=layout.localY(Math.floor(y))-offset();
        if (settingsView() && membershipAction == null && volumeTrack != null && layout.hit(volumeTrack, true, mx, my)) {
            draggingVolume = true;
            updateVolume(layout.localX(x));
            return true;
        }
        if(membershipAction!=null){if(layout.membershipConfirm(false).contains(mx,my)){membershipAction=null;return true;}if(layout.membershipConfirm(true).contains(mx,my)&&pending==null){var action=membershipAction;membershipAction=null;action.run();}return true;}for(int i=hits.size()-1;i>=0;i--){var h=hits.get(i);if(h.enabled&&layout.hit(h.r,h.content,mx,my)){CommunityFx.sound("click");h.run.run();return true;}}return true;}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){if(draggingVolume)return true;if(layout.body().contains(layout.localX(x),layout.localY(y)-offset())){scroll=Math.clamp(scroll-(int)(dy*27),0,Math.max(0,contentHeight-layout.body().height()));return true;}return false;}
    @Override public boolean keyPressed(int key,int scan,int mods){if(membershipAction!=null){if(key==256)membershipAction=null;return true;}return super.keyPressed(key,scan,mods);}
    @Override public void onClose(){if(!SocialHubScreen.back(this))minecraft.setScreen(parent);}
    @Override public void removed(){finishVolumeDrag();pending=null;super.removed();}
    @Override public boolean isPauseScreen(){return false;}
}
