package com.example.examplemod.personnel;



import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid=Personnel.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class CabinetStorageScreen extends ContainerScreen {

    private final CabinetMenu cabinet;
    private CabinetDisplaySwitch toggle;
    private boolean shown;
    private static final int PANEL_HEIGHT=124, ROW_TOP=36, ROW_HEIGHT=28, VISIBLE_ROWS=3;
    private int scroll;
    private int dragOffset=-1;

    private int panelWidth(){return Math.max(0,Math.min(122,leftPos-3));}
    private int panelX(){return leftPos-2-panelWidth();}
    private int maxScroll(){return Math.max(0,cabinet.research.getList("rows",10).size()-VISIBLE_ROWS);}
    private int trackTop(){return topPos+ROW_TOP;}
    private int trackHeight(){return ROW_HEIGHT*VISIBLE_ROWS;}
    private int thumbHeight(int max){return Math.max(10,trackHeight()*VISIBLE_ROWS/(VISIBLE_ROWS+max));}
    private int thumbTop(int max){return trackTop()+(trackHeight()-thumbHeight(max))*scroll/max;}

    private void label(GuiGraphics g,String value,int x,int y,int space,int color,boolean right){
        if(space<=0 || value.isEmpty())return;
        float scale=.8f;
        String text=font.plainSubstrByWidth(value,(int)(space/scale));
        g.pose().pushPose();
        g.pose().translate(right?x-font.width(text)*scale:x,y,0);
        g.pose().scale(scale,scale,1);
        g.drawString(font,text,0,0,color,false);
        g.pose().popPose();
    }
    private void timer(GuiGraphics g,String title,String value,int x,int y,int w,int color){
        int timeWidth=(int)Math.ceil(font.width(value)*.8)+2;
        label(g,title,x+4,y,w-timeWidth-10,color,false);
        label(g,value,x+w-4,y,w-8,color,true);
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my){
        super.renderBg(g,partial,mx,my);
        var data=cabinet.research;
        int w=panelWidth(),x=panelX(),y=topPos;
        if(data.isEmpty() || w<12)return;
        var rows=data.getList("rows",10);
        int max=maxScroll();
        scroll=Math.clamp(scroll,0,max);
        g.fill(x,y,x+w,y+PANEL_HEIGHT,0xff253632);
        label(g,data.getString("title"),x+4,y+4,w-8,0xffffdb9b,false);
        timer(g,"Осталось",data.getString("remainingTime"),x,y+15,w,0xffeef3e9);
        timer(g,"Запас",data.getString("supplyTime"),x,y+24,w,0xffd9a65e);
        int right=x+w-(max>0?10:4);
        for(int i=0;i<Math.min(rows.size(),VISIBLE_ROWS);i++){
            var row=rows.getCompound(scroll+i);
            var stack=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(row.getString("item"))).getDefaultInstance();
            int top=y+ROW_TOP+ROW_HEIGHT*i,need=row.getInt("need"),used=row.getInt("used"),stock=Math.min(need-used,row.getInt("stock"));
            g.pose().pushPose();
            g.pose().translate(x+4,top,0);
            g.pose().scale(.75f,.75f,1);
            g.renderItem(stack,0,0);
            g.pose().popPose();
            label(g,(row.contains("label")?Component.translatable(row.getString("label")):stack.getHoverName()).getString(),x+18,top+2,right-x-18,0xffeef3e9,false);
            int start=x+4,bar=right-start;
            g.fill(start,top+13,right,top+16,0xff59635f);
            g.fill(start,top+13,start+(int)((long)bar*(used+stock)/need),top+16,0xffd9a65e);
            g.fill(start,top+13,start+(int)((long)bar*used/need),top+16,0xff6cb583);
            label(g,"Не хватает: "+(need-used-stock),start,top+18,bar,0xffe2e7de,false);
        }
        if(max>0){
            int tx=x+w-7,ty=thumbTop(max);
            g.fill(tx,trackTop(),tx+4,trackTop()+trackHeight(),0xff162822);
            g.fill(tx,ty,tx+4,ty+thumbHeight(max),0xff95b5a4);
        }
    }
    @Override protected void renderTooltip(GuiGraphics g,int mouseX,int mouseY){
        super.renderTooltip(g,mouseX,mouseY);
        var rows=cabinet.research.getList("rows",10);
        int max=maxScroll();
        int right=panelX()+panelWidth()-(max>0?10:4);
        int y=mouseY-trackTop();
        if(panelWidth()<12 || mouseX<panelX()+4 || mouseX>=right || y<0 || y>=ROW_HEIGHT*VISIBLE_ROWS
                || y%ROW_HEIGHT<11 || y%ROW_HEIGHT>=18)return;
        int index=Math.clamp(scroll,0,max)+y/ROW_HEIGHT;
        if(index>=rows.size())return;
        var row=rows.getCompound(index);
        var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(row.getString("item")));
        int used=row.getInt("used"), stock=row.getInt("stock");
        g.renderComponentTooltip(font,java.util.List.of(row.contains("label")?Component.translatable(row.getString("label")):item.getDescription(),
                Component.literal("Использовано: "+used),
                Component.literal("В шкафу: "+stock),
                Component.literal("Нужно принести: "+Math.max(0,row.getInt("need")-used-stock))),mouseX,mouseY);
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){
        int max=maxScroll();
        if(max>0 && x>=panelX() && x<panelX()+panelWidth() && y>=topPos && y<topPos+PANEL_HEIGHT){
            scroll=Math.clamp(scroll-(int)Math.signum(dy),0,max);return true;
        }
        return super.mouseScrolled(x,y,dx,dy);
    }
    private void dragThumb(double y,int max){
        double position=(y-dragOffset-trackTop())/(trackHeight()-thumbHeight(max));
        scroll=(int)Math.round(Math.clamp(position,0,1)*max);
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        int max=maxScroll();
        if(max>0 && button==0 && x>=leftPos-11 && x<leftPos-2 && y>=trackTop() && y<trackTop()+trackHeight()){
            int thumb=thumbTop(max);
            dragOffset=y>=thumb && y<thumb+thumbHeight(max)?(int)(y-thumb):thumbHeight(max)/2;
            dragThumb(y,max);return true;
        }
        if(!cabinet.research.isEmpty() && x>=panelX() && x<leftPos-2 && y>=topPos && y<topPos+PANEL_HEIGHT)return true;
        return super.mouseClicked(x,y,button);
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(button==0 && dragOffset>=0){
            int max=maxScroll();
            if(max>0)dragThumb(y,max);
            return true;
        }
        return super.mouseDragged(x,y,button,dx,dy);
    }

    private CabinetStorageScreen(ChestMenu menu,Inventory inventory,Component title) {
        super(menu,inventory,title);
        cabinet=(CabinetMenu)menu;
    }
    @SubscribeEvent public static void register(RegisterMenuScreensEvent event) {
        event.register(CabinetMenu.TYPE.get(),CabinetStorageScreen::new);
    }
    @Override protected void init() {
        super.init();
        dragOffset=-1;
        toggle=addRenderableWidget(new CabinetDisplaySwitch(leftPos+imageWidth-66,topPos+2,cabinet.showsInstruments(),
                value->minecraft.gameMode.handleInventoryButtonClick(cabinet.containerId,value?1:0)));
        toggle.active=!minecraft.player.isSpectator();
        updateToggle();
    }
    @Override protected void containerTick() {
        super.containerTick();
        if (shown!=cabinet.showsInstruments()) updateToggle();
    }
    private void updateToggle() {
        shown=cabinet.showsInstruments();
        toggle.setMode(shown);
    }
    @Override public boolean mouseReleased(double mx,double my,int button) {
        if(button==0 && dragOffset>=0){dragOffset=-1;return true;}
        if (button==0 && toggle.pressed()) {
            toggle.onRelease(mx,my);
            setDragging(false);
            return true;
        }
        return super.mouseReleased(mx,my,button);
    }
}