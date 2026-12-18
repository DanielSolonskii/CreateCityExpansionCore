package com.example.examplemod.client.screen;

import java.util.*;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.map.MapLabelLayout;
import com.example.examplemod.projectboard.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/** One cache per open atlas. Publish complete directory snapshots between frames. */
public final class BoardMapOverlay {
    private UUID view,world,pending;
    private ResourceLocation dimension;
    private long epoch,revision=-1,next,deadline,expires;
    private Long after;
    private List<BoardMapIndex.Pin> pins=List.of();
    private final List<BoardMapIndex.Pin> incoming=new ArrayList<>();
    private net.minecraft.core.BlockPos focus;
    void focus(net.minecraft.core.BlockPos pos){focus=pos;}
    void refresh(){
        pending=null;after=null;revision=-1;next=0;incoming.clear();
    }
    public static void receive(BoardMapNetwork.Result result){
        if(Minecraft.getInstance().screen instanceof PolishedWorldMapScreen atlas
                && atlas.activeAtlasTool() instanceof BoardPlanScreen editor)editor.receive(result);
    }
    BoardMapIndex.Pin hit(CityMapPanel map,double mx,double my){
        if(!map.isOverlayEnabled(CityMapPanel.Overlay.PROJECTS))return null;
        BoardMapIndex.Pin best=null;
        double closest=50;
        for(var pin:pins){
            double dx=map.worldToScreenX(pin.pos().getX()+.5)-mx,dy=map.worldToScreenY(pin.pos().getZ()+.5)-my;
            if(dx*dx+dy*dy<closest){best=pin;closest=dx*dx+dy*dy;}
        }
        return best;
    }

    List<BoardMapIndex.Pin> projects(){return pins;}
    boolean ready(){return revision>=0 && after==null;}
    static int color(BoardMapIndex.Pin pin){
        if(pin.completed())return 0xff8fbf6a;
        return switch(pin.scope()){
            case SERVER -> 0xffefb45e;
            case CITY -> 0xff70d1ca;
            case PRIVATE -> 0xffaebccc;
        };
    }

