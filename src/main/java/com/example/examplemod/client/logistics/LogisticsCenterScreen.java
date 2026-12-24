package com.example.examplemod.client.logistics;

import com.example.examplemod.cargo.center.CenterDelta;
import com.example.examplemod.cargo.center.CenterRequest;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.screen.AtlasFormStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;
import static com.example.examplemod.client.logistics.LogisticsSkin.*;

/** Task-first freight desk. Selection requests read the server's current capabilities before opening a form. */
public final class LogisticsCenterScreen extends Screen implements CenterResponseScreen {
    private static final String[] IDS = {"dashboard","map","trains","lines","points","warehouses","trade","shipments",
            "access","companies","fleet","roads","debts","trade_contracts","master_city"};
    private MasterExchange exchange;
    private boolean networkMode, management, operator, pending, readTimedOut, reverse, onlyProblems;
    private int section, scroll, page;
    private String query="", lastResult="", intent="";
    private long sent, received, searchChanged, retryAt, opened;
    private UUID selected, lastRequest;
    private CompoundTag state = new CompoundTag();
    private FreightDesk.Grid grid;
    private EditBox search;
    private ActionButton primary,previous,next,more;
    private final List<ActionButton> cards = new ArrayList<>();
    private final List<FreightDesk.Task> tasks = new ArrayList<>();
    private List<CompoundTag> rows = List.of();
    LogisticsMapOverlay.ReturnToMap mapReturn;

    public LogisticsCenterScreen() { super(tr("title")); }
    public record View(int section, boolean network, boolean reverse, boolean onlyProblems, String query,
                       int page, int scroll, boolean management, String intent, UUID selected) {
        public LogisticsCenterScreen restore() {
            var c=new LogisticsCenterScreen();
            c.section=section; c.networkMode=network; c.reverse=reverse; c.onlyProblems=onlyProblems;
            c.query=query; c.page=page; c.scroll=scroll; c.selected=selected; c.intent=intent; c.management=management;
            return c;
        }
    }
    public View view() { return new View(section,networkMode,reverse,onlyProblems,query,page,scroll,management,intent,selected); }

    static Component desk(String key,Object... values){return Component.translatable("ccec.center.desk."+key,values);}
    public void focusObject(String kind, UUID id) {
        int target=switch(kind) {
            case "train"->2; case "line"->3; case "point","station"->4; case "warehouse"->5;
            case "offer"->6; case "shipment"->7; case "company"->9; case "fleet"->10; case "road"->11;
            case "debt"->12; case "trade_contract"->13; case "master_city"->14; default->kind.startsWith("company_")?9:0;
        };
        networkMode=Set.of(2,3,4,8,9,10,11,12,14).contains(target);management=false;
        reset(target,""); selected=id;showSelected=id!=null;
    }

    private void reset(int next,String purpose) {
        exchange=null;section=next;intent=purpose;query=lastResult="";selected=lastRequest=null;showSelected=false;
        page=scroll=0;received=searchChanged=retryAt=0;reverse=onlyProblems=pending=readTimedOut=false;
        state=new CompoundTag();rows=List.of();
    }

    private void selectSection(int next,String purpose) {
        if (section==0 && next==13 && purpose.isEmpty()) { minecraft.setScreen(new MasterStoreScreen(this));return; }
        if (next==6 && purpose.isEmpty()) { minecraft.setScreen(new CargoMarketScreen(this));return; }
        reset(next,next==14&&purpose.isEmpty()?"MARKET_BOARD":purpose);rebuildWidgets();
    }

    void openMarketSeller() {
        reset(5,"PUBLISH");networkMode=management=false;minecraft.setScreen(this);
    }

    @Override public void onClose(){
        if(mapReturn!=null){var destination=mapReturn;mapReturn=null;if(destination.restore())return;}
        if(intent.equals("MARKET_CONFIG")||intent.equals("ARCHIVE")){selectSection(14,"MARKET_BOARD");return;}
        if(section==13&&exchange!=null){selectSection(13,"");return;}
        if(section!=0){selectSection(0,"");return;}
        if(management){management=false;rebuildWidgets();return;}
        super.onClose();
    }

