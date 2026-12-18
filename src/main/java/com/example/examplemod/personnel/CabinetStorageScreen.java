package com.example.examplemod.personnel;



import com.example.examplemod.client.screen.CabinetPanelChrome;
import com.example.examplemod.client.screen.CommunityPalette;
import static com.example.examplemod.client.screen.CityPylonTheme.*;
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
    private static final int PANEL_WIDTH=166, PANEL_HEIGHT=124, ROW_TOP=46, ROW_HEIGHT=25, VISIBLE_ROWS=3;
    private static final int CONTROLS_TOP=PANEL_HEIGHT+4;
    private final CabinetPanelChrome chrome=new CabinetPanelChrome();
    private int scroll;
    private int page;
    private net.minecraft.nbt.CompoundTag panel(){
        var programs=cabinet.research.getList("programs",10);
        int first=cabinet.research.contains("title")?0:1;
        if(programs.isEmpty())return cabinet.research;
        page=Math.clamp(page,first,programs.size());
        return page==0?cabinet.research:programs.getCompound(page-1);
    }
    private int dragOffset=-1;
    private int panelWidth(){return Math.max(0,Math.min(PANEL_WIDTH,leftPos-7));}
    private int panelX(){return leftPos-5-panelWidth();}
    private float scale(){return Math.max(1,panelWidth())/(float)PANEL_WIDTH;}
    private double localY(double y){return (y-topPos)/scale();}
    private int maxScroll(){return Math.max(0,panel().getList("rows",10).size()-VISIBLE_ROWS);}
    private int trackTop(){return ROW_TOP;}
    private int trackHeight(){return ROW_HEIGHT*VISIBLE_ROWS;}
    private int thumbHeight(int max){return Math.max(10,trackHeight()*VISIBLE_ROWS/(VISIBLE_ROWS+max));}
    private int thumbTop(int max){return trackTop()+(trackHeight()-thumbHeight(max))*scroll/max;}

    private void label(GuiGraphics g,String value,int x,int y,int space,int color){
        g.drawString(font,fit(font,Component.literal(value),space),x,y,color,false);
    }
    private void timer(GuiGraphics g,String title,String value,int y,int color){
        int right=PANEL_WIDTH-8-font.width(value);
        label(g,title,8,y,right-12,MUTED);
        g.drawString(font,value,right,y,color,false);
    }
    private static void bar(GuiGraphics g,int x,int y,int width,int used,long stock,int need){
        g.fill(x,y,x+width,y+3,LINE);
        g.fill(x,y,x+(int)(width*Math.min(need,used+stock)/need),y+3,BRASS_TEXT);
        g.fill(x,y,x+(int)((long)width*used/need),y+3,GREEN);
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my){
        super.renderBg(g,partial,mx,my);
        if(cabinet.research.isEmpty() || panelWidth()<12)return;
        g.pose().pushPose();
        try{
            g.pose().translate(panelX(),topPos,0);
            g.pose().scale(scale(),scale(),1);
            drawPanel(g,(int)Math.floor((mx-panelX())/scale()),(int)Math.floor(localY(my)));
        }finally{g.pose().popPose();}
    }
    private void drawPanel(GuiGraphics g,int mx,int my){
        var data=panel();
        var rows=data.getList("rows",10);
        int max=maxScroll();
        scroll=Math.clamp(scroll,0,max);
        boolean delivery=data.contains("button");
        boolean mixed=delivery && rows.getCompound(0).getInt("weight")>0;
        int w=PANEL_WIDTH;
        String status=delivery?(data.getBoolean("valid")?data.getString("remainingTime"):"Пауза"):"";
        chrome.header(g,font,0,0,w,PANEL_HEIGHT,data.getString("title"),status,delivery);
        chrome.controls(g,font,0,CONTROLS_TOP,w,delivery?page:0,cabinet.research.getList("programs",10).size(),
                cabinet.research.contains("title"),data.getBoolean("valid"),data.getBoolean("admin"),
                data.getBoolean("auto"),mx,my);
        if(mixed){
            long stored=0;
            for(var entry:rows)stored+=((net.minecraft.nbt.CompoundTag)entry).getInt("stock");
            var row=rows.getCompound(0);
            long rest=Math.max(0,row.getInt("need")-row.getInt("used")-stored);
            timer(g,"Ещё нужно",rest+" оч.",23,TEXT);
            bar(g,8,33,w-16,row.getInt("used"),stored,row.getInt("need"));
            label(g,"Любой вид или смесь",8,37,w-16,BRASS_TEXT);
        }else if(delivery){
            timer(g,"Статус",data.getString("supplyTime"),24,GREEN);
            label(g,"Материалы поставки",8,35,w-16,BRASS_TEXT);
        }else{
            timer(g,"Осталось",data.getString("remainingTime"),24,TEXT);
            timer(g,"Запас материалов",data.getString("supplyTime"),35,BRASS_TEXT);
        }
        int right=w-(max>0?13:6);
        for(int i=0;i<Math.min(rows.size(),VISIBLE_ROWS);i++){
            var row=rows.getCompound(scroll+i);
            var stack=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(row.getString("item"))).getDefaultInstance();
            int top=ROW_TOP+ROW_HEIGHT*i,need=row.getInt("need"),used=row.getInt("used"),stock=Math.min(need-used,row.getInt("stock"));
            boolean hover=mx>=5 && mx<right && my>=top && my<top+ROW_HEIGHT;
            rounded(g,4,top,right-2,ROW_HEIGHT-1,3,hover?CommunityPalette.RAISED:DEEP);
            g.renderItem(stack,7,top+4);
            String name=(row.contains("label")?Component.translatable(row.getString("label")):stack.getHoverName()).getString();
            label(g,name,26,top+3,right-28,TEXT);
            if(mixed){
                label(g,"1 шт. = "+row.getInt("weight")+" оч.",26,top+14,right-58,GREEN);
                String amount="×"+row.getInt("items");
                if(row.getInt("items")>0)g.drawString(font,amount,right-font.width(amount)-2,top+14,BRASS_TEXT,false);
            }else{
                bar(g,26,top+12,right-28,used,stock,need);
                label(g,"Не хватает: "+(need-used-stock),26,top+16,right-28,MUTED);
                if(delivery && rows.size()==1){
                    timer(g,"Требуется",""+need,77,TEXT);
                    timer(g,"Сдано",""+used,92,GREEN);
                    timer(g,"В шкафу",""+row.getInt("stock"),107,BRASS_TEXT);
                }
            }
        }
        if(max>0){
            int tx=w-8,ty=thumbTop(max);
            g.fill(tx,trackTop(),tx+4,trackTop()+trackHeight(),DEEP);
            g.fill(tx,ty,tx+4,ty+thumbHeight(max),BRASS_TEXT);
        }
    }
    @Override protected void renderTooltip(GuiGraphics g,int mouseX,int mouseY){
        super.renderTooltip(g,mouseX,mouseY);
        var rows=panel().getList("rows",10);
        int max=maxScroll();
        double x=(mouseX-panelX())/scale(),y=localY(mouseY)-trackTop();
        if(panelWidth()<12 || x<4 || x>=PANEL_WIDTH-(max>0?11:4) || y<0 || y>=trackHeight())return;
        int index=Math.clamp(scroll,0,max)+(int)y/ROW_HEIGHT;
        if(index>=rows.size())return;
        var row=rows.getCompound(index);
        var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(row.getString("item")));
        int used=row.getInt("used"), stock=row.getInt("stock");
        if(row.getInt("weight")>0){
            int unit=row.getInt("weight");
            g.renderComponentTooltip(font,java.util.List.of(item.getDescription(),
                    Component.literal("Общий зачёт: "+used+" / "+row.getInt("need")),
                    Component.literal("За предмет: "+unit+" · доступно: "+row.getInt("items")),
                    Component.literal("Все виды идут в один зачёт."),
                    Component.literal("Можно сдать один вид или смешать несколько.")),mouseX,mouseY);
            return;
        }
        g.renderComponentTooltip(font,java.util.List.of(row.contains("label")?Component.translatable(row.getString("label")):item.getDescription(),
                Component.literal("Использовано: "+used),
                Component.literal("В шкафу: "+stock),
                Component.literal("Нужно принести: "+Math.max(0,row.getInt("need")-used-stock))),mouseX,mouseY);
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){
        int max=maxScroll();
        if(max>0 && x>=panelX() && x<panelX()+panelWidth() && y>=topPos && localY(y)<PANEL_HEIGHT){
            scroll=Math.clamp(scroll-(int)Math.signum(dy),0,max);return true;
        }
        return super.mouseScrolled(x,y,dx,dy);
    }
    private void dragThumb(double y,int max){
        double position=(y-dragOffset-trackTop())/(trackHeight()-thumbHeight(max));
        scroll=(int)Math.round(Math.clamp(position,0,1)*max);
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        var programs=cabinet.research.getList("programs",10);
        double px=(x-panelX())/scale(),py=localY(y);
        if(cabinet.research.isEmpty() || panelWidth()<12 || px<0 || px>=PANEL_WIDTH || py<0)
            return super.mouseClicked(x,y,button);
        var data=panel();
        double offset=py-CONTROLS_TOP;
        if(offset>=(data.contains("button")?74:22))return super.mouseClicked(x,y,button);
        if(button!=0)return true;
        if(offset>=0){
            if(offset<22 && (px<22 || px>=PANEL_WIDTH-22)){
                int first=cabinet.research.contains("title")?0:1;
                int count=programs.size()+1-first;
                if(count>1){
                    page=first+Math.floorMod(page-first+(px<22?-1:1),count);
                    scroll=0;dragOffset=-1;
                }
            }else if(data.contains("button") && minecraft.gameMode!=null){
                boolean manual=offset>=26 && offset<48 && data.getBoolean("valid");
                boolean auto=offset>=52 && offset<74 && data.getBoolean("admin");
                if(manual || auto)minecraft.gameMode.handleInventoryButtonClick(cabinet.containerId,data.getInt("button")+(auto?1:0));
            }
            return true;
        }
        int max=maxScroll();
        if(max>0 && px>=PANEL_WIDTH-11 && py>=trackTop() && py<trackTop()+trackHeight()){
            int thumb=thumbTop(max);
            dragOffset=py>=thumb && py<thumb+thumbHeight(max)?(int)(py-thumb):thumbHeight(max)/2;
            dragThumb(py,max);
        }
        return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(button==0 && dragOffset>=0){
            int max=maxScroll();
            if(max>0)dragThumb(localY(y),max);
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