    int update(ResourceLocation dim){
        var connection=Minecraft.getInstance().getConnection();
        var currentView=CityPublicDirectory.viewId();
        var currentWorld=CityPublicDirectory.worldId(dim);
        long now=Util.getMillis();
        if(!Objects.equals(currentView,view) || !Objects.equals(currentWorld,world) || !dim.equals(dimension) || epoch!=CityPublicDirectory.accessEpoch()){
            view=currentView;world=currentWorld;dimension=dim;epoch=CityPublicDirectory.accessEpoch();
            pins=List.of();incoming.clear();pending=null;after=null;revision=-1;next=0;focus=null;
        }
        if(view==null || world==null || connection==null || !connection.hasChannel(BoardMapNetwork.Query.TYPE))return 0;
        if(now>=expires && !pins.isEmpty()){pins=List.of();revision=-1;after=null;incoming.clear();pending=null;}
        if(now>=next && (pending==null || now>=deadline)){
            pending=UUID.randomUUID();deadline=now+5000;
            PacketDistributor.sendToServer(new BoardMapNetwork.Query(pending,view,world,revision,after));
        }
        return pins.size();
    }
    public static void receive(BoardMapNetwork.Page page){
        if(Minecraft.getInstance().screen instanceof PolishedWorldMapScreen screen)screen.boardPins.accept(page);
    }
    private void accept(BoardMapNetwork.Page page){
        if(!page.nonce().equals(pending) || !Objects.equals(view,CityPublicDirectory.viewId())
                || epoch!=CityPublicDirectory.accessEpoch() || !Objects.equals(world,CityPublicDirectory.worldId(dimension)))return;
        pending=null;
        if(page.replace())incoming.clear();
        incoming.addAll(page.rows());
        revision=page.revision();
        long now=Util.getMillis();
        if(page.more()){
            after=page.rows().getLast().pos().asLong();next=now+150;
        }else{
            if(page.replace() || after!=null)pins=List.copyOf(incoming);
            incoming.clear();after=null;next=now+1800;
        }
        expires=now+12000;
    }
    void render(GuiGraphics g,CityMapPanel map,WorldMapUiLayout.Rect viewport,int mx,int my){
        if(!map.isOverlayEnabled(CityMapPanel.Overlay.PROJECTS))return;
        long now=Util.getMillis();
        BoardMapIndex.Pin hovered=null;
        int closest=50;
        g.enableScissor(viewport.x(),viewport.y(),viewport.right(),viewport.bottom());
        try{
            for(var pin:pins){
                var plan=pin.plan();
                if(plan==null || plan.points().isEmpty())continue;
                boolean selected=pin.pos().equals(focus);
                com.example.examplemod.client.map.CityCartographyLayer.project(g,map,plan.points(),plan.area(),
                        selected?0xffffda82:color(pin),selected);
            }
            for(var pin:pins){
                int x=map.worldToScreenX(pin.pos().getX()+.5),y=map.worldToScreenY(pin.pos().getZ()+.5);
                if(!viewport.contains(x,y))continue;
                int color=color(pin);
                if(pin.pos().equals(focus))g.renderOutline(x-8,y-9,17,17,0xffffda82);
                if(pin.accepting() || pin.openings()>0){
                    double phase=map.reducedMotion()?.4:Math.floorMod(now+pin.pos().asLong(),1800L)/1800.0;
                    int r=4+(int)(phase*3);
                    int glow=((int)(155*(1-phase))<<24)|(color&0xffffff);
                    // An eight-sided halo at GUI-pixel scale keeps the board legible at every zoom.
                    g.hLine(x-r+2,x+r-2,y-r,glow);g.hLine(x-r+2,x+r-2,y+r,glow);
                    g.vLine(x-r,y-r+2,y+r-2,glow);g.vLine(x+r,y-r+2,y+r-2,glow);
                    for(int dx:new int[]{-1,1})for(int dy:new int[]{-1,1})g.fill(x+dx*(r-1),y+dy*(r-1),x+dx*(r-1)+1,y+dy*(r-1)+1,glow);
                }
                g.fill(x-4,y-3,x+4,y+2,0xff293135);
                g.fill(x-3,y-2,x+3,y+1,color);
                g.fill(x-2,y+2,x-1,y+4,color);g.fill(x+1,y+2,x+2,y+4,color);
                if(pin.facility().large()){
                    g.fill(x-5,y-6,x+5,y-4,0xff293135);
                    g.fill(x-5,y-6,x-5+pin.progress()/10,y-4,0xffffc16a);
                }
                if(viewport.contains(mx,my) && Math.abs(x-mx)<=6 && Math.abs(y-my)<=6){
                    int dist=(x-mx)*(x-mx)+(y-my)*(y-my);
                    if(dist<closest){hovered=pin;closest=dist;}
                }
            }
            if(hovered!=null){
                String name=hovered.title().isBlank()?Component.translatable("block.createcityexpansioncore.project_board").getString():hovered.title();
                name=Component.translatable(hovered.scope().label()).getString()+" · "+name;
                if(hovered.facility()!=BoardFacility.NONE)name+=" · "+Component.translatable(hovered.facility().label()).getString();
                if(hovered.facility().large())name+=" "+hovered.progress()+"%";
                if(hovered.openings()>0)name+=" · "+Component.translatable("board.ccec.openings",hovered.openings()).getString();
                if(hovered.completed())name+=" ✓";
                else if(!hovered.stage().isBlank())name+=" · "+hovered.stage();
                int x=map.worldToScreenX(hovered.pos().getX()+.5),y=map.worldToScreenY(hovered.pos().getZ()+.5);
                map.labels().offer("board/"+hovered.pos().asLong(),name,0xfff3d9a1,x,y,8,Minecraft.getInstance().font.width(name),MapLabelLayout.Priority.HOVER);
            }
        }finally{g.disableScissor();}
    }
}
