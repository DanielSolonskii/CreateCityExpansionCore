package com.example.examplemod.client.screen;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.client.*;
import com.example.examplemod.network.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;
import static com.example.examplemod.client.screen.WorldMapChrome.WARNING;
import static com.example.examplemod.alliance.AllianceBook.Action;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;

/** State hall, founding projects and council decisions in the community hub. */
public final class AllianceScreen extends Screen {
    private final Screen parent;private UUID initialCity,selected,candidate;private AllianceLayout layout;
    private CompoundTag state=new CompoundTag();private AllianceRequestPayload pending,lastRequest;
    private long requested,received,opened,searchAt;private String result="loading",form="";private int tab,scroll,sideScroll,contentHeight,sideHeight,page,color=0xD3A363,emblem;
    private long releaseAt,previousHold;
    private final Map<UUID,Double> voteProgress=new HashMap<>();
    private static final int AGENDA=0, PROPOSE=1, ARCHIVE=2;
    private int councilPage;
    private UUID expanded;
    private final Set<UUID> trustedStates=new HashSet<>();
    private EditBox name,description,search,charter,amount;private boolean searchDirty;
    private Runnable confirm;private Component confirmation;private long confirmAt;private final List<Hit> hits=new ArrayList<>();
    private record Hit(AllianceLayout.Rect rect,Runnable run,boolean enabled,int clip){}
    private static final int[] COLORS={0xD3A363,0x6DBCA7,0x70AED1,0xBA92CC,0xD58C73,0xB7C67A};
    private AllianceScreen(Screen parent,UUID city){super(tr("title"));this.parent=parent;initialCity=city;}
    public static void open(Screen parent,UUID city){SocialHubScreen.show(parent,new AllianceScreen(parent,city),SocialHubScreen.Section.ALLIANCE);}
    public static void openAlliance(Screen parent,UUID alliance){var s=new AllianceScreen(parent,null);s.selected=alliance;SocialHubScreen.show(parent,s,SocialHubScreen.Section.ALLIANCE);}
    public static void openCouncil(Screen parent,UUID alliance){var s=new AllianceScreen(parent,null);s.selected=alliance;s.tab=1;SocialHubScreen.show(parent,s,SocialHubScreen.Section.ALLIANCE);}
    public static void openChat(Screen parent,UUID alliance){SocialScreen.openAlliance(parent,alliance);}
    String tabName() {
        return "ALLIANCE." + TAB_LABELS[tab];
    }

    static void resume(Screen parent, String destination) {
        if ("ALLIANCE.chat".equals(destination)) { SocialScreen.openDialogs(parent); return; }
        var screen = new AllianceScreen(parent, null);
        for (int i = 0; i < TAB_LABELS.length; i++) {
            if (destination.equals("ALLIANCE." + TAB_LABELS[i])) screen.tab = i;
        }
        SocialHubScreen.show(parent, screen, SocialHubScreen.Section.ALLIANCE);
    }

    public static Component tr(String key,Object...args){return Component.translatable("gui.createcityexpansioncore.alliance."+key,args);}
    public static void accept(AllianceStatePayload payload){SocialScreen.acceptGroup(payload.data(),true);var s=SocialHubScreen.find(AllianceScreen.class,v->v.pending!=null&&payload.data().hasUUID("Request")&&v.pending.command().request().equals(payload.data().getUUID("Request")));if(s==null)return;
        var command=s.pending.command();
        var action=command.action();s.pending=null;s.received=net.minecraft.Util.getMillis();s.result=payload.data().getString("Result");if(s.result.equals("busy"))return;
        boolean same=s.state.hasUUID("OwnAlliance") && payload.data().hasUUID("OwnAlliance")
                && s.state.getUUID("OwnAlliance").equals(payload.data().getUUID("OwnAlliance"));
        if(!same || payload.data().getLong("DefenceHold")>0)s.releaseAt=0;
        if(same && s.state.getLong("DefenceHold")>0 && payload.data().getLong("DefenceUntil")==0) {
            s.previousHold=s.state.getLong("DefenceHold");
            s.releaseAt=net.minecraft.Util.getMillis();
        }
        s.state=payload.data();s.page=s.state.getInt("DirectoryPage");s.initialCity=null;if(s.state.contains("Alliance",10))s.selected=s.alliance().getUUID("Id");else s.selected=null;
        if(s.result.equals("treasury_not_empty") && s.warObligations())s.result="war_obligations";
        s.trustedStates.clear();
        for(var raw:s.state.getList("Trusts",10))s.trustedStates.add(((CompoundTag)raw).getUUID("Id"));
        s.voteProgress.keySet().removeIf(id->s.state.getList("Proposals",10).stream().noneMatch(entry->((CompoundTag)entry).getUUID("Id").equals(id)));
        if(action!=Action.VIEW){
            boolean ok=Set.of("ok","created","proposed","voted","sent","left","duplicate").contains(s.result);
            CommunityFx.sound(ok?"success":"error");
            if(ok){
                s.form="";s.scroll=0;s.candidate=null;
                if(s.result.equals("proposed")){s.tab=1;s.councilPage(AGENDA);}
                if(action==Action.YES || action==Action.NO || action==Action.WITHDRAW){
                    for(var raw:s.state.getList("CouncilHistory",10)){
                        if(((CompoundTag)raw).getUUID("Id").equals(command.target())){
                            s.councilPage(ARCHIVE);
                            s.expanded=command.target();
                            break;
                        }
                    }
                }
            }
        }
        if(!s.member() || !s.founded() && s.tab>1)s.tab=0;
        if(!s.member() && !s.form.equals("create"))s.form="";
        s.updateFields();
    }
    public static void acceptRead(CommunityStatePayload payload){SocialScreen.acceptGroupRead(payload.data());}
    private CompoundTag alliance(){return state.getCompound("Alliance");}
    private boolean member(){return state.getBoolean("Member");}private boolean council(){return state.getBoolean("Council");}private boolean owner(){return state.getBoolean("Owner");}
    private String draft(EditBox field){return field==null?"":field.getValue();}
    private boolean founded(){return alliance().getBoolean("Founded");}
    private boolean canLead(){return council() && (!alliance().hasUUID("Leader") || state.getBoolean("LeaderRole"));}
    private boolean choosingCity(){return switch(form){case "capital","elect","exclude","representative","invite","trust" -> true;default -> false;};}
    private boolean writingCharter(){return form.equals("found") || form.equals("charter");}
    private boolean enteringAmount(){return form.equals("contribute") || form.equals("payout");}
    private boolean choosingTarget(){return choosingCity() || form.equals("found") || form.equals("payout");}

