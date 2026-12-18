package com.example.examplemod.client.screen;

import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.map.CityCartographyLayer;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.projectboard.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import static com.example.examplemod.client.screen.ProjectChrome.*;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;

/** Project geometry is independent of claims, block placement and city transport objects. */
final class BoardPlanScreen extends Screen {
    private final PolishedWorldMapScreen atlas;
    private final CityMapPanel map;
    private final BoardMapIndex.Pin pin;
    private final ArrayDeque<BoardPlan> undo=new ArrayDeque<>();
    private BoardPlan draft;
    private int split,drag=-1;
    private BlockPos preview;
    private boolean pan,discard,centered,stale,editing;
    private UUID pending;
    private long deadline;
    private String notice="";

    BoardPlanScreen(PolishedWorldMapScreen atlas,CityMapPanel map,BoardMapIndex.Pin pin){
        super(label("title"));
        this.atlas=atlas;this.map=map;this.pin=pin;
        draft=pin.plan();
        if(draft.points().isEmpty())draft=draft.draft(pin.facility()!=BoardFacility.MAINLINE,List.of());
    }
    private static Component label(String key,Object... values){
        return Component.translatable("board.ccec.plan."+key,values);
    }
    private boolean editor(){
        var player=minecraft.player;
        if(player==null || pin.completed() || player.isSpectator() || !map.dimensionId().equals(player.level().dimension().location()))return false;
        return switch(pin.scope()){
            case CITY -> {
                var city=CityPublicDirectory.profile(draft.city());
                yield city!=null && city.own();
            }
            case SERVER -> player.hasPermissions(2);
            case PRIVATE -> player.getUUID().equals(pin.author());
        };
    }
    private boolean dirty(){
        return !draft.points().equals(pin.plan().points()) || !draft.points().isEmpty() && draft.area()!=pin.plan().area();
    }
    private boolean editable(){return editor() && pending==null && !stale;}
    private boolean validSize(){return draft.points().isEmpty() || draft.points().size()>=(draft.area()?3:2);}
    private void focus(){
        int x=pin.pos().getX(),z=pin.pos().getZ(),loX=x,hiX=x,loZ=z,hiZ=z;
        for(var p:draft.points()){
            loX=Math.min(loX,p.getX());hiX=Math.max(hiX,p.getX());
            loZ=Math.min(loZ,p.getZ());hiZ=Math.max(hiZ,p.getZ());
        }
        double zoom=Math.min((split-45.0)/(hiX-loX+1),(height-55.0)/(hiZ-loZ+1));
        map.restoreView((loX+hiX+1)*.5,(loZ+hiZ+1)*.5,Math.min(zoom,Math.max(1.25,map.zoom())));
    }
    private void control(String key,int x,int y,int w,Runnable task,boolean enabled,boolean selected){
        addRenderableWidget(new Control(x,y,w,label(key),task,key.equals("save") || key.equals("remove"),selected)).active=enabled;
    }
    @Override protected void init(){
        editing=editor();
        split=width-Math.clamp(width*2/5,158,228);
        if(!centered){focus();centered=true;}
        int x=split+9,w=width-x-9,half=(w-4)/2;
        if(editor()){
            control("line",x,47,half,()->change(draft.draft(false,draft.points())),editable() && draft.area(),!draft.area());
            control("area",x+half+4,47,half,()->change(draft.draft(true,draft.points())),editable() && !draft.area(),draft.area());
            control("undo",x,119,half,this::undo,editable() && !undo.isEmpty(),false);
            control("clear",x+half+4,119,half,()->change(draft.draft(draft.area(),List.of())),editable() && !draft.points().isEmpty(),false);
            control(draft.points().isEmpty() && dirty()?"remove":"save",x,height-28,half,this::save,editable() && dirty() && validSize(),false);
        }
        control("fit",x,144,w,this::focus,true,false);
        control("back",x+half+4,height-28,half,this::onClose,pending==null,false);
    }
    private void change(BoardPlan value){
        if(!editable() || draft.equals(value))return;
        if(undo.size()==64)undo.removeFirst();
        undo.addLast(draft);draft=value;reset();
    }
    private void reset(){notice="";discard=false;drag=-1;preview=null;rebuildWidgets();}
    private void undo(){if(editable() && !undo.isEmpty()){draft=undo.removeLast();reset();}}
    private void save(){
        if(!editable() || !dirty() || !validSize())return;
        var view=CityPublicDirectory.viewId();var world=CityPublicDirectory.worldId(map.dimensionId());
        if(view==null || world==null){notice="stale";return;}
        pending=UUID.randomUUID();deadline=Util.getMillis()+7000;notice="saving";
        PacketDistributor.sendToServer(new BoardMapNetwork.Edit(pending,view,world,pin.pos(),draft));
        rebuildWidgets();
    }
    void receive(BoardMapNetwork.Result result){
        if(!result.nonce().equals(pending))return;
        pending=null;notice=result.status();
        if("ok".equals(notice)){
            atlas.boardPins.refresh();
            atlas.closeAtlasTool();
            minecraft.player.displayClientMessage(label("saved"),true);
            return;
        }
        stale="stale".equals(notice) || "permission".equals(notice);
        if(stale)atlas.boardPins.refresh();
        rebuildWidgets();
    }
    @Override public void tick(){
        if(editing!=editor())rebuildWidgets();
        if(pending!=null && Util.getMillis()>=deadline){
            pending=null;notice="timeout";atlas.boardPins.refresh();rebuildWidgets();
        }
    }
    @Override public void onClose(){
        if(pending!=null)return;
        if(dirty() && !discard){notice="discard";discard=true;return;}
        atlas.closeAtlasTool();
    }
    @Override public void removed(){
        map.setPrecisionInput(false);
        super.removed();
    }
    private boolean canvas(double x,double y){return x>=3 && x<split-3 && y>=3 && y<height-3;}
    private BlockPos point(double x,double y){
        var p=map.placeIconAt(x,y,pin.pos().getY());
        return p==null?null:new BlockPos(p.getX(),pin.pos().getY(),p.getZ());
    }
    private int sx(BlockPos p){return map.worldToScreenX(p.getX()+.5);}
    private int sy(BlockPos p){return map.worldToScreenY(p.getZ()+.5);}
    @Override public boolean mouseClicked(double x,double y,int button){
        if(!canvas(x,y))return super.mouseClicked(x,y,button);
        if(button==1 || button==2 || !editable()){pan=true;return true;}
        if(button!=0)return true;
        var points=draft.points();
        for(int i=0;i<points.size();i++)if(Math.hypot(sx(points.get(i))-x,sy(points.get(i))-y)<=5){
            drag=i;preview=null;return true;
        }
        var p=point(x,y);
        if(p==null){notice="border";return true;}
        if(points.size()>=BoardPlan.MAX){notice="limit";return true;}
        var next=new ArrayList<>(points);next.add(p);change(draft.draft(draft.area(),next));return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(pan){map.restoreView(map.centerX()-dx/map.zoom(),map.centerZ()-dy/map.zoom(),map.zoom());return true;}
        if(drag>=0 && canvas(x,y)){preview=point(x,y);return true;}
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button){
        if(pan){pan=false;return true;}
        if(drag>=0){
            if(canvas(x,y) && preview!=null){
                var next=new ArrayList<>(draft.points());next.set(drag,preview);change(draft.draft(draft.area(),next));
            }
            drag=-1;preview=null;return true;
        }
        return super.mouseReleased(x,y,button);
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){return canvas(x,y) && map.mouseScrolled(x,y,dy);}
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==GLFW.GLFW_KEY_ESCAPE){onClose();return true;}
        if(hasControlDown() && key==GLFW.GLFW_KEY_Z){undo();return true;}
        if(hasControlDown() && key==GLFW.GLFW_KEY_S){save();return true;}
        return super.keyPressed(key,scan,mods);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick){}
    @Override public void render(GuiGraphics g,int mx,int my,float tick){
        g.fill(0,0,width,height,DARK);
        map.setChromeAvoidRight(split);map.setProjectFocus(false,false);map.setPrecisionInput(true);map.setVisualOverlay(null);
        map.render(g,3,3,split-6,height-6,-10000,-10000);
        g.enableScissor(3,3,split-3,height-3);
        try{
            var points=draft.points();
            if(drag>=0 && preview!=null){points=new ArrayList<>(points);points.set(drag,preview);}
            CityCartographyLayer.project(g,map,points,draft.area(),MINT,true);
            int x=sx(pin.pos()),y=sy(pin.pos());
            g.fill(x-4,y-4,x+5,y+5,DARK);g.renderOutline(x-4,y-4,9,9,GOLD);g.fill(x-1,y-1,x+2,y+2,GOLD);
            g.drawCenteredString(font,fit(font,Component.literal(pin.title()),split-16),x,y-17,PAPER);
        }finally{g.disableScissor();}
        frame(g,split,2,width-split-2,height-5);
        int x=split+9,w=width-x-9;
        g.drawString(font,fit(font,Component.literal(pin.title()),w),x,11,PAPER,false);
        String scope=Component.translatable(pin.facility().label()).getString()+(pin.facility().large()?" · "+pin.progress()+"%":"");
        g.drawString(font,fit(font,Component.literal(scope),w),x,24,MINT,false);
        g.fill(x,39,x+w,40,LINE);
        boolean edit=editor();
        if(!edit)g.drawString(font,label(draft.points().isEmpty()?"empty":draft.area()?"area":"line"),x,50,GOLD,false);
        int y=70;
        for(var line:font.split(label(edit?"help":"view"),w)){
            g.drawString(font,line,x,y,SOFT,false);y+=10;
        }
        g.drawString(font,label("points",draft.points().size(),BoardPlan.MAX),x,107,PAPER,false);
        String tip=!notice.isEmpty()?notice:!edit?"readonly":dirty() && draft.points().isEmpty()?"confirm_remove"
                :!validSize() || draft.points().isEmpty()?draft.area()?"area_help":"line_help":"check";
        y=171;
        for(var line:font.split(label(tip),w)){
            if(y+9>height-31)break;
            g.drawString(font,line,x,y,GOLD,false);y+=10;
        }
        super.render(g,mx,my,tick);
    }
}
