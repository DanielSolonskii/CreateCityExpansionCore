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
    private ActionButton actions;
    public CenterDetailsScreen(LogisticsCenterScreen parent, CompoundTag row) {
        super(tr("details")); this.parent=parent; this.row=row.copy();this.id=row.getUUID("Id");
    }
    @Override protected void init() {
        com.example.examplemod.client.CommunityFx.load();panelWidth=Math.min(620,width-24);left=(width-panelWidth)/2;
        int secondary=Math.min(90,(panelWidth-28)/3);
        addRenderableWidget(new ActionButton(left,height-38,secondary,24,tr("back"),this::onClose).hint(tr("setup_route.back_hint")));
        addRenderableWidget(new ActionButton(left+secondary+8,height-38,secondary,24,tr(row.hasUUID("OpenId")?"ui.open_linked":"map"),()->{if(row.hasUUID("OpenId")&&!row.getString("OpenKind").isBlank()){parent.focusObject(row.getString("OpenKind"),row.getUUID("OpenId"));minecraft.setScreen(parent);}else LogisticsMapOverlay.open(parent,row);})).hint(tr(row.hasUUID("OpenId")?"ui.open_linked_hint":"map_hint"));
        actions=addRenderableWidget(new ActionButton(left+secondary*2+16,height-38,panelWidth-secondary*2-16,24,tr("actions"),()->minecraft.setScreen(new CenterActionsScreen(parent,parent.snapshot()))).primary().hint(tr("home.actions_help")));
        actions.active=false;parent.selectForDetails(id);
    }
    @Override public void tick(){super.tick();parent.tick();var selected=parent.snapshot().getCompound("SelectedRow");actions.active=selected.hasUUID("Id")&&selected.getUUID("Id").equals(id)&&!parent.snapshot().getList("Forms",10).isEmpty();}
    @Override public void accept(CompoundTag response){parent.accept(response);var current=parent.snapshot().getCompound("SelectedRow");row=current.hasUUID("Id")&&current.getUUID("Id").equals(id)?current.copy():new CompoundTag();}
    @Override public void render(GuiGraphics g,int mx,int my,float dt) {
        background(g,width,height);
        int symbol=switch(row.getString("Kind")){case "train"->2;case "line"->3;case "station","point"->4;case "warehouse"->5;case "offer"->6;default->7;};
        header(g,left,12,panelWidth,Component.literal(row.isEmpty()?text("object_unavailable"):name(row)),tr("ui.object_details"),symbol);
        if(row.isEmpty())scroll=0;int top=64,bottom=height-48,y=top+12-scroll;
        surface(g,left,top,panelWidth,Math.max(10,bottom-top),PANEL);
        g.enableScissor(left+8,top+6,left+panelWidth-8,bottom-5);
        if(row.isEmpty())y=wrapped(g,text("object_unavailable"),y,MUTED);
        else {y=CenterVisualContent.render(g,row,left+14,y,panelWidth-30,opened,my>=top+6&&my<bottom-5?mx:Integer.MIN_VALUE,my);var details=row.copy();if(row.getString("Kind").equals("warehouse"))details.remove("Stock");if(row.getString("Kind").equals("line"))details.remove("Details");
            g.hLine(left+14,left+panelWidth-16,y+2,EDGE);y+=16;
            for(var field:fields(details)){
            icon(g,left+14,y,field.icon(),MUTED);var label=Component.literal(field.label());g.drawWordWrap(font,label,left+33,y,panelWidth-49,MUTED);
            y+=font.wordWrapHeight(label,panelWidth-49)+6;y=wrapped(g,field.value(),y,TEXT)+12;
        }
        }
        contentHeight=y+scroll-top+16;
        scroll=Math.min(scroll,CenterPresentation.scrollLimit(contentHeight,bottom-top));
        g.disableScissor();
        if(contentHeight>bottom-top){int track=bottom-top-12,thumb=Math.max(14,track*(bottom-top)/contentHeight);int sy=top+6+(track-thumb)*scroll/Math.max(1,contentHeight-(bottom-top));g.fill(left+panelWidth-4,sy,left+panelWidth-2,sy+thumb,TEAL);}
        super.render(g,mx,my,dt);
        if(my>=top+6&&my<bottom-5)CenterVisualContent.tooltip(g,row,left+14,top+12-scroll,panelWidth-30,mx,my);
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