    private void openMap(){LogisticsMapOverlay.open(this,state.getCompound("SelectedRow"));}
    private void openGuide(){minecraft.setScreen(state.contains("Guide")?new EconomicHelpScreen(this,state.getCompound("Guide")):CenterGuideScreen.forSection(this,section,intent));}
    private ActionButton button(int x,int y,int w,Component label,int icon,Runnable run){
        return addRenderableWidget(new ActionButton(x,y,w,22,label,run,icon));
    }
    @Override protected void init(){
        CommunityFx.load();
        managementOperator=operator;opened=net.minecraft.Util.getMillis();grid=FreightDesk.grid(width,height,section==0);
        cards.clear();tasks.clear();search=null;
        if(intent.startsWith("MARKET_")){
            if(exchange==null)exchange=new MasterExchange(this,section==14,intent.equals("MARKET_CONFIG"));
            exchange.init(state);
            if(!pending&&received==0)refresh();
            return;
        }
        int x=grid.left(),w=grid.width(),end=x+w;
        if(section==0){
            tasks.addAll(management?FreightDesk.MANAGE:networkMode?FreightDesk.BUILD:FreightDesk.TRADE);
            int y=grid.top()-31;
            int tab=(w-10)/2;
            button(x,y,tab,desk("trade"),6,()->{networkMode=management=false;rebuildWidgets();}).tab().selected(!networkMode);
            button(end-tab,y,tab,desk("build"),4,()->{networkMode=true;management=false;rebuildWidgets();}).tab().selected(networkMode&&!management);
            int actionWidth=(w-12)/3;
            button(x,grid.bottom()+7,actionWidth,tr("map"),1,this::openMap);
            button(x+actionWidth+6,grid.bottom()+7,actionWidth,tr("ui.help"),15,this::openGuide);
            if(operator&&management)button(end-actionWidth,grid.bottom()+7,actionWidth,desk("operator"),23,()->selectSection(14,""));
            else button(end-actionWidth,grid.bottom()+7,actionWidth,management?tr("back"):desk("manage"),management?18:21,()->{management=!management;rebuildWidgets();});
        } else {
            button(x,7,26,Component.empty(),18,this::onClose).hint(tr("back")).narration(tr("back"));
            button(end-26,7,26,Component.empty(),15,this::openGuide).hint(tr("ui.help")).narration(tr("ui.help"));
            button(end-56,7,26,Component.empty(),1,this::openMap).hint(tr("map")).narration(tr("map"));
            if(section==13||section==14)button(end-130,7,70,tr("exchange.rates"),-1,
                    ()->selectSection(section,"MARKET_BOARD")).primary().hint(tr("exchange.hint"));
            boolean ponder=section==4||section==5;
            if(ponder)addRenderableWidget(CargoPonder.button(end-125,7,65,22,section==5));
            int ty=grid.top()-27;
            search=AtlasFormStyle.field(font,x+2,ty+1,w-98,19,tr("search"));
            search.setMaxLength(96);search.setValue(query);search.setHint(tr("search"));
            search.setResponder(v->{query=v;searchChanged=net.minecraft.Util.getMillis();});addRenderableWidget(search);
            button(end-86,ty,26,Component.empty(),13,()->{onlyProblems=!onlyProblems;scroll=0;refreshCards();})
                    .selected(onlyProblems).hint(tr("setup_route.problems_hint")).narration(tr("problems"));
            button(end-56,ty,26,Component.empty(),17,()->{reverse=!reverse;scroll=0;refreshCards();})
                    .selected(reverse).hint(tr("setup_route.sort_hint")).narration(tr("sort"));
            button(end-26,ty,26,Component.empty(),16,this::refresh).hint(tr("setup_route.refresh_hint")).narration(tr("refresh"));
            var footer=CenterLayout.of(width,height);
            previous=footerButton(footer.previous(),Component.empty(),18,()->changePage(-1)).hint(tr("ui.previous_page"));
            next=footerButton(footer.next(),Component.empty(),19,()->changePage(1)).hint(tr("ui.next_page"));
            primary=footerButton(footer.actions(),tr("actions"),-1,this::doPrimary).primary();
            more=footerButton(footer.more(),desk("more"),27,()->minecraft.setScreen(new CenterActionsScreen(this,snapshot())));
        }
        refreshCards();
        if(!pending && received==0)refresh();
    }

