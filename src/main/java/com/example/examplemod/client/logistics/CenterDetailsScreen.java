package com.example.examplemod.client.logistics;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import static com.example.examplemod.client.logistics.LogisticsSkin.*;

/** Read-only detail surface for narrow scaled windows. Never performs mutations. */
public final class CenterDetailsScreen extends Screen implements CenterResponseScreen {
    private final LogisticsCenterScreen parent;
    private CompoundTag row;
    private final java.util.UUID id;
    private int left, panelWidth, scroll, contentHeight;
    private final long opened=net.minecraft.Util.getMillis();
    private ActionButton actions, shortcut;
    private boolean start = true;
    public CenterDetailsScreen(LogisticsCenterScreen parent, CompoundTag row) {
        super(tr("details")); this.parent=parent; this.row=row.copy();this.id=row.getUUID("Id");
    }
    @Override protected void init() {
        com.example.examplemod.client.CommunityFx.load();panelWidth=Math.min(620,width-24);left=(width-panelWidth)/2;
        addRenderableWidget(new ActionButton(left+panelWidth-32,21,32,25,Component.empty(),
                () -> minecraft.setScreen(CenterGuideScreen.forDetails(parent,this,row.getString("Kind"))),15)
                .hint(tr("ui.help")).narration(tr("ui.help")));
        int secondary=Math.min(90,(panelWidth-18)/5);
        addRenderableWidget(new ActionButton(left,height-38,secondary,24,tr("back"),this::onClose).hint(tr("setup_route.back_hint")));
        addRenderableWidget(new ActionButton(left+secondary+8,height-38,secondary,24,tr(row.hasUUID("OpenId")?"ui.open_linked":"map"),()->{if(row.hasUUID("OpenId")&&!row.getString("OpenKind").isBlank()){parent.focusObject(row.getString("OpenKind"),row.getUUID("OpenId"));minecraft.setScreen(parent);}else LogisticsMapOverlay.open(parent,row);})).hint(tr(row.hasUUID("OpenId")?"ui.open_linked_hint":"map_hint"));
        int ax=left+secondary*2+16;
        int actionWidth=Math.max(secondary,Math.min(90,font.width(tr("actions"))+12));
        actions=addRenderableWidget(new ActionButton(ax,height-38,actionWidth,24,
                LogisticsCenterScreen.desk("more"),()->minecraft.setScreen(new CenterActionsScreen(parent,parent.snapshot())))
                .hint(tr("home.actions_help")));
        int sx=ax+actionWidth+6;
        shortcut=addRenderableWidget(new ActionButton(sx,height-38,left+panelWidth-sx,24,tr("actions"),()->{
            if(!parent.ready(id))return;
            var form=FreightDesk.form(parent.snapshot(),FreightDesk.next(row,parent.intent()));
            if(form!=null)parent.openForm(form);
        }).primary());
        actions.visible=shortcut.visible=actions.active=shortcut.active=false;
        parent.selectForDetails(id);
    }
    @Override public void tick(){
        super.tick();parent.tick();
        if(!parent.ready(id)){actions.active=shortcut.active=false;return;}
        var current=parent.snapshot();
        String code=FreightDesk.next(row,parent.intent());
        var form=FreightDesk.form(current,code);
        var forms=current.getList("Forms",10);
        actions.active=actions.visible=forms.size()>(form==null?0:1);
        actions.setMessage(form==null?tr("actions"):LogisticsCenterScreen.desk("more"));
        shortcut.active=shortcut.visible=form!=null;
        if(form!=null)shortcut.setMessage(tr("action."+code));
        if(start&&form!=null&&java.util.Set.of("PUBLISH","SEND").contains(parent.intent())){
            start=false;parent.openForm(form);
        }
    }
    @Override public void accept(CompoundTag response){
        parent.accept(response);
        if(response.getBoolean("Unchanged"))return;
        var current=parent.snapshot().getCompound("SelectedRow");
        row=current.hasUUID("Id")&&current.getUUID("Id").equals(id)?current.copy():new CompoundTag();
    }
    @Override public void render(GuiGraphics g,int mx,int my,float dt) {
        background(g,width,height);
        int symbol=switch(row.getString("Kind")){case "train"->2;case "line"->3;case "station","point"->4;case "warehouse"->5;case "offer"->6;default->7;};
        boolean local = "local".equals(FreightDesk.caption(row));
        String subline = local ? LogisticsCenterScreen.desk("local").getString()
                : row.getString("Kind").equals("point") ? summary(row) : LogisticsCenterScreen.subline(row);
        header(g,left,12,panelWidth-38,Component.literal(row.isEmpty()?text("object_unavailable"):name(row)),Component.literal(subline),symbol);
        if(row.isEmpty())scroll=0;int top=64,bottom=height-48,y=top+12-scroll;
        surface(g,left,top,panelWidth,Math.max(10,bottom-top),PANEL);
        g.enableScissor(left+8,top+6,left+panelWidth-8,bottom-5);
        if(row.isEmpty())y=wrapped(g,text("object_unavailable"),y,MUTED);
        else {y=instruction(g,y);y=CenterVisualContent.render(g,row,left+14,y,panelWidth-30,opened,my>=top+6&&my<bottom-5?mx:Integer.MIN_VALUE,my);var details=row.copy();if(row.getString("Kind").equals("warehouse"))details.remove("Stock");if(row.getString("Kind").equals("line"))details.remove("Details");
            if (local) {
                // Rail-only hardware is optional for local deliveries. Keep the server snapshot intact.
                details.putString("Status","CONNECTED");
                if ("OFF".equals(details.getString("Automatic"))) details.remove("Automatic");
                details.getList("Details",10).removeIf(raw -> raw instanceof CompoundTag part
                        && "postbox".equals(part.getString("Label")) && "MISSING".equals(part.getString("State")));
            }
            g.hLine(left+14,left+panelWidth-16,y+2,EDGE);y+=16;
            if ("shipment".equals(row.getString("Kind"))) {
                // The route diagram already presents both endpoints and the unit counters.
                for (String key : java.util.List.of("SourceName","DestinationName","Packaged","Delivered"))
                    details.remove(key);
                if (details.getInt("Recovered")==0) details.remove("Recovered");
            }
            for(var field:fields(details)){
            if ("shipment".equals(row.getString("Kind")) && field.label().equals(text("state"))) continue;
            icon(g,left+14,y,field.icon(),MUTED);var label=Component.literal(field.label());g.drawWordWrap(font,label,left+33,y,panelWidth-49,MUTED);
            y+=font.wordWrapHeight(label,panelWidth-49)+6;y=wrapped(g,field.value(),y,TEXT)+12;
        }
        }
        contentHeight=y+scroll-top+16;
        scroll=Math.min(scroll,CenterPresentation.scrollLimit(contentHeight,bottom-top));
        g.disableScissor();
        if(contentHeight>bottom-top){int track=bottom-top-12,thumb=Math.max(14,track*(bottom-top)/contentHeight);int sy=top+6+(track-thumb)*scroll/Math.max(1,contentHeight-(bottom-top));g.fill(left+panelWidth-4,sy,left+panelWidth-2,sy+thumb,TEAL);}
        super.render(g,mx,my,dt);
        if(my>=top+6&&my<bottom-5)CenterVisualContent.tooltip(g,row,left+14,visualY,panelWidth-30,mx,my);
    }
    private int visualY;
    private int instruction(GuiGraphics g,int y){
        String message="";
        if(!row.getString("BlockedReason").isBlank())message=result(row.getString("BlockedReason"));
        else if(row.getBoolean("Pickup")){
            message=LogisticsCenterScreen.desk(row.getBoolean("Waiting")?"collect":
                    "collected".equals(FreightDesk.caption(row))?"collected":"arrival").getString();
            if(font.width(LogisticsCenterScreen.subline(row))>panelWidth-94)y=wrapped(g,LogisticsCenterScreen.address(row.getCompound("Location")),y,BRASS);
        }else if(!row.getString("FleetHint").isBlank())message=LogisticsCenterScreen.subline(row);
        else if(row.getString("Kind").equals("point") && row.getBoolean("Manage")){
            String code=FreightDesk.next(row,parent.intent());
            message=code.isBlank()?LogisticsCenterScreen.desk("terminal_done").getString():
                    LogisticsCenterScreen.desk("step."+code).getString();
        }else if ("NETWORK_PENDING".equals(row.getString("TickerStatus")))
            message = text("journey.check.network_pending");
        else if(row.getString("Kind").equals("warehouse")&&parent.intent().equals("COUNTER"))
            message=LogisticsCenterScreen.desk(row.getBoolean("PickupOpen")?"counter_done":"counter_setup").getString();
        else if(row.getString("Kind").equals("warehouse")&&row.getBoolean("Manage")) {
            String check = !row.getString("TickerStatus").equals("CONNECTED") ? "stock" :
                    switch (row.getString("Receiver")) {
                        case "NOT_CONFIGURED" -> "send_only";
                        case "CONNECTED" -> row.getBoolean("PickupOpen") ? "counter_open" : "test";
                        default -> "receive";
                    };
            message = text("journey.check." + check);
        }else if(row.getString("Kind").equals("trade_contract"))
            message=LogisticsCenterScreen.desk("guide.supply").getString();
        if ("shipment".equals(row.getString("Kind")) && !row.getBoolean("Waiting")) {
            String check = CargoJourney.check(row.getString("WaitReason"));
            if (!check.isBlank()) message = text("journey.check." + check);
        }
        if(!message.isBlank())y=wrapped(g,message,y,TEAL)+6;
        visualY=y;return y;
    }
    private int wrapped(GuiGraphics g,String value,int y,int color) {
        if(value.isBlank())return y;
        Component component=Component.literal(value);
        g.drawWordWrap(font,component,left+14,y,panelWidth-30,color);
        return y+font.wordWrapHeight(component,panelWidth-30)+5;
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical) {
        scroll=Math.max(0,Math.min(CenterPresentation.scrollLimit(contentHeight,height-112),scroll-(int)(vertical*22)));
        return true;
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