    @Override protected void init(){
        String n=draft(name),d=draft(description),q=draft(search),ch=draft(charter),cash=draft(amount);
        layout=AllianceLayout.calculate(width,height);
        var hub=SocialHubScreen.geometry(this);
        if(hub!=null)layout=new AllianceLayout(CommunityV2Layout.WIDTH,hub.pageHeight(),hub.scale(),hub.pageX(CommunityV2Layout.WIDTH),hub.pageY());
        name=field(layout.field(0),48,"name",n);
        description=field(layout.field(1),180,"description",d);
        search=field(layout.field(0),48,"search",q);
        charter=field(layout.field(0),256,"charter_hint",ch);
        amount=field(layout.field(0),10,"amount_hint",cash);
        amount.setFilter(v->v.isEmpty() || v.matches("[1-9][0-9]{0,9}") && Long.parseLong(v)<=1_000_000_000L);
        search.setResponder(v->{searchDirty=true;searchAt=net.minecraft.Util.getMillis();candidate=null;scroll=0;});
        updateFields();
        if(opened==0){opened=net.minecraft.Util.getMillis();CommunityFx.sound("open");request(Action.VIEW,null,"");}
    }
    private EditBox field(AllianceLayout.Rect r,int max,String hint,String value){
            var f=new EditBox(font,r.x()+7,r.y()+7,r.width()-14,r.height()-8,tr(hint));f.setMaxLength(max);f.setBordered(false);f.setTextColor(TEXT);f.setHint(tr(hint));f.setFilter(v->AllianceBook.validText(v,max,true));f.setValue(value);addWidget(f);return f;}
    private void updateFields(){
        if(name==null)return;
        name.setVisible(form.equals("create")||form.equals("rename")||form.equals("found"));
        charter.setY(layout.field(form.equals("found")?1:0).y()+7);
        description.setVisible(form.equals("create"));
        search.setVisible(choosingCity());
        amount.setVisible(enteringAmount());
        charter.setHint(tr(form.equals("resolution")?"resolution_hint":"charter_hint"));
        charter.setVisible(writingCharter() || form.equals("resolution"));
        if(getFocused() instanceof EditBox f && !f.isVisible())setFocused(null);
    }
    private void request(Action action,UUID target,String text){
        if(pending!=null)return;
        var command=new AllianceBook.Command(UUID.randomUUID(),action,selected,
                initialCity!=null&&action==Action.VIEW?initialCity:target,
                alliance().getLong("Revision"),text,action==Action.CREATE?description.getValue():
                        action==Action.FOUND?name.getValue().strip():"",color,emblem);
        pending=lastRequest=new AllianceRequestPayload(command,page);
        requested=net.minecraft.Util.getMillis();
        PacketDistributor.sendToServer(pending);
    }
    private void view(UUID id){selected=id;initialCity=null;form="";tab=0;councilPage(AGENDA);state.remove("Alliance");state.putBoolean("Member",false);updateFields();request(Action.VIEW,null,"");}
    @Override public void tick(){if(minecraft.player==null||minecraft.getConnection()==null){minecraft.setScreen(null);return;}long now=net.minecraft.Util.getMillis();AllianceClient.ensure();if(pending!=null&&now-requested>8000){pending=null;result="timeout";}
        if(pending==null&&confirm==null){if(searchDirty&&form.equals("invite")&&now-searchAt>400){searchDirty=false;request(Action.VIEW,null,search.getValue());}else if(form.isEmpty()&&!result.equals("timeout")&&now-received>3000)request(Action.VIEW,null,"");}}
    private float offset(){return 6*(1-CommunityFx.ease((net.minecraft.Util.getMillis()-opened)/180.0));}
    private void text(GuiGraphics g,Component c,int x,int y,int width,int color){g.drawString(font,fit(font,c,Math.max(1,width)),x,y,color,false);}
    private final SocialHubIcons.HoverMotion hoverMotion = new SocialHubIcons.HoverMotion();
    private void button(GuiGraphics g,AllianceLayout.Rect r,Component label,Runnable action,boolean enabled,boolean primary,int clip,double mx,double my){
        var bounds = new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height());
        SocialHubIcons.paintButton(g,font,bounds,SocialHubIcons.buttonCaption(label),SocialHubIcons.buttonIcon(label),
                hoverMotion,r.contains(mx,my),enabled,false,primary);
        hits.add(new Hit(r,action,enabled,clip));
    }
    private void panelRow(GuiGraphics g, AllianceLayout.Rect r, Component title, Component sub,
                          boolean selected, Runnable select, int clip, double mx, double my) {
        var bounds = new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height());
        boolean over = confirm==null && select!=null && r.contains(mx,my)
                && (clip==1 ? layout.sidebar() : layout.body()).contains(mx,my);
        float hover = CommunityFx.reduced ? (over ? 1 : 0) : hoverMotion.amount(bounds,over);
        int fill = selected ? 0xFF3C3529 : com.example.examplemod.client.map.DispatchMotion.tint(INSET,RAISED,hover);
        rounded(g,r.x(),r.y(),r.width(),r.height(),4,fill);
        int half = Math.round(13*(selected ? 1 : hover));
        int mid = r.y()+r.height()/2;
        if (half>0) g.fill(r.x(),mid-half,r.x()+2,mid+half,ACCENT);
        int pad = clip==1 ? 9 : 34;
        if (clip!=1) {
            var icon = selected ? SocialHubIcons.Icon.CHECK : form.equals("representative")
                    ? SocialHubIcons.Icon.REPRESENTATIVE : SocialHubIcons.Icon.CITY;
            icon.draw(g,r.x()+9,mid-8,selected||over,CommunityFx.reduced?0:hover);
        }
        text(g,title,r.x()+pad,r.y()+7,r.width()-pad-8,selected ? 0xFFFFCE83 : TEXT);
        text(g,sub,r.x()+pad,r.y()+23,r.width()-pad-8,MUTED);
        if(select!=null) hits.add(new Hit(r,select,pending==null,clip));
    }

    private final CommunityUnderline tabLine = new CommunityUnderline();
    private static final String[] TAB_LABELS = {"overview","council","treasury","diplomacy"};
    private static final SocialHubIcons.Icon[] TAB_ICONS = {
            SocialHubIcons.Icon.ALLIANCE, SocialHubIcons.Icon.REPRESENTATIVE,
            SocialHubIcons.Icon.SAVINGS, SocialHubIcons.Icon.FRIENDS
    };

    private void tabs(GuiGraphics g,double mx,double my) {
        for (int i=0;i<TAB_LABELS.length;i++) {
            var r=layout.tab(i);
            boolean accessible=i==0 || member() && (i==1 || founded());
            boolean active=tab==i && form.isEmpty();
            boolean over=accessible && confirm==null && r.contains(mx,my);
            float hover=hoverMotion.amount(new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height()),over);
            if(over) rounded(g,r.x(),r.y(),r.width(),r.height(),4,RAISED);
            var label=tr(TAB_LABELS[i]);
            int x=r.x()+Math.max(1,(r.width()-font.width(label)-20)/2);
            TAB_ICONS[i].draw(g,x,r.y()+5,active||over,hover);
            int color=active ? 0xFFFFCE83 : over ? TEXT : accessible ? MUTED : 0xff9b907e;
            text(g,label,x+20,r.y()+9,r.right()-x-21,color);
            final int next=i;
            if (accessible && !active) hits.add(new Hit(r,()->{
                tab=next;
                if(next==1)councilPage(AGENDA);
                scroll=0;
                form="";
                candidate=null;
                updateFields();
                request(Action.VIEW,null,"");
            },pending==null,0));
        }
        var active=layout.tab(tab);
        if (form.isEmpty()) tabLine.draw(g,active.x()+8,active.bottom()-2,active.width()-16);
    }

    private void heading(GuiGraphics g,double mx,double my) {
        var alliance=alliance();
        boolean loaded=alliance.hasUUID("Id");
        int right=layout.width()-(SocialHubScreen.embedded(this)?12:47);
        rounded(g,12,8,right-12,41,6,RAISED);
        int ink=alliance.contains("Color") ? alliance.getInt("Color") : color;
        if (loaded) drawEmblem(g,20,14,28,ink,alliance.getInt("Emblem"));
        else SocialHubIcons.Icon.CITY.draw(g,26,20,true,0);
        int textWidth = form.isEmpty() ? right-286 : right-176;
        text(g,loaded ? Component.literal(alliance.getString("Name")) : tr("title"),58,15,textWidth,TEXT);
        var subtitle=loaded ? tr(founded()?"state_count":"draft_count",alliance.getList("Cities",10).size()) : tr("subtitle");
        text(g,subtitle,58,31,textWidth,MUTED);
        if (form.isEmpty()) {
            boolean free=confirm==null && (pending==null || pending.command().action()==Action.VIEW);
            if(member() && council())
                button(g,new AllianceLayout.Rect(right-218,16,120,25),tr("rename"),
                        ()->showForm("rename"),confirm==null && pending==null,true,0,mx,my);
            button(g,new AllianceLayout.Rect(right-92,16,85,25),WarScreen.tr("title"),
                    () -> minecraft.setScreen(new WarScreen(minecraft.screen, founded() ? selected : null)),free,false,0,mx,my);
        }
    }
    private void clip(GuiGraphics g,AllianceLayout.Rect r){g.flush();var s=layout.screen(r,offset());g.enableScissor(s.x(),s.y(),s.right(),s.bottom());}
    private void unclip(GuiGraphics g){g.flush();g.disableScissor();}
    private void drawField(GuiGraphics g,EditBox f,AllianceLayout.Rect r,int mx,int my,float pt){rounded(g,r.x(),r.y(),r.width(),r.height(),4,INSET);g.renderOutline(r.x(),r.y(),r.width(),r.height(),f.isFocused()?ACCENT:EDGE);f.render(g,mx,my,pt);}
    @Override public void render(GuiGraphics g,int rawX,int rawY,float pt){double mx=layout.localX(rawX),my=layout.localY(rawY)-offset();hits.clear();hoverMotion.beginFrame();if(!SocialHubScreen.embedded(this))g.fill(0,0,width,height,0x99000000);g.pose().pushPose();g.pose().translate(layout.x(),layout.y(),0);g.pose().scale(layout.scale(),layout.scale(),1);g.pose().translate(0,offset(),0);panel(g,0,0,layout.width(),layout.height());
        heading(g,mx,my);
        if(!SocialHubScreen.embedded(this))button(g,layout.close(),Component.literal("×"),this::onClose,true,false,0,mx,my);
        tabs(g,mx,my);
        var side=layout.sidebar();rounded(g,side.x(),side.y(),side.width(),side.height(),5,SURFACE);clip(g,side);sidebar(g,mx,my);unclip(g);
        var body=layout.body();rounded(g,body.x(),body.y(),body.width(),body.height(),5,SURFACE);contentHeight=0;clip(g,body);
        if(form.equals("create")||form.equals("rename")||form.equals("heraldry"))creation(g,(int)mx,(int)my,pt);
        else if(choosingTarget())candidates(g,(int)mx,(int)my,pt);
        else if(!form.isEmpty())document(g,(int)mx,(int)my,pt);
        else if(!state.contains("Alliance",10))empty(g,mx,my);
        else switch(tab){
            case 1 -> council(g,mx,my);
            case 2 -> treasury(g,mx,my);
            case 3 -> diplomacy(g,mx,my);
            default -> overview(g,mx,my);
        }
        unclip(g);
        int visible=body.height();scroll=Math.clamp(scroll,0,Math.max(0,contentHeight-visible));
        if(sideHeight>layout.sidebar().height())scrollbar(g,true,false,sideScroll,sideHeight);
        if(contentHeight>visible)scrollbar(g,false,false,scroll,contentHeight);
        if(state.hasUUID("OwnAlliance")){
            var home=state.getUUID("OwnAlliance");
            button(g,layout.sideFooter(0),tr(state.getCompound("OwnSummary").getBoolean("Founded")?"home_country":"home_state"),()->view(home),pending==null,false,0,mx,my);
        }else button(g,layout.sideFooter(0),tr("new"),()->{form="create";scroll=0;name.setValue("");description.setValue("");updateFields();setFocused(name);},pending==null&&owner(),true,0,mx,my);
        button(g,layout.sideFooter(1),tr("refresh"),()->request(Action.VIEW,null,""),pending==null,false,0,mx,my);
        boolean success=switch(result) {
            case "ok","loading","created","sent","left","voted","proposed","duplicate" -> true;
            default -> false;
        };
        if(!form.isEmpty()) {
            var footer=layout.footer();
            var back=new AllianceLayout.Rect(footer.x(),footer.y(),88,footer.height());
            button(g,back,tr("back"),()->{form="";scroll=0;candidate=null;updateFields();},pending==null,false,0,mx,my);
            if (result.equals("timeout") && pending==null)
                button(g,new AllianceLayout.Rect(back.right()+6,footer.y(),footer.width()-94,footer.height()),
                        tr("retry"),this::retry,lastRequest!=null,true,0,mx,my);
            else if (!success || pending!=null)
                text(g,tr("result."+(pending!=null?"loading":result)),back.right()+8,footer.y()+7,
                        footer.right()-back.right()-12,pending!=null ? MUTED : WARNING);
        }
        else if(result.equals("timeout"))button(g,layout.footer(),tr("retry"),this::retry,pending==null&&lastRequest!=null,false,0,mx,my);
        else {
            boolean loading=pending!=null && (state.isEmpty() || selected!=null && !state.contains("Alliance",10) || pending.command().action()!=Action.VIEW);
            var footer=layout.footer();
            if (loading || !result.equals("ok")) text(g,tr("result."+(loading?"loading":result)),
                    footer.x()+4,footer.y()+7,footer.width()-8,loading||success ? MUTED : WARNING);
        }
        if(confirm!=null)dialog(g,mx,my);
        g.flush();g.pose().popPose();
        if (confirm == null && layout.sideFooter(1).contains(mx,my))
            g.renderTooltip(font, tr("refresh"), rawX, rawY);
    }
    public static void drawEmblem(GuiGraphics g,int x,int y,int size,int color,int variant){String pixels=com.example.examplemod.city.CityIdentity.template(variant);for(int py=0;py<32;py++)for(int px=0;px<32;px++){int index=Character.digit(pixels.charAt(py*32+px),16);if(index!=0)g.fill(x+px*size/32,y+py*size/32,x+(px+1)*size/32,y+(py+1)*size/32,com.example.examplemod.city.CityIdentity.colour(index,color));}}
    private void scrollbar(GuiGraphics g,boolean side,boolean chat,int value,int height){var track=layout.scrollTrack(side,chat);var thumb=layout.scrollThumb(side,chat,value,height);g.fill(track.x(),track.y(),track.right(),track.bottom(),INSET);g.fill(thumb.x(),thumb.y(),thumb.right(),thumb.bottom(),ACCENT);}
    private void sidebar(GuiGraphics g,double mx,double my){int i=0;var seen=new HashSet<UUID>();if(state.hasUUID("OwnAlliance")){UUID id=state.getUUID("OwnAlliance");var summary=state.getCompound("OwnSummary");sideRow(g,i++,summary,tr("your_alliance"),mx,my);seen.add(id);}
        for(Tag raw:state.getList("Incoming",10)){var a=(CompoundTag)raw;if(seen.add(a.getUUID("Id")))sideRow(g,i++,a,tr("invitation"),mx,my);}
        for(Tag raw:state.getList("Directory",10)){var a=(CompoundTag)raw;if(seen.add(a.getUUID("Id")))sideRow(g,i++,a,tr(a.getBoolean("Founded")?"state_count":"draft_count",a.getList("Cities",10).size()),mx,my);}
        if(i==0){var r=layout.sideRow(i++,sideScroll);text(g,tr("none"),r.x()+8,r.y()+12,r.width()-16,MUTED);}
        if(state.getInt("DirectoryTotal")>32){var r=layout.sideRow(i++,sideScroll);button(g,new AllianceLayout.Rect(r.x(),r.y(),60,25),Component.literal("‹"),()->{page=Math.max(0,page-1);request(Action.VIEW,null,"");},pending==null&&page>0,false,1,mx,my);button(g,new AllianceLayout.Rect(r.right()-60,r.y(),60,25),Component.literal("›"),()->{page++;request(Action.VIEW,null,"");},pending==null&&(page+1)*32<state.getInt("DirectoryTotal"),false,1,mx,my);}
        sideHeight=i*43+14;sideScroll=Math.clamp(sideScroll,0,Math.max(0,sideHeight-layout.sidebar().height()));
    }
    private void sideRow(GuiGraphics g,int index,CompoundTag a,Component sub,double mx,double my){
        var r=layout.sideRow(index,sideScroll);
        if(r.bottom()<=layout.sidebar().y() || r.y()>=layout.sidebar().bottom())return;
        var id=a.getUUID("Id");
        boolean active=id.equals(selected),over=confirm==null && r.contains(mx,my);
        int rgb=a.getInt("Color");
        rounded(g,r.x(),r.y(),r.width(),r.height(),5,StateHallArt.tint(rgb,active?.25f:over?.18f:.055f));
        if(active)g.fill(r.x(),r.y()+7,r.x()+2,r.bottom()-7,0xff000000|rgb);
        drawEmblem(g,r.x()+6,r.y()+7,24,rgb,a.getInt("Emblem"));
        text(g,Component.literal(a.getString("Name")),r.x()+34,r.y()+8,r.width()-38,active?ACCENT:TEXT);
        text(g,sub,r.x()+34,r.y()+22,r.width()-38,MUTED);
        hits.add(new Hit(r,()->view(id),pending==null,1));
    }
    private void empty(GuiGraphics g,double mx,double my) {
        if (state.isEmpty() || pending!=null && selected!=null) return;
        var b=layout.body();
        int x=b.x()+14, width=b.width()-28;
        text(g,tr("start_title"),x,b.y()+17,width,0xFFFFCE83);
        var intro=tr("start_body");
        g.drawWordWrap(font,intro,x,b.y()+41,width,TEXT);
        var hint=tr(owner()?"create_hint":state.hasUUID("OwnCity")?"owner_hint":"city_hint");
        int y=b.y()+58+font.wordWrapHeight(intro,width);
        rounded(g,x,y,width,font.wordWrapHeight(hint,width-44)+22,5,INSET);
        (owner()?SocialHubIcons.Icon.OWNERSHIP:SocialHubIcons.Icon.CITY).draw(g,x+10,y+8,true,0);
        g.drawWordWrap(font,hint,x+34,y+11,width-44,MUTED);
    }
    private int wrapped(GuiGraphics g,Component text,int y,int color,int maxLines){var r=layout.row(y,1);var lines=font.split(text,r.width()-14);int count=Math.min(maxLines,lines.size());for(int i=0;i<count;i++)g.drawString(font,lines.get(i),r.x()+7,y+i*11,color,false);return Math.max(11,count*11);}
    private void action(GuiGraphics g,AllianceLayout.Rect bounds,String key,Runnable handler,boolean permitted,
                        boolean primary,double mx,double my){
        button(g,bounds,tr(key),handler,pending==null && permitted,primary,2,mx,my);
    }

    private int note(GuiGraphics g,Component label,int y,SocialHubIcons.Icon icon){
        int w=layout.body().width()-20;
        int h=font.wordWrapHeight(label,w-44)+22;
        var r=layout.row(y,h);
        rounded(g,r.x(),y,w,h,4,INSET);
        icon.draw(g,r.x()+10,y+8,true,0);
        g.drawWordWrap(font,label,r.x()+34,y+11,w-44,TEXT);
        return y+h+8;
    }

    private int metric(GuiGraphics g,int y,Component label,Component value){
        var r=layout.row(y,24);
        rounded(g,r.x(),y,r.width(),24,4,INSET);
        text(g,label,r.x()+9,y+8,112,MUTED);
        text(g,value,r.x()+126,y+8,r.width()-135,ACCENT);
        return y+28;
    }

    private String cityName(String key){
        if(!alliance().hasUUID(key))return "—";
        for(var raw:state.getList("Cities",10)){
            var city=(CompoundTag)raw;
            if(city.getUUID("Id").equals(alliance().getUUID(key)))return city.getString("Name");
        }
        return "—";
    }

    private void goToSeat(CompoundTag city) {
        var dim=net.minecraft.resources.ResourceLocation.tryParse(city.getString("SeatDimension"));
        if(dim==null){openMap();return;}
        var atlas=new PolishedWorldMapScreen(CityWorldMapSession.INSTANCE);
        atlas.showStateSeat(new com.example.examplemod.city.CityPlot(dim,city.getInt("SeatX"),city.getInt("SeatZ")));
        minecraft.setScreen(SocialHubScreen.retainMap(atlas));
    }

    private void district(GuiGraphics g,AllianceLayout.Rect r,CompoundTag city,double mx,double my){
        if(r.bottom()<=layout.body().y() || r.y()>=layout.body().bottom())return;
        boolean capital=alliance().hasUUID("Capital") && alliance().getUUID("Capital").equals(city.getUUID("Id"));
        boolean jump=city.contains("SeatDimension");
        boolean over=jump && confirm==null && r.contains(mx,my) && layout.body().contains(mx,my);
        int rgb=alliance().getInt("Color");
        rounded(g,r.x(),r.y(),r.width(),r.height(),5,over?StateHallArt.tint(rgb,.22f):INSET);
        if(jump)StateHallArt.district(g,r.x()+4,r.y()+5,city,rgb,over);
        else (capital?SocialHubIcons.Icon.OWNERSHIP:SocialHubIcons.Icon.CITY).draw(g,r.x()+12,r.y()+13,true,0);
        int x=r.x()+(jump?49:35),w=r.right()-x-19;
        text(g,Component.literal(city.getString("Name")),x,r.y()+6,w,capital?ACCENT:TEXT);
        var sub=city.hasUUID("Representative")?tr("representative_name",
                ClientPlayerNames.display(city.getUUID("Representative"),city.getString("RepresentativeName"))):Component.empty();
        text(g,sub,x,r.y()+19,w,MUTED);
        var type=capital?tr("capital"):tr("member_city");
        if(jump){
            var coord=tr("city_plots",city.getInt("PrivateCount"));
            type=capital?type.copy().append(" · ").append(coord):coord;
            SocialHubIcons.Icon.JUMP.draw(g,r.right()-20,r.y()+12,over,over && !CommunityFx.reduced?1:0);
            hits.add(new Hit(r,()->goToSeat(city),true,2));
        }
        text(g,type,x,r.y()+30,w,capital?ACCENT:MUTED);
    }

    private void jumpTab(int target){
        tab=target;
        if(target==1)councilPage(AGENDA);
        scroll=0;
        candidate=null;
        updateFields();
        request(Action.VIEW,null,"");
    }

    private void shortcut(GuiGraphics g,AllianceLayout.Rect r,SocialHubIcons.Icon icon,Component title,
                          Component value,Runnable run,double mx,double my){
        boolean over=run!=null && confirm==null && r.contains(mx,my) && layout.body().contains(mx,my);
        var bounds=new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height());
        float glow=hoverMotion.amount(bounds,over);
        rounded(g,r.x(),r.y(),r.width(),r.height(),5,com.example.examplemod.client.map.DispatchMotion.tint(INSET,RAISED,glow));
        icon.draw(g,r.x()+7,r.y()+5,over,glow);
        text(g,title,r.x()+28,r.y()+9,r.width()-31,MUTED);
        text(g,value,r.x()+9,r.y()+26,r.width()-15,over?TEXT:ACCENT);
        if(run!=null)hits.add(new Hit(r,run,true,2));
    }

    private CompoundTag capital(){
        if(alliance().hasUUID("Capital"))
            for(var raw:state.getList("Cities",10)){
                var c=(CompoundTag)raw;
                if(c.getUUID("Id").equals(alliance().getUUID("Capital")))return c;
            }
        return new CompoundTag();
    }

    private int hall(GuiGraphics g,int y,double mx,double my){
        var a=alliance();
        var r=layout.row(y,72);
        int x=r.x()+12,w=r.width()-158;
        StateHallArt.panorama(g,r,a.getInt("Color"));
        text(g,tr("capital"),x,y+9,w,ACCENT);
        g.pose().pushPose();
        g.pose().translate(x,y+23,0);
        g.pose().scale(1.38f,1.38f,1);
        text(g,Component.literal(cityName("Capital")),0,0,(int)(w/1.38),TEXT);
        g.pose().popPose();
        var leader=a.hasUUID("Leader")?tr("head",a.getString("LeaderName")):tr("no_head");
        text(g,leader,x,y+42,w,TEXT);
        var mandate=a.hasUUID("Leader")?tr("until",date(a.getLong("TermEnds"))):tr("head_hint");
        text(g,mandate,x,y+55,w,MUTED);
        y+=78;
        if(member()){
            int votes=state.getList("Proposals",10).size();
            int used=state.getInt("LandUsed"),limit=state.getInt("LandLimit");
            var seat=capital();
            var land=layout.split(y,0,3);
            shortcut(g,new AllianceLayout.Rect(land.x(),y,land.width(),43),SocialHubIcons.Icon.CITY,tr("land_map"),
                    limit>0 && used>=0?Component.literal(used+" / "+limit):tr("on_map"),()->goToSeat(seat),mx,my);
            if(limit>0 && used>=0){
                int width=land.width()-18;
                g.fill(land.x()+9,y+38,land.x()+9+width,y+40,EDGE);
                g.fill(land.x()+9,y+38,land.x()+9+width*Math.min(used,limit)/limit,y+40,ACCENT);
            }
            var vote=layout.split(y,1,3);
            shortcut(g,new AllianceLayout.Rect(vote.x(),y,vote.width(),43),SocialHubIcons.Icon.REPRESENTATIVE,tr("council"),
                    votes>0?tr("agenda",votes):tr("decisions"),()->jumpTab(1),mx,my);
            var funds=layout.split(y,2,3);
            shortcut(g,new AllianceLayout.Rect(funds.x(),y,funds.width(),43),SocialHubIcons.Icon.SAVINGS,tr("treasury"),
                    Component.literal(cr(state.getLong("Balance"))),()->jumpTab(2),mx,my);
            y+=52;
        }
        return y;
    }

    private void overview(GuiGraphics g,double mx,double my){
        var b=layout.body();
        int y=b.y()+9-scroll;
        var a=alliance();
        int size=a.getList("Cities",10).size();
        if(founded()){
            y=hall(g,y,mx,my);
        }else if(member()){
            y=note(g,tr(size<2?"draft_invite":"draft_vote"),y,SocialHubIcons.Icon.RECEIPT);
            if(size<2)action(g,layout.row(y,25),"invite_city",()->showForm("invite"),council(),true,mx,my);
            else action(g,layout.row(y,25),"found",()->showForm("found"),owner(),true,mx,my);
            y+=34;
        }
        if(state.getBoolean("Invited")&&!member()){
            y+=wrapped(g,tr(founded()?"invite_explain":"draft_invitation"),y,ACCENT,4)+8;
            action(g,layout.split(y,0,2),"decline",()->ask(tr("decline_confirm"),()->request(Action.DECLINE,null,"")),owner(),false,mx,my);
            action(g,layout.split(y,1,2),"join",()->ask(tr("join_confirm"),()->request(Action.ACCEPT,null,"")),owner(),true,mx,my);
            y+=35;
        }
        var cities=state.getList("Cities",10);
        var heading=layout.row(y,16);
        text(g,tr("members",cities.size()),heading.x(),y,heading.width()/2,ACCENT);
        if(member() && founded())text(g,tr("jump_hint"),heading.x()+heading.width()/2,y,heading.width()/2,MUTED);
        y+=15;
        for(int i=0;i<cities.size();i++){
            var col=layout.split(y+48*(i/2),i%2,2);
            district(g,new AllianceLayout.Rect(col.x(),col.y(),col.width(),42),cities.getCompound(i),mx,my);
        }
        y+=48*((cities.size()+1)/2)+2;
        if(member()){
            action(g,layout.split(y,0,2),"on_map",this::openMap,true,true,mx,my);
            action(g,layout.split(y,1,2),"chat",()->openChat(this,selected),true,false,mx,my);
        }else action(g,layout.row(y,25),"on_map",this::openMap,true,true,mx,my);
        y+=34;
        if(!a.getString("Description").isBlank())
            y+=wrapped(g,Component.literal(a.getString("Description")),y,MUTED,24)+10;
        if(founded()){
            y+=wrapped(g,tr("charter"),y,ACCENT,1)+6;
            y+=wrapped(g,Component.literal(a.getString("Charter")),y,TEXT,64)+9;
            if(!a.getString("ProjectName").isBlank() && !a.getString("ProjectName").equals(a.getString("Name")))
                y+=wrapped(g,tr("origin",a.getString("ProjectName")),y,MUTED,3)+8;
        }
        if(member()){
            if(council() || owner()){
                action(g,layout.split(y,0,2),"invite_city",()->showForm("invite"),council(),false,mx,my);
                action(g,layout.split(y,1,2),"representative",()->showForm("representative"),owner(),false,mx,my);
                y+=32;
            }
            if(owner() || council() && size>1){
                action(g,layout.split(y,0,2),"exclude",()->showForm("exclude"),council()&&size>1,false,mx,my);
                action(g,layout.split(y,1,2),size==1?"dissolve":"leave",()->ask(tr(size==1?"dissolve_confirm":"leave_confirm"),
                        ()->request(Action.LEAVE,null,"")),owner() && (size>1 || treasurySettled()),false,mx,my);
                y+=35;
                if(size==1)y=dissolutionWarnings(g,y);
            }
        }
        contentHeight=y+scroll-b.y();
    }

    private static String date(long time){
        return java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                .withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(time));
    }
    private static String cr(long value){return String.format(Locale.ROOT,"%,d CR",value).replace(',',' ');}
    private static String cr(String value){return value.matches("[0-9]{1,10}")?cr(Long.parseLong(value)):"—";}
    private Component details(CompoundTag proposal){
        var subject=proposal.getString("TargetName");
        var text=proposal.getString("Text");
        return switch(proposal.getString("Kind")){
            case "FOUND" -> Component.literal(proposal.contains("StateName")?proposal.getString("StateName"):alliance().getString("Name"))
                    .append("\n").append(tr("found_details",subject,text));
            case "CHARTER","RESOLUTION" -> Component.literal(text);
            case "RENAME" -> Component.literal((proposal.contains("PreviousName")?proposal.getString("PreviousName"):alliance().getString("Name"))+" → "+text);
            case "HERALDRY" -> Component.literal(String.format(Locale.ROOT,"№%d  ·  #%06X",proposal.getInt("Emblem")+1,proposal.getInt("Color")));
            case "ELECT" -> {
                var name=proposal.contains("CandidateName")?proposal.getString("CandidateName")+" · "+subject:subject;
                for(var raw:state.getList("Cities",10)){
                    var city=(CompoundTag)raw;
                    if(presentTarget(proposal,city))name=city.getString("RepresentativeName")+" · "+subject;
                }
                yield tr("elect_details",name);
            }
            case "PAYOUT" -> tr("pay_details",subject,cr(text));
            case "DISSOLVE" -> tr("dissolve_hint");
            default -> Component.literal(subject);
        };
    }

    private static boolean presentTarget(CompoundTag proposal,CompoundTag city){
        return proposal.hasUUID("Target") && city.getUUID("Id").equals(proposal.getUUID("Target"));
    }
    private void councilPage(int page){
        councilPage=page;
        scroll=0;
        expanded=null;
    }

    private AllianceLayout.Rect councilViewport(){
        var b=layout.body();
        return new AllianceLayout.Rect(b.x(),b.y()+39,b.width(),b.height()-39);
    }

    private void council(GuiGraphics g,double mx,double my){
        var b=layout.body();
        var motions=state.getList("Proposals",10);
        var history=state.getList("CouncilHistory",10);
        var labels=List.of(tr("order_paper",motions.size()),tr("new_motion"),tr("minutes"));
        var icons=List.of(Icon.RECEIPT,Icon.EDIT,Icon.COMPLETED);
        for(int i=0;i<3;i++){
            int next=i;
            var r=layout.split(b.y()+7,i,3);
            SocialHubIcons.paintButton(g,font,new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height()),
                    labels.get(i),icons.get(i),hoverMotion,r.contains(mx,my),true,councilPage==i,councilPage==i);
            hits.add(new Hit(r,()->councilPage(next),true,5));
        }
        var viewport=councilViewport();
        clip(g,viewport);
        if(!viewport.contains(mx,my))my=-10000;
        int y=viewport.y()+1-scroll;
        if(councilPage==PROPOSE){
            y=motionPicker(g,y,mx,my);
        }else if(councilPage==ARCHIVE){
            if(history.isEmpty())y=note(g,tr("minutes_empty"),y,Icon.RECEIPT);
            for(var raw:history)y=verdict(g,y,(CompoundTag)raw,mx,my);
        }else{
            if(motions.isEmpty()){
                var banner=layout.row(y,66);
                StateHallArt.panorama(g,banner,alliance().getInt("Color"));
                text(g,tr("no_business"),banner.x()+11,y+12,banner.width()-148,ACCENT);
                var hint=tr(council() || owner()?"start_business":"observer");
                g.drawWordWrap(font,hint,banner.x()+11,y+30,banner.width()-158,TEXT);
                y+=74;
                if(!history.isEmpty()){
                    text(g,tr("last_motion"),b.x()+15,y+3,b.width()-32,MUTED);
                    y=verdict(g,y+18,history.getCompound(0),mx,my);
                }
            }
            for(boolean actionable:new boolean[]{true,false})
                for(Tag raw:motions)if(((CompoundTag)raw).getBoolean("CanVote")==actionable)
                    y=proposal(g,y,(CompoundTag)raw,mx,my);
            for(Tag raw:state.getList("Outgoing",10)){
                var invite=(CompoundTag)raw;
                panelRow(g,layout.row(y,39),Component.literal(invite.getString("Name")),tr("waiting_owner"),false,null,2,mx,my);
                y+=46;
            }
        }
        unclip(g);
        contentHeight=y+scroll-b.y()+3;
    }

    private static Icon motionIcon(String kind){
        return switch(kind){
            case "invite" -> Icon.ADD_ACCOUNT;
            case "exclude","dissolve" -> Icon.DISSOLVE;
            case "elect" -> Icon.OWNERSHIP;
            case "found","heraldry" -> Icon.ALLIANCE;
            case "resolution" -> Icon.MESSAGES;
            case "payout" -> Icon.TRANSFER;
            case "capital" -> Icon.CITY;
            case "trust","untrust" -> Icon.FRIENDS;
            case "charter" -> Icon.RECEIPT;
            default -> Icon.EDIT;
        };
    }

    private int motionPicker(GuiGraphics g,int y,double mx,double my){
        int cities=state.getList("Cities",10).size();
        if(founded()){
            boolean waiting=state.getList("Proposals",10).stream().map(t->(CompoundTag)t)
                    .anyMatch(p->"RESOLUTION".equals(p.getString("Kind"))&&p.getBoolean("Sponsored"));
            var r=layout.row(y,52);
            boolean over=r.contains(mx,my) && council() && !waiting && confirm==null;
            rounded(g,r.x(),y,r.width(),52,6,over?0xff58402b:0xff403323);
            CouncilArt.parchment(g,r.right()-68,y+5,over);
            text(g,tr("custom_question"),r.x()+12,y+10,r.width()-86,ACCENT);
            var hint=tr(!council()?"only_delegate":waiting?"question_pending":"resolution_effect");
            g.drawWordWrap(font,hint,r.x()+12,y+25,r.width()-91,TEXT);
            if(council()&&!waiting)hits.add(new Hit(r,()->showForm("resolution"),pending==null,2));
            y+=59;
        }
        var choices=founded()?List.of("elect","payout","invite","capital","charter","heraldry","rename","trust","exclude","dissolve")
                :List.of("invite","found","rename","exclude");
        for(int i=0;i<choices.size();i++){
            String kind=choices.get(i);
            boolean mayors=kind.equals("found") || kind.equals("dissolve");
            boolean leader=kind.equals("capital") || kind.equals("heraldry");
            var tile=layout.split(y+i/2*47,i%2,2);
            var r=new AllianceLayout.Rect(tile.x(),tile.y(),tile.width(),41);
            boolean pendingKind=state.getList("Proposals",10).stream().map(t->(CompoundTag)t)
                    .anyMatch(p->kind.equalsIgnoreCase(p.getString("Kind")) && !Set.of("invite","exclude","trust").contains(kind));
            String lock=mayors && !owner()?"only_mayor":!mayors && !council()?"only_delegate"
                    :leader && !canLead()?"only_head":pendingKind?"already_open"
                    :cities<2 && (kind.equals("found") || kind.equals("exclude"))?"two_cities"
                    :kind.equals("payout") && spendable()<=0?"empty_funds"
                    :kind.equals("dissolve") && !treasurySettled()?"settle_first":"";
            boolean enabled=lock.isEmpty();
            var sub=!enabled?tr(lock):mayors?tr("all_mayors"):kind.equals("payout")?Component.literal(cr(spendable()))
                    :kind.equals("capital")?Component.literal(cityName("Capital")):tr("motion_hint."+kind);
            String key=switch(kind){case "invite" -> "invite_city";case "dissolve","trust" -> "proposal."+kind;default -> kind;};
            boolean over=r.contains(mx,my) && enabled && confirm==null;
            float glow=hoverMotion.amount(new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height()),over);
            rounded(g,r.x(),r.y(),r.width(),r.height(),5,com.example.examplemod.client.map.DispatchMotion.tint(INSET,RAISED,glow));
            (enabled?motionIcon(kind):Icon.ACCESS).draw(g,r.x()+8,r.y()+12,over,CommunityFx.reduced?0:glow);
            text(g,tr(key),r.x()+32,r.y()+8,r.width()-37,!enabled?MUTED:kind.equals("dissolve")?WARNING:TEXT);
            text(g,sub,r.x()+32,r.y()+24,r.width()-37,enabled?ACCENT:MUTED);
            if(enabled)hits.add(new Hit(r,()->{
                if(kind.equals("dissolve"))ask(tr("dissolve_hint"),()->request(Action.DISSOLVE,null,""));
                else showForm(kind);
            },pending==null,2));
        }
        y+=((choices.size()+1)/2)*47+3;
        if(founded() && owner())y=dissolutionWarnings(g,y);
        return y+wrapped(g,tr("council_rules"),y,MUTED,6)+10;
    }

    private Component deadline(long expiry){
        long minutes=Math.max(0,(expiry-System.currentTimeMillis()+59999)/60000);
        if(minutes==0)return tr("outcome.expired");
        if(minutes%1440==0)return tr("days",minutes/1440);
        if(minutes>=1440)return tr("time_days",minutes/1440,(minutes/60)%24);
        if(minutes%60==0)return tr("hours_left",minutes/60);
        return minutes>=60?tr("time_hours",minutes/60,minutes%60):tr("time_minutes",minutes);
    }

    private int rollCall(GuiGraphics g,int y,CompoundTag p,boolean open,double mx,double my){
        var id=p.getUUID("Id");
        var seats=p.getList("Seats",10);
        boolean more=open && seats.size()>4;
        boolean full=id.equals(expanded);
        if(more){
            var header=layout.row(y,23);
            var r=new AllianceLayout.Rect(header.x()+9,y,header.width()-18,23);
            boolean over=r.contains(mx,my);
            rounded(g,r.x(),y,r.width(),23,4,over?RAISED:SURFACE);
            (full?Icon.COLLAPSE:Icon.EXPAND).draw(g,r.right()-21,y+3,over,0);
            text(g,tr("seat_list",p.getInt("Remaining")),r.x()+8,y+7,r.width()-32,TEXT);
            hits.add(new Hit(r,()->expanded=full?null:id,true,2));
            y+=27;
            if(!full)return y;
        }
        for(int i=0;i<seats.size();i++){
            var seat=seats.getCompound(i);
            var tile=layout.split(y+(i/2)*25,i%2,2);
            int x=tile.x()+(i%2==0?9:0),top=tile.y(),w=tile.width()-9;
            int vote=seat.getByte("Vote");
            int ink=vote>0?CouncilArt.YES:vote<0?CouncilArt.NO:open?ACCENT:MUTED;
            rounded(g,x,top,w,21,4,vote>0?0xff26372e:vote<0?0xff442a27:0xff393329);
            CouncilArt.seal(g,x+5,top+4,vote,open);
            var choice=tr(vote>0?"vote_yes":vote<0?"vote_no":open?"waiting":"abstained");
            int labelWidth=font.width(choice);
            text(g,Component.literal(seat.getString("Name")),x+23,top+7,w-labelWidth-35,TEXT);
            text(g,choice,x+w-labelWidth-7,top+7,labelWidth+1,ink);
        }
        return y+((seats.size()+1)/2)*25;
    }

    private int rollHeight(CompoundTag p,boolean open){
        int n=p.getList("Seats",10).size();
        int rows=(n+1)/2;
        if(!open || n<=4)return rows*25;
        return 27+(p.getUUID("Id").equals(expanded)?rows*25:0);
    }

    private int proposal(GuiGraphics g,int y,CompoundTag p,double mx,double my){
        String kind=p.getString("Kind").toLowerCase(Locale.ROOT);
        UUID id=p.getUUID("Id");
        int yes=p.getInt("Yes"),no=p.getInt("No"),needed=p.getInt("Needed");
        int total=Math.max(1,yes+no+p.getInt("Remaining"));
        var lines=font.split(details(p),layout.body().width()-42);
        boolean voting=p.getBoolean("CanVote"),withdraw=p.getBoolean("CanWithdraw");
        int height=100+lines.size()*11+rollHeight(p,true)+(voting||withdraw?30:0);
        var r=layout.row(y,height);
        if(r.bottom()>councilViewport().y() && y<layout.body().bottom()){
            rounded(g,r.x(),y,r.width(),height,6,INSET);
            int x=r.x()+10,w=r.width()-20;
            if(kind.equals("heraldry"))drawEmblem(g,x,y+7,27,p.getInt("Color"),p.getInt("Emblem"));
            else{
                rounded(g,x,y+8,26,26,5,voting?0xff594124:RAISED);
                motionIcon(kind).draw(g,x+5,y+13,true,0);
            }
            text(g,tr("proposal."+kind),x+34,y+10,w-145,ACCENT);
            text(g,tr("sponsor",p.getString("Sponsor")),x+34,y+24,w-36,MUTED);
            var timer=deadline(p.getLong("Expires"));
            text(g,timer,r.right()-10-font.width(timer),y+10,110,MUTED);
            int at=y+43;
            for(var line:lines){g.drawString(font,line,x,at,TEXT,false);at+=11;}
            at+=5;
            text(g,tr("vote_split",yes,no),x,at,w/2,MUTED);
            var target=tr("shortfall",Math.max(0,needed-yes));
            text(g,target,r.right()-10-font.width(target),at,w/2,ACCENT);
            double progress=CommunityFx.reduced?1:Math.min(1,voteProgress.getOrDefault(id,0d)+.1);
            voteProgress.put(id,progress);
            CouncilArt.tally(g,x,at+13,w,total,yes,no,needed,progress);
            at=rollCall(g,at+25,p,true,mx,my);
            String status=p.contains("CityVote") ? (p.getBoolean("CityVote")?"voted_yes":"voted_no")
                    : !p.getBoolean("Eligible") ? "no_vote" : voting ? "your_vote"
                    : kind.equals("found") || kind.equals("dissolve") ? "await_mayor" : "await_delegate";
            text(g,tr(status),x,at+4,w-123,voting?ACCENT:TEXT);
            var rule=tr(kind.equals("found") || kind.equals("dissolve")?"all_mayors":"threshold",needed,total);
            text(g,rule,r.right()-10-font.width(rule),at+4,122,MUTED);
            int by=r.bottom()-33;
            if(voting){
                int half=(w-6)/2;
                action(g,new AllianceLayout.Rect(x,by,half,24),"vote_no",
                        ()->confirmVote(p,kind,false),true,false,mx,my);
                action(g,new AllianceLayout.Rect(x+half+6,by,w-half-6,24),"vote_yes",
                        ()->confirmVote(p,kind,true),true,true,mx,my);
            }else if(withdraw){
                action(g,new AllianceLayout.Rect(x,by,w,24),"withdraw",
                        ()->ask(tr("withdraw_confirm").copy().append("\n").append(details(p)),()->request(Action.WITHDRAW,id,"")),
                        true,false,mx,my);
            }
        }
        return kind.equals("dissolve")?dissolutionWarnings(g,r.bottom()+8):r.bottom()+8;
    }

    private void confirmVote(CompoundTag p,String kind,boolean yes){
        var choice=tr(yes?"vote_yes":"vote_no");
        var question=kind.equals("resolution")?tr("confirm_custom",choice).copy()
                :tr("vote_confirm",choice,tr("proposal."+kind)).copy();
        question.append("\n\n").append(details(p));
        if(kind.equals("resolution"))question.append("\n\n").append(tr("resolution_effect"));
        ask(question,()->request(yes?Action.YES:Action.NO,p.getUUID("Id"),""));
    }

    private int verdict(GuiGraphics g,int y,CompoundTag p,double mx,double my){
        var id=p.getUUID("Id");
        boolean full=id.equals(expanded);
        String kind=p.getString("Kind").toLowerCase(Locale.ROOT);
        String outcome=p.getString("Outcome").toLowerCase(Locale.ROOT);
        var lines=full?font.split(details(p),layout.body().width()-42):List.<net.minecraft.util.FormattedCharSequence>of();
        int height=full?72+11*lines.size()+rollHeight(p,false):66;
        var r=layout.row(y,height);
        if(r.bottom()<=councilViewport().y() || y>=layout.body().bottom())return r.bottom()+7;
        boolean over=r.contains(mx,my) && confirm==null;
        rounded(g,r.x(),y,r.width(),height,5,over?RAISED:INSET);
        int ink=switch(outcome){case "passed" -> CouncilArt.YES;case "rejected" -> CouncilArt.NO;default -> ACCENT;};
        int x=r.x()+10,w=r.width()-20;
        var stamp=tr("outcome."+outcome);
        int sw=font.width(stamp)+14;
        rounded(g,x,y+7,sw,17,4,StateHallArt.tint(ink,.18f));
        text(g,stamp,x+7,y+12,sw,ink);
        text(g,tr("proposal."+kind),x+sw+8,y+12,w-sw-30,TEXT);
        (full?Icon.COLLAPSE:Icon.EXPAND).draw(g,r.right()-25,y+8,over,0);
        int at=y+30;
        if(full){
            for(var line:lines){g.drawString(font,line,x,at,TEXT,false);at+=11;}
            text(g,tr("sponsor",p.getString("Sponsor")),x,at+3,w,MUTED);
            at+=17;
        }else{
            text(g,Component.literal(details(p).getString().replace('\n',' ')),x,at,w,TEXT);
            at+=15;
        }
        text(g,tr("vote_split",p.getInt("Yes"),p.getInt("No")),x,at+3,w-116,ink);
        var dateText=Component.literal(date(p.getLong("Closed")));
        text(g,dateText,r.right()-10-font.width(dateText),at+3,115,MUTED);
        if(full)rollCall(g,at+18,p,false,mx,my);
        hits.add(new Hit(r,()->expanded=full?null:id,true,2));
        return r.bottom()+7;
    }

    private boolean warObligations(){return state.getBoolean("WarObligations");}
    private boolean treasurySettled(){return state.getLong("Balance")==0 && !warObligations();}
    private Component warObligationHint(){
        long debt=state.getLong("WarDebt");
        return debt>0 ? tr("war_debt_hint",cr(debt)) : tr("war_receivable_hint");
    }
    private int dissolutionWarnings(GuiGraphics g,int y){
        if(warObligations())y+=wrapped(g,warObligationHint(),y,WARNING,6)+8;
        if(state.getLong("Balance")>0)y+=wrapped(g,tr("result.treasury_not_empty"),y,WARNING,4)+8;
        return y;
    }

    private long spendable() {
        return Math.max(0,state.getLong("Balance")-state.getLong("DefenceHold"));
    }

    private int reserveCard(GuiGraphics g,int y) {
        long until=state.getLong("DefenceUntil"),balance=state.getLong("Balance");
        long elapsed=net.minecraft.Util.getMillis()-releaseAt;
        boolean released=until==0 && releaseAt>0 && elapsed<2400;
        if(until==0 && !released)return y;
        var r=layout.row(y,59);
        int x=r.x()+10,w=r.width()-20;
        rounded(g,r.x(),y,r.width(),59,5,INSET);
        WarMotion.draw(g,released?WarMotion.Mark.UNLOCK:WarMotion.Mark.LOCK,x+8,y+14);
        var amount=Component.literal(cr(state.getLong("DefenceHold")));
        int aw=Math.min(w/2,font.width(amount));
        text(g,WarScreen.tr(released?"reserve.released":"reserve.title"),x+24,y+10,w-aw-28,ACCENT);
        text(g,amount,x+w-aw,y+10,aw,ACCENT);
        int split=balance==0?0:(int)(w*((double)spendable()/balance));
        if(released && !com.example.examplemod.client.CommunityFx.reduced && balance>0)
            split=w-(int)(w*Math.min(1,previousHold/(double)balance)*Math.max(0,1-elapsed/580d));
        g.fill(x,y+27,x+w,y+33,balance==0?MUTED:ACCENT);
        g.fill(x,y+27,x+split,y+33,0xff75cfa8);
        var available=WarScreen.tr("reserve.free",cr(spendable()));
        var time=released?Component.empty():until==Long.MAX_VALUE?WarScreen.tr("reserve.locked"):
                Component.literal(WarPresentation.clock(until,System.currentTimeMillis()));
        int tw=font.width(time);
        text(g,available,x,y+41,w-tw-6,0xff94e2bc);
        text(g,time,x+w-tw,y+41,tw,MUTED);
        return y+65;
    }

    private void treasury(GuiGraphics g,double mx,double my){
        var b=layout.body();
        int y=b.y()+12-scroll;
        var total=layout.split(y,0,2);
        var available=layout.split(y,1,2);
        shortcut(g,new AllianceLayout.Rect(total.x(),y,total.width(),43),SocialHubIcons.Icon.SAVINGS,
                tr("treasury_balance"),Component.literal(cr(state.getLong("Balance"))),null,mx,my);
        shortcut(g,new AllianceLayout.Rect(available.x(),y,available.width(),43),SocialHubIcons.Icon.BANK,
                tr("available"),Component.literal(cr(spendable())),null,mx,my);
        y+=50;
        y=reserveCard(g,y);
        if(state.getLong("WarDebt")>0)y=metric(g,y,tr("war_debt"),Component.literal(cr(state.getLong("WarDebt"))));
        if(state.contains("CityBalance"))y=metric(g,y,tr("city_balance"),Component.literal(cr(state.getLong("CityBalance"))));
        y+=6;
        if(warObligations())y+=wrapped(g,warObligationHint(),y,WARNING,6)+8;
        action(g,layout.split(y,0,2),"contribute",()->showForm("contribute"),owner(),true,mx,my);
        action(g,layout.split(y,1,2),"payout",()->showForm("payout"),council()&&spendable()>0,false,mx,my);
        y+=34;
        y+=wrapped(g,tr("treasury_hint"),y,MUTED,4)+7;
        y+=wrapped(g,tr("treasury_leave"),y,MUTED,4)+8;
        if(!state.getList("TreasuryLog",10).isEmpty()){
            y+=wrapped(g,tr("transactions"),y,ACCENT,1)+7;
            for(var raw:state.getList("TreasuryLog",10)){
                var entry=(CompoundTag)raw;
                long delta=entry.getLong("Amount");
                var r=layout.row(y,36);
                rounded(g,r.x(),y,r.width(),36,4,INSET);
                text(g,Component.literal(entry.getString("CityName")),r.x()+10,y+6,r.width()-156,TEXT);
                text(g,Component.literal(date(entry.getLong("Time"))),r.x()+10,y+20,r.width()-156,MUTED);
                text(g,Component.literal((delta>0?"+":"")+cr(delta)),r.right()-143,y+13,135,delta>0?0xffafcb8c:ACCENT);
                y+=41;
            }
        }
        contentHeight=y+scroll-b.y();
    }

    private void diplomacy(GuiGraphics g,double mx,double my){
        var b=layout.body();
        int y=b.y()+12-scroll;
        int mutual=0;
        for(var raw:state.getList("Trusts",10))if(((CompoundTag)raw).getBoolean("Mutual"))mutual++;
        y=note(g,tr("trust_count",state.getList("Trusts",10).size(),mutual),y,SocialHubIcons.Icon.FRIENDS);
        action(g,layout.row(y,25),"trust",()->showForm("trust"),council(),true,mx,my);
        y+=34;
        y+=wrapped(g,tr("diplomacy_hint"),y,MUTED,5)+9;
        for(var raw:state.getList("Trusts",10)){
            if(y+68<b.y() || y>=b.bottom()){y+=77;continue;}
            var relation=(CompoundTag)raw;
            var id=relation.getUUID("Id");
            var name=relation.getString("Name");
            boolean granted=relation.getBoolean("Access");
            var r=layout.row(y,39);
            panelRow(g,r,Component.literal(name),tr(relation.getBoolean("Mutual")?"mutual":"outgoing",tr(granted?"opened":"closed")),false,null,2,mx,my);
            y+=43;
            action(g,layout.split(y,0,2),granted?"close_land":"open_land",
                    ()->ask(tr(granted?"close_confirm":"open_confirm",name),()->request(granted?Action.REVOKE_ACCESS:Action.ACCESS,id,"")),owner(),false,mx,my);
            action(g,layout.split(y,1,2),"untrust",()->ask(tr("untrust_confirm",name),()->request(Action.UNTRUST,id,"")),council(),false,mx,my);
            y+=34;
        }
        boolean incoming=false;
        for(var raw:state.getList("States",10)){
            var other=(CompoundTag)raw;
            var id=other.getUUID("Id");
            if(!other.getBoolean("Mutual")||trustedStates.contains(id))continue;
            if(!incoming){
                y+=wrapped(g,tr("incoming_trust"),y,ACCENT,2)+9;
                incoming=true;
            }
            if(y+39>b.y()&&y<b.bottom()){
                var name=other.getString("Name");
                var row=layout.row(y,39);
                var info=new AllianceLayout.Rect(row.x(),y,row.width()-132,39);
                panelRow(g,info,Component.literal(name),tr("incoming_hint"),false,null,2,mx,my);
                action(g,new AllianceLayout.Rect(row.right()-126,y+7,126,25),"reciprocate",
                        ()->ask(tr("trust_confirm",name),()->request(Action.TRUST,id,"")),council(),false,mx,my);
            }
            y+=45;
        }
        contentHeight=y+scroll-b.y();
    }
    private void showForm(String next){
        form=next;
        scroll=0;
        candidate=null;
        search.setValue("");
        amount.setValue("");
        if(writingCharter())charter.setValue(alliance().getString("Charter"));
        if(form.equals("resolution"))charter.setValue("");
        if(form.equals("found") || form.equals("rename"))name.setValue(alliance().getString("Name"));
        if(form.equals("heraldry")){
            color=alliance().getInt("Color");
            emblem=alliance().getInt("Emblem");
        }
        updateFields();
        for(var f:List.of(name,search,amount,charter))if(f.isVisible()){setFocused(f);break;}
        if(form.equals("invite")||form.equals("trust"))request(Action.VIEW,null,"");
    }
    private void creation(GuiGraphics g,int mx,int my,float pt){
        var b=layout.body();
        boolean symbols=form.equals("heraldry");
        text(g,tr(form.equals("create")?"create_title":form),b.x()+17,b.y()+10,b.width()-34,ACCENT);
        if(!symbols)drawField(g,name,layout.field(0),mx,my,pt);
        if(form.equals("rename")){
            var preview=layout.row(b.y()+59,62);
            rounded(g,preview.x(),preview.y(),preview.width(),preview.height(),5,StateHallArt.tint(alliance().getInt("Color"),.17f));
            drawEmblem(g,preview.x()+8,preview.y()+10,42,alliance().getInt("Color"),alliance().getInt("Emblem"));
            text(g,Component.literal(alliance().getString("Name")),preview.x()+57,preview.y()+12,preview.width()-66,MUTED);
            text(g,Component.literal("↓"),preview.x()+57,preview.y()+26,20,ACCENT);
            text(g,Component.literal(name.getValue().strip()),preview.x()+57,preview.y()+40,preview.width()-66,TEXT);
            g.drawWordWrap(font,tr("rename_hint"),b.x()+17,b.y()+134,b.width()-34,MUTED);
            action(g,layout.row(b.y()+166,26),"propose",
                    ()->ask(tr("rename_confirm",name.getValue().strip()),()->request(Action.RENAME,null,name.getValue().strip())),
                    !name.getValue().isBlank() && !name.getValue().strip().equals(alliance().getString("Name")),true,mx,my);
            return;
        }
        if(!symbols){
            text(g,tr("description_label"),b.x()+17,layout.field(1).y()-12,b.width()-34,MUTED);
            drawField(g,description,layout.field(1),mx,my,pt);
        }
        int y=symbols?b.y()+42:layout.field(1).bottom()+17;
        text(g,tr("identity"),b.x()+17,y,b.width()-34,MUTED);
        y+=18;
        for(int i=0;i<COLORS.length;i++){
            final int ink=COLORS[i];
            var r=new AllianceLayout.Rect(b.x()+15+i*29,y,22,22);
            rounded(g,r.x(),r.y(),r.width(),r.height(),4,0xFF000000|ink);
            if(color==ink)g.renderOutline(r.x()-2,r.y()-2,26,26,TEXT);
            hits.add(new Hit(r,()->color=ink,pending==null,2));
        }
        for(int i=0;i<3;i++){
            final int v=i;
            var r=new AllianceLayout.Rect(b.right()-130+i*39,y-3,32,32);
            drawEmblem(g,r.x(),r.y(),32,color,i);
            if(emblem==i)g.renderOutline(r.x(),r.y(),32,32,ACCENT);
            hits.add(new Hit(r,()->emblem=v,pending==null,2));
        }
        y+=43;
        if(symbols){
            drawEmblem(g,b.x()+17,y,64,color,emblem);
            g.drawWordWrap(font,tr("heraldry_hint"),b.x()+94,y+8,b.width()-112,MUTED);
            action(g,layout.row(b.bottom()-35,26),"propose",
                    ()->ask(tr("heraldry_confirm"),()->request(Action.HERALDRY,null,"")),
                    canLead() && (color!=alliance().getInt("Color")||emblem!=alliance().getInt("Emblem")),true,mx,my);
        }else{
            g.drawWordWrap(font,tr("create_rules"),b.x()+17,y,b.width()-34,MUTED);
            action(g,layout.row(b.bottom()-35,26),"create",()->request(Action.CREATE,null,name.getValue()),
                    owner()&&!name.getValue().isBlank(),true,mx,my);
        }
    }

    private boolean validAmount(long available){
        return !amount.getValue().isBlank() && Long.parseLong(amount.getValue())>0 && Long.parseLong(amount.getValue())<=available;
    }
    private void document(GuiGraphics g,int mx,int my,float pt){
        var b=layout.body();
        if(form.equals("resolution")){
            var wording=charter.getValue().strip();
            int cities=state.getList("Cities",10).size();
            text(g,tr("custom_question"),b.x()+14,b.y()+10,b.width()-100,ACCENT);
            text(g,Component.literal(wording.length()+" / 256"),b.right()-74,b.y()+10,65,MUTED);
            drawField(g,charter,layout.field(0),mx,my,pt);
            var draft=wording.isEmpty()?tr("resolution_example"):Component.literal(wording);
            var r=layout.row(b.y()+58,b.height()-102);
            int x=r.x()+11,w=r.width()-22;
            rounded(g,r.x(),r.y(),r.width(),r.height(),6,INSET);
            rounded(g,r.x(),r.y(),r.width(),43,6,0xff403323);
            text(g,tr("preview_question"),x,r.y()+10,w-65,ACCENT);
            text(g,tr("sponsor",state.getString("OwnCityName")),x,r.y()+25,w-65,TEXT);
            CouncilArt.parchment(g,r.right()-65,r.y(),true);
            int y=r.y()+50;
            var lines=font.split(draft,w);
            int step=Math.clamp((r.bottom()-32-y)/Math.max(1,lines.size()),8,11);
            for(var line:lines){
                if(y+9>r.bottom()-29)break;
                g.drawString(font,line,x,y,wording.isEmpty()?MUTED:TEXT,false);
                y+=step;
            }
            if(y+font.wordWrapHeight(tr("resolution_effect"),w)+10<=r.bottom()-30)
                g.drawWordWrap(font,tr("resolution_effect"),x,y+8,w,MUTED);
            CouncilArt.tally(g,x,r.bottom()-29,w,Math.max(1,cities),1,0,cities/2+1,1);
            CouncilArt.seal(g,x,r.bottom()-19,1,true);
            text(g,tr("sponsor_vote"),x+18,r.bottom()-16,w/2-18,CouncilArt.YES);
            var rule=tr("resolution_rule",cities/2+1,cities);
            text(g,rule,r.right()-11-font.width(rule),r.bottom()-16,w/2+15,ACCENT);
            action(g,layout.row(b.bottom()-35,26),"propose",
                    ()->ask(tr("resolution_confirm").copy().append("\n\n").append(wording).append("\n\n").append(tr("resolution_effect")),
                            ()->request(Action.RESOLUTION,null,wording)),
                    !wording.isBlank() && council(),true,mx,my);
        }else if(form.equals("charter")){
            text(g,tr("charter"),b.x()+17,b.y()+10,b.width()-34,ACCENT);
            drawField(g,charter,layout.field(0),mx,my,pt);
            String wording=charter.getValue().strip();
            wrapped(g,wording.isEmpty()?tr("charter_hint"):Component.literal(wording),b.y()+62,TEXT,13);
            action(g,layout.row(b.bottom()-35,26),"propose",
                    ()->ask(tr("charter_confirm").copy().append("\n").append(wording),()->request(Action.CHARTER,null,wording)),
                    !wording.isEmpty()&&!wording.equals(alliance().getString("Charter")),true,mx,my);
        }else{
            long balance=state.getLong("CityBalance");
            text(g,tr("contribute"),b.x()+17,b.y()+10,b.width()-34,ACCENT);
            drawField(g,amount,layout.field(0),mx,my,pt);
            int y=metric(g,b.y()+61,tr("city_balance"),Component.literal(cr(balance)));
            y=metric(g,y,tr("treasury_balance"),Component.literal(cr(state.getLong("Balance"))));
            boolean owes=state.getLong("WarDebt")>0;
            if(owes)y=metric(g,y,tr("war_debt"),Component.literal(cr(state.getLong("WarDebt"))));
            wrapped(g,tr(owes?"contribute_debt_hint":"contribute_hint"),y+7,owes?WARNING:MUTED,6);
            action(g,layout.row(b.bottom()-35,26),"contribute",
                    ()->ask(tr(owes?"contribute_debt_confirm":"contribute_confirm",cr(amount.getValue()),state.getString("OwnCityName")),
                            ()->request(Action.CONTRIBUTE,null,amount.getValue())),
                    validAmount(balance),true,mx,my);
        }
    }
    private Component subtitle(CompoundTag row){
        return switch(form){
            case "representative" -> tr("representative_hint");
            case "capital","found" -> tr("capital_select");
            case "elect" -> tr("elect_member",row.getString("RepresentativeName"));
            case "payout" -> tr("payout_hint");
            case "trust" -> tr(row.getBoolean("Mutual")?"trust_incoming":"trust_hint");
            default -> tr("select_city");
        };
    }
    private AllianceLayout.Rect candidateViewport(){
        var b=layout.body();
        int top=b.y()+(form.equals("found")?102:57);
        return new AllianceLayout.Rect(b.x(),top,b.width(),b.bottom()-39-top);
    }

    private void candidates(GuiGraphics g,int mx,int my,float pt){
        var b=layout.body();
        String key=switch(form){
            case "invite" -> "Candidates";
            case "representative" -> "Representatives";
            case "trust" -> "States";
            default -> "Cities";
        };
        var label=switch(form){
            case "found" -> tr("country_name");
            case "payout" -> tr("payout_label",cr(spendable()));
            default -> tr(form);
        };
        text(g,label,b.x()+17,b.y()+10,b.width()-34,ACCENT);
        if (form.equals("found")) {
            drawField(g,name,layout.field(0),mx,my,pt);
            text(g,tr("found_label"),b.x()+17,b.y()+56,b.width()-34,ACCENT);
            drawField(g,charter,layout.field(1),mx,my,pt);
        } else drawField(g,enteringAmount()?amount:search,layout.field(0),mx,my,pt);
        var viewport=candidateViewport();
        int y=viewport.y()+4-scroll;
        unclip(g);clip(g,viewport);
        int count=0;
        CompoundTag chosen=null;
        for(Tag raw:state.getList(key,10)){
            var city=(CompoundTag)raw;
            UUID id=city.getUUID("Id");
            if(choosingCity()&&!city.getString("Name").toLowerCase(Locale.ROOT).contains(search.getValue().toLowerCase(Locale.ROOT)))continue;
            if(form.equals("exclude")&&state.hasUUID("OwnCity")&&id.equals(state.getUUID("OwnCity")))continue;
            if(form.equals("capital")&&alliance().hasUUID("Capital")&&id.equals(alliance().getUUID("Capital")))continue;
            if(form.equals("trust")&&(id.equals(selected)||trustedStates.contains(id)))continue;
            if(id.equals(candidate))chosen=city;
            if(y+39>viewport.y()&&y<viewport.bottom())
                panelRow(g,layout.row(y,39),Component.literal(city.getString("Name")),subtitle(city),id.equals(candidate),()->candidate=id,4,mx,my);
            y+=45;count++;
        }
        if(count==0){wrapped(g,tr(form.equals("trust")?"no_targets":"search_empty"),y,MUTED,3);y+=44;}
        contentHeight=y+scroll-b.y()+40;
        unclip(g);clip(g,b);
        Action op=switch(form){
            case "invite" -> Action.INVITE;
            case "exclude" -> Action.EXCLUDE;
            case "elect" -> Action.ELECT;
            case "capital" -> Action.CAPITAL;
            case "found" -> Action.FOUND;
            case "payout" -> Action.PAYOUT;
            case "trust" -> Action.TRUST;
            default -> Action.REPRESENTATIVE;
        };
        String value=writingCharter()?charter.getValue().strip():enteringAmount()?amount.getValue():"";
        String chosenName=chosen==null?"":chosen.getString("Name");
        String delegate=chosen==null?"":chosen.getString("RepresentativeName");
        Component question=switch(form){
            case "found" -> Component.literal(name.getValue().strip()+"\n").append(tr("found_confirm",chosenName)).append("\n").append(value);
            case "elect" -> tr("elect_confirm",delegate,chosenName);
            case "payout" -> tr("payout_confirm",cr(value),chosenName);
            case "trust" -> tr("trust_confirm",chosenName);
            case "representative" -> tr("representative_confirm",chosenName);
            default -> tr("confirm_proposal",tr(form),chosenName);
        };
        boolean ready=chosen!=null && (!writingCharter() || !value.isBlank())
                && (!form.equals("found") || !name.getValue().isBlank())
                && (!enteringAmount() || validAmount(spendable()));
        action(g,layout.row(b.bottom()-31,25),form.equals("representative")?"assign":"propose",
                ()->ask(question,()->request(op,candidate,value)),ready,true,mx,my);
    }
    private void retry(){
        pending=lastRequest;
        requested=net.minecraft.Util.getMillis();
        PacketDistributor.sendToServer(pending);
    }
    private void ask(Component question,Runnable action){
        confirmation=question;
        confirm=action;
        confirmAt=net.minecraft.Util.getMillis()+350;
        setFocused(null);
    }
    private void dialog(GuiGraphics g,double mx,double my){
        g.fill(0,0,layout.width(),layout.height(),0xB0000000);
        int w=layout.width()-100;
        int h=Math.max(130,font.wordWrapHeight(confirmation,w-24)+86);
        int x=(layout.width()-w)/2,y=(layout.height()-h)/2;
        panel(g,x,y,w,h);
        text(g,tr("confirm"),x+12,y+13,w-24,ACCENT);
        g.drawWordWrap(font,confirmation,x+12,y+35,w-24,TEXT);
        button(g,new AllianceLayout.Rect(x+12,y+h-36,w/2-16,24),tr("cancel"),()->confirm=null,true,false,3,mx,my);
        button(g,new AllianceLayout.Rect(x+w/2+4,y+h-36,w/2-16,24),tr("confirm_action"),()->{
            var action=confirm;
            confirm=null;
            if(action!=null)action.run();
        },pending==null && net.minecraft.Util.getMillis()>=confirmAt,true,3,mx,my);
    }
    private void openMap(){AllianceClient.focus(alliance());com.example.examplemod.client.CityPublicDirectory.open(null);minecraft.setScreen(SocialHubScreen.retainMap(new PolishedWorldMapScreen(CityWorldMapSession.INSTANCE)));}
    @Override public boolean mouseClicked(double x,double y,int button){
        double mx=layout.localX(x),my=layout.localY(y)-offset();
        if(button!=0)return false;
        if(confirm==null){for(var f:List.of(name,description,search,charter,amount)){
            var r=layout.field(f==description || f==charter && form.equals("found")?1:0);
            if(f.isVisible()&&r.contains(mx,my)){setFocused(f);f.setFocused(true);f.mouseClicked(Math.clamp(mx,f.getX(),f.getX()+f.getWidth()-1),f.getY()+5,button);return true;}
        }}
        for(int i=hits.size()-1;i>=0;i--){
            var h=hits.get(i);
            if(confirm!=null&&h.clip!=3)continue;
            var clip=h.clip==1?layout.sidebar():h.clip==4?candidateViewport()
                    :h.clip==2 && tab==1 && form.isEmpty()?councilViewport():layout.body();
            if(h.enabled&&h.rect.contains(mx,my)&&(h.clip==0||h.clip==3||clip.contains(mx,my))){
                CommunityFx.sound("click");h.run.run();return true;
            }
        }
        setFocused(null);return true;}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){if(confirm!=null)return true;double mx=layout.localX(x),my=layout.localY(y)-offset();if(layout.sidebar().contains(mx,my))sideScroll=Math.clamp(sideScroll-(int)(dy*26),0,Math.max(0,sideHeight-layout.sidebar().height()));else if(layout.body().contains(mx,my)&&(form.isEmpty()||choosingTarget()))scroll=Math.clamp(scroll-(int)(dy*28),0,Math.max(0,contentHeight-layout.body().height()));return true;}
    @Override public boolean keyPressed(int key,int scan,int mods){if(key==256){if(confirm!=null){confirm=null;return true;}if(!form.isEmpty()){form="";updateFields();return true;}}
        return confirm!=null||super.keyPressed(key,scan,mods);}
    @Override public boolean charTyped(char c,int mods){return confirm!=null||super.charTyped(c,mods);}
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){if(confirm!=null)return true;if(getFocused() instanceof EditBox field&&field.isVisible())return field.mouseDragged(layout.localX(x),layout.localY(y)-offset(),button,dx/layout.scale(),dy/layout.scale());return false;}
    @Override public void onClose(){if(!SocialHubScreen.back(this))minecraft.setScreen(parent);}@Override public boolean isPauseScreen(){return false;}
}