    private ActionButton footerButton(CenterLayout.Rect box,Component label,int glyph,Runnable run){
        return button(box.x(),box.y(),box.width(),label,glyph,run);
    }
    private void changePage(int n){page+=n;scroll=0;selected=null;refresh();}
    private void refreshCards(){
        if(exchange!=null){rebuildWidgets();return;}
        int focus=cards.indexOf(getFocused());
        cards.forEach(this::removeWidget);cards.clear();
        if(section!=0){
            var list=new ArrayList<CompoundTag>();
            for(Tag raw:state.getList("Rows",10)){
                var row=(CompoundTag)raw;
                if(!onlyProblems||CenterPresentation.problem(row.getString("Status")))list.add(row);
            }
            if(reverse)Collections.reverse(list);
            rows=list;
        }
        int count=section==0?tasks.size():rows.size();
        for(int i=0;i<count;i++){
            int index=i;
            var box=grid.box(i,scroll);
            Component label=section==0?desk(tasks.get(i).key()):Component.literal(name(rows.get(i)));
            var button=new ActionButton(box.x(),box.y(),box.width(),box.height(),label,()->activateCard(index));
            addWidget(button);cards.add(button);
        }
        positionCards();updateControls();
        if(focus>=0&&focus<cards.size()&&cards.get(focus).visible)setFocused(cards.get(focus));
    }

    private void positionCards(){
        scroll=Math.clamp(scroll,0,grid.limit(cards.size()));
        for(int i=0;i<cards.size();i++){
            var b=cards.get(i);var box=grid.box(i,scroll);b.setY(box.y());
            b.visible=box.bottom()>grid.top() && box.y()<grid.bottom();
            b.active=b.visible;
        }
    }
    private void activateCard(int i){
        if(section==0){var task=tasks.get(i);selectSection(task.section(),task.intent());return;}
        var row=rows.get(i);
        if(row.hasUUID("Id")) minecraft.setScreen(new CenterDetailsScreen(this,row));
    }

    private String createCode(){return switch(section){
        case 2->"TRAIN_REGISTER";case 4->"POINT_CREATE";case 5->"WAREHOUSE_REGISTER";case 9->"COMPANY_CREATE";
        case 11->"ROAD_REGISTER";default->"";
    };}
    private void updateControls(){
        if(section==0||exchange!=null)return;
        previous.visible=next.visible=state.getInt("Total")>32;
        previous.active=!pending&&page>0;next.active=!pending&&(page+1)*32<state.getInt("Total");
        boolean canCreate=FreightDesk.form(state,createCode())!=null;
        boolean any=!state.getList("Forms",10).isEmpty();
        primary.visible=canCreate||any||section==3||section==7||section==13||section==10||section==5;
        primary.active=!pending;
        String code=canCreate?createCode():"";
        Component label=canCreate?tr("action."+code):section==3?tr("visual.network"):any?tr("actions"):
                section==7?desk("shop"):section==10?desk("trains"):desk("stores");
        primary.setMessage(label);
        more.visible=canCreate&&state.getList("Forms",10).size()>1;
        more.active=!pending;
        if(section==5&&state.contains("Choices")&&state.getCompound("Choices").getList("ManagedPoints",10).isEmpty())
            primary.setMessage(desk("terminal"));
    }
    private void doPrimary(){
        if(section==5&&state.getCompound("Choices").getList("ManagedPoints",10).isEmpty()){selectSection(4,"");return;}
        var create=FreightDesk.form(state,createCode());
        if(create!=null)openForm(create);
        else if(section==3)minecraft.setScreen(new CenterNetworkScreen(this));
        else if(!state.getList("Forms",10).isEmpty()) minecraft.setScreen(new CenterActionsScreen(this,snapshot()));
        else if(section==7)selectSection(6,"");
        else if(section==10)selectSection(2,"");
        else selectSection(5,"");
    }
    void exchangePage(String mode){selectSection(section,mode);}
    void exchangeWidget(ActionButton widget){addRenderableWidget(widget);}
    void exchangeRefresh(){rebuildWidgets();}
    boolean exchangeReady(){return !pending&&!readTimedOut;}
    void exchangeItem(UUID id){selected=id;refresh();}
    void exchangeContract(UUID contract) {
        reset(13,"");networkMode=management=false;
        selected=contract;showSelected=contract!=null;rebuildWidgets();
    }
    void exchangeEditor(boolean edit) {
        minecraft.setScreen(new MarketPolicyScreen(this,edit?state.getCompound("SelectedRow"):new CompoundTag(),state.getString("Held"),state.getLong("TransactionLimit")));
    }
    UUID savePolicy(UUID policy,CompoundTag values){
        selected=policy;
        return mutate("MASTER_POLICY",values);
    }
    void openForm(CompoundTag form){
        if(form.getString("Action").equals("WAREHOUSE_RECEIVER"))minecraft.setScreen(new EquipmentWizardScreen(this,snapshot()));
        else minecraft.setScreen(new CenterActionScreen(this,form,snapshot()));
    }
    String intent(){return intent;}
    boolean ready(UUID id){var row=state.getCompound("SelectedRow");return id!=null&&!pending&&row.hasUUID("Id")&&id.equals(row.getUUID("Id"));}
    private void request(CompoundTag q) {
        q.putBoolean("CenterV2", true); q.putUUID("Request", UUID.randomUUID()); q.putString("Section", IDS[section]);
        if(exchange!=null||intent.equals("ARCHIVE"))q.putString("Focus",intent);
        q.putString("Search", query); q.putInt("Page", page); if (selected != null) q.putUUID("Selected", selected);
        lastRequest = q.getUUID("Request"); retryAt=0; PacketDistributor.sendToServer(new CenterRequest(q));
        sent = net.minecraft.Util.getMillis(); pending = true; readTimedOut = false;
    }
    private void refresh() {
        if (minecraft == null || minecraft.player == null) return;
        var q = new CompoundTag(); q.putString("Action", "VIEW");
        if (state.contains("Hash")) q.putInt("Hash", state.getInt("Hash")); request(q);
    }
    UUID mutate(String action, CompoundTag values) { return mutate(action, values, null); }
    UUID searchStock(String value) {
        var q = new CompoundTag(); q.putString("Action", "VIEW"); q.putString("StockSearch", value); request(q); return lastRequest;
    }
    CompoundTag snapshot() { return state.copy(); }
    void selectForDetails(UUID id) { selected = id; if (!ready(id)) refresh(); }
    UUID mutate(String action, CompoundTag values, UUID quote) {
        // Both the card shortcut and More use this path. Switch on submit so cancelling
        // leaves the terminal selected and the reply can select the new warehouse.
        if (section == 4 && "WAREHOUSE_REGISTER".equals(action)) reset(5, "");
        var q = new CompoundTag(); q.putString("Action", action); q.putString("Kind", state.getCompound("SelectedRow").getString("Kind"));
        q.putBoolean("Confirmed", true); q.put("Values", values.copy()); if (quote != null) q.putUUID("QuoteToken", quote);
        request(q); return lastRequest;
    }
    @Override public void accept(CompoundTag data){
        if(!data.getBoolean("Open")&&((data.hasUUID("Request")&&!data.getUUID("Request").equals(lastRequest))
                ||!data.getString("Section").equals(IDS[section])))return;
        if(data.getBoolean("Unchanged")&&!data.contains("Hash")&&"ok".equals(data.getString("Result"))){
            // A rate-limited read is not an empty page or an authorization response.
            retryAt=net.minecraft.Util.getMillis()+270;return;
        }
        pending=readTimedOut=false;retryAt=0;received=net.minecraft.Util.getMillis();
        if(!data.getBoolean("Unchanged")){
            state=CenterDelta.apply(state,data);
            page=state.getInt("Page");operator=state.getBoolean("Operator");
        }
        boolean ok="ok".equals(data.getString("Result"));
        lastResult=!ok||data.getBoolean("Mutation")?result(data.getString("Result")):"";
        CompoundTag row=state.getCompound("SelectedRow");
        if(ok&&data.getBoolean("Mutation")&&row.hasUUID("Id"))selected=row.getUUID("Id");
        if(minecraft.screen==this&&!data.getBoolean("Unchanged")){
            if(section==0&&operator!=managementOperator)rebuildWidgets();
            else refreshCards();
        }
        if(showSelected&&minecraft.screen==this&&ready(selected)){
            showSelected=false;minecraft.setScreen(new CenterDetailsScreen(this,row));
        }
    }
    private boolean showSelected, managementOperator;
    void afterForm(String action){
        if(Set.of("POINT_CREATE","WAREHOUSE_REGISTER","POINT_BIND","POINT_STATION","POINT_POSTBOX","TRAIN_REGISTER").contains(action)){
            query="";page=scroll=0;showSelected=selected!=null;
        }
        if(action.equals("PUBLISH")||action.equals("SEND")||action.equals("PICKUP_OPEN"))intent="";
        received=0;
    }
    @Override public void tick(){
        super.tick();long now=net.minecraft.Util.getMillis();
        if(retryAt!=0&&now>=retryAt){retryAt=0;refresh();}
        if(pending&&CenterPresentation.timedOut(sent,now)){pending=false;readTimedOut=true;lastResult=text("timeout");}
        // A detail screen also ticks its parent. Apply the pending filter when the list is visible again.
        if(minecraft.screen==this&&searchChanged>0&&now-searchChanged>320){searchChanged=0;scroll=page=0;selected=null;showSelected=false;refresh();}
        else if(!pending&&!readTimedOut&&now-sent>(exchange!=null?9000:intent.equals("ARCHIVE")?15000:3500))refresh();
        if(section!=0&&minecraft.screen==this)updateControls();
    }

    private String guidance(){
        if(intent.equals("ARCHIVE"))return text("exchange.journal_hint");
        if(!intent.isBlank())return desk("guide."+intent).getString();
        return switch(section){
            case 4->desk("guide.point").getString();
            case 5->desk("guide.store").getString();
            case 7->desk("guide.orders").getString();
            case 10->desk("guide.train").getString();
            case 13->desk("guide.supply").getString();
            default->text("section_hint."+IDS[section]);
        };
    }
    private void heading(GuiGraphics g,int x,int y,String str,int max,float scale){
        g.pose().pushPose();g.pose().translate(x,y,0);g.pose().scale(scale,scale,1);
        g.drawString(font,fit(str,(int)(max/scale)),0,0,TEXT,false);g.pose().popPose();
    }
    private void renderDashboard(GuiGraphics g){
        int x=grid.left(),w=grid.width(),h=Math.clamp(height/5,42,84);
        int y=grid.top()-h-37;
        surface(g,x,y,w,h,PANEL);
        FreightScene.draw(g,x+w-2,y+h-2,w*46/100,h-4,reducedMotion()?900:net.minecraft.Util.getMillis());
        int textWidth=w*54/100-12;
        heading(g,x+12,y+h/2-13,desk(management?"manage":networkMode?"build":"title").getString(),textWidth,w<400?1:1.45f);
        int ready=state.getInt("WaitingOrders");
        String status=management?desk("admin_hint").getString():networkMode?
                desk("built",state.getInt("PointCount"),state.getInt("WarehouseCount")).getString():
                ready>0?desk("waiting",ready).getString():desk("active",state.getInt("ActiveShipments")).getString();
        if(received==0)status=readTimedOut?text("timeout"):text("loading");
        g.drawString(font,fit(status,textWidth),x+12,y+h/2+6,ready>0&&!networkMode?TEAL:BRASS,false);
    }

    static String address(CompoundTag location){
        return CenterText.location(location,key->Component.translatable(key).getString());
    }
    static String subline(CompoundTag row){
        if(row.getBoolean("Pickup"))return row.getString("DestinationName")+
                (row.contains("Location")?" · "+address(row.getCompound("Location")):"");
        if(!row.getString("FleetHint").isBlank())return Component.translatable(row.getString("FleetHint")).getString();
        return switch(row.getString("Kind")){
            case "trade_contract" -> desk("demand",row.getInt("Remaining"),row.getLong("Price")).getString();
            case "point" -> !row.getBoolean("Manage")||row.getString("Status").equals("CONFIGURED")?CenterText.ownerName(row,key->Component.translatable(key).getString()):
                    desk("step."+FreightDesk.next(row,"")).getString();
            case "warehouse" -> row.getString("PointName")+" · "+CenterText.ownerName(row,key->Component.translatable(key).getString());
            case "shipment" -> desk("received",row.getInt("Delivered"),row.getInt("Quantity")).getString()
                    +(row.getString("DestinationName").isBlank()?"":"  →  "+row.getString("DestinationName"))
                    +(row.contains("TotalCr")?" · "+row.getLong("TotalCr")+" CR":"");
            default ->summary(row);
        };
    }

    private void renderCard(GuiGraphics g,int i,CenterLayout.Rect b,boolean hover){
        boolean home=section==0;
        var row=home?null:rows.get(i);
        var task=home?tasks.get(i):null;
        int glyph=home?task.glyph():switch(section){case 10->2;case 13,14->23;case 9->12;case 11->3;case 12->22;default->section;};
        String title=home?desk(task.key()).getString():name(row);
        String description=home?desk(task.key()+".hint").getString():subline(row);
        String status="";
        boolean highlight=false;
        if(!home){
            String key=FreightDesk.caption(row);
            status=key.isBlank()?value(row.getString("Status")):desk(key).getString();
            if(section==13)status=row.getString("BlockedReason").isBlank()?desk("supply").getString():result(row.getString("BlockedReason"));
            if(section==10&&!row.getString("Access").isBlank())status=value(row.getString("Access"))+" · "+status;
            highlight=CenterPresentation.problem(row.getString("Status"));
            if ("shipment".equals(row.getString("Kind"))) {
                title = "#" + row.getUUID("Id").toString().substring(0,8) + "  ·  " + title;
                if (highlight && !row.getString("Detail").isBlank()) description = summary(row);
                if (row.getBoolean("Waiting")) glyph = 31;
                else if (highlight) glyph = 13;
            }
        } else if(task.section()==7&&state.getInt("WaitingOrders")>0){
            description=desk("waiting",state.getInt("WaitingOrders")).getString();highlight=true;
        }
        int x=b.x(),y=b.y(),w=b.width(),h=b.height();
        float reveal=reducedMotion()?1:CenterPresentation.ease(net.minecraft.Util.getMillis()-opened-Math.min(i,6)*22L,240);
        int accent=highlight||glyph==23||glyph==6?BRASS:TEAL;
        float amount=cards.get(i).emphasis(hover,net.minecraft.Util.getMillis(),reducedMotion());
        surface(g,x,y,w,h,blend(blend(SIDEBAR,PANEL,reveal),accent,amount*.11f));
        if(amount>.01f)g.fill(x,y+5,x+2,y+h-5,blend(PANEL,accent,amount));
        boolean large=home&&h>=70;
        int ix=x+(large?12:8),iy=y+(large?12:(h-26)/2);
        badge(g,ix,iy,glyph,accent);
        if(!home&&section==13&&!row.getString("Item").isBlank()){
            var id=net.minecraft.resources.ResourceLocation.tryParse(row.getString("Item"));
            if(id!=null)net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id).ifPresent(item->{
                g.fill(ix+2,iy+2,ix+24,iy+24,RAISED);g.renderItem(item.getDefaultInstance(),ix+5,iy+5);
            });
        }
        int tx=x+(large?46:41),ty=y+(large?21:h<45?(h-9)/2:home?h/2-12:8);
        g.drawString(font,fit(title,w-(tx-x)-18),tx,ty,hover?accent:TEXT,false);
        if(hover)g.drawString(font,"›",b.right()-13,ty,BRASS,false);
        if(large){
            var lines=font.split(Component.literal(description),w-24);
            for(int n=0;n<Math.min(lines.size(),(h-44)/11);n++)
                g.drawString(font,lines.get(n),x+12,y+43+n*11,highlight?BRASS:MUTED,false);
        } else if(home&&h>=44)g.drawString(font,fit(description,w-53),tx,ty+15,MUTED,false);
        else if(!home){
            g.drawString(font,fit(status,w-53),tx,y+(h<55?20:25),highlight?BRASS:TEAL,false);
            g.drawString(font,fit(description,w-52),tx,b.bottom()-(h<55?14:22),MUTED,false);
            if(row.getString("Kind").equals("shipment")&&row.getInt("Quantity")>0){
                int filled=(int)((w-12)*Math.clamp((double)row.getInt("Delivered")/row.getInt("Quantity"),0,1));
                g.fill(x+6,b.bottom()-5,b.right()-6,b.bottom()-3,EDGE);
                g.fill(x+6,b.bottom()-5,x+6+filled,b.bottom()-3,TEAL);
            }
        }
    }

    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        background(g,width,height);
        if(exchange!=null){
            exchange.draw(g,mx,my,readTimedOut?text("timeout"):lastResult,pending);
            super.render(g,mx,my,dt);
            exchange.tooltip(g,mx,my);
            return;
        }
        int x=grid.left(),w=grid.width(),end=x+w;
        if(section==0)renderDashboard(g);
        else{
            String label=switch(intent){case "PUBLISH"->desk("sell").getString();case "SEND"->desk("send").getString();
                case "COUNTER"->desk("counter").getString();case "OFFERS"->desk("offers").getString();case "ARCHIVE"->text("exchange.journal");default->text("tab."+IDS[section]);};
            heading(g,x+34,13,label,w-(section==4||section==5||section==13||section==14?165:100),w<400?1:1.25f);
            if(grid.top()>=74)g.drawString(font,fit(guidance(),w-6),x+2,grid.top()-42,MUTED,false);
            if(cards.isEmpty()){
                String msg=readTimedOut?text("timeout"):received==0?text("loading"):onlyProblems?text("filtered_empty"):
                        !query.isBlank()?text("search_empty"):desk("empty").getString();
                int cy=grid.top()+9;
                g.drawString(font,fit(msg,w-16),x+6,cy,BRASS,false);
                if(received>0&&query.isBlank()&&!onlyProblems){
                    var help=desk(switch(section){case 4->"empty_point";case 5->"empty_store";case 7->"empty_orders";
                        case 10->"empty_fleet";case 13->"empty_supply";default->"empty_other";});
                    g.enableScissor(x,cy+13,end,grid.bottom());g.drawWordWrap(font,help,x+6,cy+17,w-12,MUTED);g.disableScissor();
                }
            }
            String status=lastResult.isBlank()?(pending?text("sync"):state.getInt("Total")>32?(page+1)+" / "+((state.getInt("Total")+31)/32):""):lastResult;
            g.drawString(font,fit(status,w),x,height-13,MUTED,false);
        }
        g.enableScissor(x,grid.top(),end,grid.bottom());
        String hint="";
        for(int i=0;i<cards.size();i++){
            var b=grid.box(i,scroll);var button=cards.get(i);
            if(!button.visible)continue;
            boolean over=b.contains(mx,my)&&my>=grid.top()&&my<grid.bottom();
            renderCard(g,i,b,over||button.isFocused());
            if(!button.showHint(net.minecraft.Util.getMillis()))continue;
            if(over&&section==0&&b.height()<70)hint=desk(tasks.get(i).key()+".hint").getString();
            if(over&&section!=0){String line=subline(rows.get(i));if(font.width(line)>b.width()-52)hint=line;}
        }
        g.disableScissor();
        int limit=grid.limit(cards.size());
        if(limit>0){
            int h=Math.max(9,grid.height()*grid.height()/(grid.height()+limit));
            int y=grid.top()+(grid.height()-h)*scroll/limit;
            g.fill(end+3,y,end+5,y+h,BRASS);
        }
        super.render(g,mx,my,dt);
        if(!hint.isBlank())g.renderTooltip(font,font.split(Component.literal(hint),Math.min(240,w-20)),mx,my);
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(exchange!=null)return super.mouseClicked(x,y,button);
        if(y>=grid.top()&&y<grid.bottom())return super.mouseClicked(x,y,button);
        for(var card:cards)card.visible=false;
        try{return super.mouseClicked(x,y,button);}finally{positionCards();}
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==290||key==72&&hasControlDown()){openGuide();return true;}
        if(search!=null&&!search.isFocused()&&(key==70&&hasControlDown()||key==47)){setFocused(search);return true;}
        if(key==82&&hasControlDown()){refresh();return true;}
        if(exchange!=null)return super.keyPressed(key,scan,mods);
        if(key==267||key==266){scroll+=(key==267?1:-1)*grid.height();positionCards();return true;}
        return super.keyPressed(key,scan,mods);
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(exchange!=null)return exchange.scroll(vertical);
        scroll-=(int)(vertical*30);positionCards();return true;
    }
    @Override public boolean isPauseScreen(){return false;}
}
