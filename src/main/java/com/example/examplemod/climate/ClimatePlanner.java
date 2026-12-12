package com.example.examplemod.climate;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.screen.PolishedWorldMapScreen;
import com.example.examplemod.client.screen.AtlasFormStyle;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.map.DispatchPalette;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

public final class ClimatePlanner extends Screen {
    private final PolishedWorldMapScreen atlas;
    private final CityMapPanel map;
    private final BlockPos pylon;
    private CompoundTag state=new CompoundTag();
    private final Map<CityPlot,ResourceLocation> draft=new LinkedHashMap<>();
    private final Map<CityPlot,String> claims=new LinkedHashMap<>();
    private List<String> options=List.of();
    private String selected="";
    private EditBox search;
    private int scroll, split;
    private double thumbGrab = -1;
    private static final int BAR_WIDTH = 10;
    private int refreshTicks;

    private static String timeLabel(long ticks) {
        long seconds = (ticks + 19) / 20;
        if (seconds < 60) return seconds + " с";
        return seconds / 60 + " мин" + (seconds % 60 == 0 ? "" : " " + seconds % 60 + " с");
    }
    private Button start,cancel;
    private static final int LIST_TOP = 56;
    private static final int ROW = 15;
    public ClimatePlanner(PolishedWorldMapScreen atlas, CityMapPanel map, BlockPos pylon) {
        super(Component.literal("Климатическая станция"));
        this.atlas = atlas;
        this.map = map;
        this.pylon = pylon;
    }

    private void request(ClimateNetwork.Action action) {
        PacketDistributor.sendToServer(new ClimateNetwork.Request(pylon, action,
                action == ClimateNetwork.Action.START ? Map.copyOf(draft) : Map.of()));
    }

    @Override protected void init() {
        thumbGrab = -1;
        split = width - Math.clamp(width * 2 / 5, 148, 218);
        int x = split + 5, w = width - x - 5, half = (w - 2) / 2;
        String query = search == null ? "" : search.getValue();
        search = addRenderableWidget(AtlasFormStyle.field(font, x, 35, w, 17, Component.literal("Поиск биома")));
        search.setHint(Component.literal("Поиск биома"));
        search.setValue(query);
        search.setResponder(v -> {scroll = 0; filter();});
        start = addRenderableWidget(AtlasFormStyle.button(x, height-22, half, 18, Component.literal("Запустить"),
                () -> request(ClimateNetwork.Action.START), false, true));
        cancel = addRenderableWidget(AtlasFormStyle.button(x, height-22, half, 18, Component.literal("Отменить план"),
                () -> request(ClimateNetwork.Action.CANCEL), false, false));
        addRenderableWidget(AtlasFormStyle.button(x+half+2, height-22, w-half-2, 18,
                Component.literal("К карте"), this::onClose, false, false));
        buttons();
        request(ClimateNetwork.Action.VIEW);
    }

    private void filter() {
        String query = search.getValue().strip().toLowerCase(Locale.ROOT);
        options = state.getCompound("options").getAllKeys().stream()
                .filter(k -> k.contains(query) || name(k).toLowerCase(Locale.ROOT).contains(query))
                .sorted(Comparator.comparing(ClimatePlanner::name, String.CASE_INSENSITIVE_ORDER).thenComparing(k -> k)).toList();
        scroll = Math.clamp(scroll, 0, Math.max(0, options.size()-rows()));
        if (!hasScrollbar()) thumbGrab = -1;
        if (!options.contains(selected)) selected = options.isEmpty() ? "" : options.getFirst();
    }
    private static String name(String id){
        var key=ResourceLocation.tryParse(id);
        if(key==null)return id;
        String translation=key.toLanguageKey("biome");
        return net.minecraft.client.resources.language.I18n.exists(translation)?net.minecraft.client.resources.language.I18n.get(translation):id;
    }
    static void receive(ClimateNetwork.Snapshot snapshot){
        if (!(Minecraft.getInstance().screen instanceof PolishedWorldMapScreen atlas)
                || !(atlas.activeAtlasTool() instanceof ClimatePlanner ui) || !ui.pylon.equals(snapshot.pylon())) return;
        if(ui.state.getLong("remaining")>0 || snapshot.data().getLong("remaining")>0)ui.draft.clear();
        ui.state=snapshot.data();ui.claims.clear();
        var list=ui.state.getList("plots",Tag.TAG_COMPOUND);
        for(int i=0;i<list.size();i++){
            var t=list.getCompound(i);var p=new CityPlot(ClimateLedger.WORLD,t.getInt("x"),t.getInt("z"));
            ui.claims.put(p,t.getString("current"));
            if(t.contains("target"))ui.draft.put(p,ResourceLocation.parse(t.getString("target")));
        }
        ui.draft.keySet().retainAll(ui.claims.keySet());
        ui.filter();ui.buttons();
    }
    private void buttons(){
        boolean owner=state.getBoolean("owner"), busy=state.getLong("remaining")>0;
        start.active=owner&&!busy&&!draft.isEmpty() && state.getInt("tier")>0;
        cancel.active=owner&&busy;
        start.visible=!busy;
        cancel.visible=busy;
    }
    private int rows() { return Math.max(0, (height-85-LIST_TOP)/ROW); }
    private boolean hasScrollbar() { return rows() > 0 && options.size() > rows(); }
    private int barLeft() { return width - 5 - BAR_WIDTH; }
    private int listRight() { return hasScrollbar() ? barLeft() - 2 : width - 5; }
    private int trackHeight() { return rows() * ROW; }
    private int thumbHeight() {
        return Math.max(12, trackHeight() * rows() / options.size());
    }
    private int thumbTravel() { return trackHeight() - thumbHeight(); }
    private int thumbTop() {
        return LIST_TOP + (int)Math.round((double)thumbTravel() * scroll / (options.size()-rows()));
    }
    private boolean canvas(double x,double y) { return x>=3 && x<split-3 && y>=3 && y<height-3; }

    private CityPlot plotAt(double x, double y) {
        return CityPlot.at(map.dimensionId(), (int)Math.floor(map.screenToWorldX(x)), (int)Math.floor(map.screenToWorldZ(y)));
    }

    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        g.fill(0,0,width,height,DispatchPalette.INSET);
        map.setChromeAvoidRight(split);
        map.setProjectFocus(false,false);
        map.setPrecisionInput(true);
        map.setVisualOverlay(null);
        map.render(g,3,3,split-6,height-6,-10000,-10000);
        CityPlot hover=canvas(mx,my)?plotAt(mx,my):null;
        g.enableScissor(3,3,split-3,height-3);
        for (CityPlot plot : claims.keySet()) {
            int left=map.worldToScreenX(plot.minX()), top=map.worldToScreenY(plot.minZ());
            int right=map.worldToScreenX(plot.maxX()+1), bottom=map.worldToScreenY(plot.maxZ()+1);
            if (right<=3 || bottom<=3 || left>=split-3 || top>=height-3) continue;
            var target=draft.get(plot);
            int color=target==null?DispatchPalette.ACCENT:biomeColor(target.toString());
            g.fill(left,top,right,bottom,(color & 0xffffff) | (target==null?0x18000000:0x66000000));
            g.renderOutline(left,top,right-left,bottom-top,plot.equals(hover)?-1:color);
        }
        g.disableScissor();
        int x=split+5,w=width-x-5;
        g.fill(split,1,width-1,height-1,DispatchPalette.SURFACE);
        g.renderOutline(split,1,width-split-1,height-2,DispatchPalette.EDGE);
        g.drawString(font,title,x,6,DispatchPalette.ACCENT,false);
        String origin=state.getString("origin");
        line(g,origin.isEmpty()?"Исходный биом · —":"Тир "+state.getInt("tier")+" · "+name(origin),21,DispatchPalette.MUTED);
        int right = listRight();
        for(int i=0;i<rows() && i+scroll<options.size();i++){
            String id=options.get(scroll+i);
            int y=LIST_TOP+i*ROW;
            boolean over=mx>=x && mx<right && my>=y && my<y+ROW;
            if(id.equals(selected) || over)g.fill(x,y,right,y+ROW-1,DispatchPalette.RAISED);
            if(id.equals(selected))g.renderOutline(x,y,right-x,ROW-1,DispatchPalette.ACCENT);
            g.fill(x+4,y+4,x+10,y+10,biomeColor(id));
            g.drawString(font,font.plainSubstrByWidth(name(id),right-x-18),x+14,y+3,DispatchPalette.TEXT,false);
        }
        if (hasScrollbar()) {
            int left = barLeft(), top = thumbTop(), bottom = top + thumbHeight();
            boolean hot = mx >= left && mx < left+BAR_WIDTH && my >= top && my < bottom;
            g.fill(left, LIST_TOP, left+BAR_WIDTH, LIST_TOP+trackHeight(), DispatchPalette.INSET);
            g.renderOutline(left, LIST_TOP, BAR_WIDTH, trackHeight(), DispatchPalette.EDGE);
            g.fill(left+1, top, left+BAR_WIDTH-1, bottom, hot || thumbGrab >= 0 ? DispatchPalette.SELECTED : DispatchPalette.ACCENT);
            g.hLine(left+3, left+BAR_WIDTH-4, (top+bottom)/2, DispatchPalette.RAISED);
        }
        if(options.isEmpty())line(g,"Нет доступных биомов",LIST_TOP+3,DispatchPalette.MUTED);
        int distance=0;long weight=0;
        for(var id:draft.values()){
            int[] cost=state.getCompound("options").getIntArray(id.toString());
            if(cost.length==2){distance=Math.max(distance,cost[0]);weight+=cost[1];}
        }
        long remaining=state.getLong("remaining");
        int limit = state.contains("maxSeconds") ? state.getInt("maxSeconds") : ClimateRules.DEFAULT_MAX_SECONDS;
        String quote = remaining > 0 ? "Осталось " + timeLabel(remaining)
                : weight > 0 ? draft.size() + " уч. · " + timeLabel(ClimateRules.durationTicks(weight, limit))
                : "Выберите биом и отметьте участки";
        int y=height-80;
        g.hLine(x,x+w-1,y,DispatchPalette.EDGE);
        g.drawWordWrap(font,Component.literal(quote),x,y+4,w,DispatchPalette.TEXT);
        if(remaining==0 && weight>0)line(g,"500–600 В · "+ClimateRules.currentAmps(distance)+" А",y+15,DispatchPalette.MUTED);
        String note=state.getString("message");
        if(note.isEmpty()) note="ЛКМ — назначить или снять · ПКМ — сдвиг · колесо — масштаб";
        g.drawWordWrap(font,Component.literal(note),x,height-56,w,DispatchPalette.MUTED);
        super.render(g,mx,my,delta);
        if(hover!=null && claims.containsKey(hover)){
            String current=claims.get(hover);
            var target=draft.get(hover);
            var lines=new ArrayList<Component>();
            lines.add(Component.literal("Участок "+hover.plotX()+", "+hover.plotZ()));
            lines.add(Component.literal(current.isEmpty()?"Исходный биом":name(current)));
            if(target!=null)lines.add(Component.literal("В плане · "+name(target.toString())));
            g.renderComponentTooltip(font,lines,mx,my);
        }
    }

    private static int biomeColor(String id) {
        return 0xff000000 | net.minecraft.util.Mth.hsvToRgb(Math.floorMod(id.hashCode(),360)/360f,.44f,.83f);
    }

    private void line(GuiGraphics g,String text,int y,int color) {
        g.drawString(font,font.plainSubstrByWidth(text,width-split-10),split+5,y,color,false);
    }

    @Override public boolean mouseClicked(double x,double y,int button){
        if(super.mouseClicked(x,y,button))return true;
        if(button!=0)return false;
        search.setFocused(false);
        if (hasScrollbar() && x >= barLeft() && x < width-5 && y >= LIST_TOP && y < LIST_TOP+trackHeight()) {
            int top = thumbTop();
            if (y >= top && y < top+thumbHeight()) thumbGrab = y-top;
            else scroll = Math.clamp(scroll + (y < top ? -rows() : rows()), 0, options.size()-rows());
            return true;
        }
        if(x>=split+5 && x<listRight() && y>=LIST_TOP && y<LIST_TOP+ROW*rows()){
            int index=scroll+(int)(y-LIST_TOP)/ROW;
            if(index<options.size())selected=options.get(index);
            return true;
        }
        if(canvas(x,y) && !selected.isEmpty() && state.getLong("remaining")==0){
            var plot=plotAt(x,y);
            if(claims.containsKey(plot)){
                var id=ResourceLocation.parse(selected);
                if(id.equals(draft.get(plot)))draft.remove(plot);else draft.put(plot,id);
                buttons();
            }
            return true;
        }
        return false;
    }

    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if (button == 0 && thumbGrab >= 0 && hasScrollbar()) {
            double fraction = Math.clamp((y-LIST_TOP-thumbGrab)/thumbTravel(), 0.0, 1.0);
            scroll = (int)Math.round(fraction * (options.size()-rows()));
            return true;
        }
        if((button==1 || button==2) && canvas(x,y)){
            map.restoreView(map.centerX()-dx/map.zoom(),map.centerZ()-dy/map.zoom(),map.zoom());
            return true;
        }
        return super.mouseDragged(x,y,button,dx,dy);
    }

    @Override public boolean mouseReleased(double x,double y,int button) {
        if (button == 0 && thumbGrab >= 0) {
            thumbGrab = -1;
            return true;
        }
        return super.mouseReleased(x,y,button);
    }

    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){
        if(canvas(x,y))return map.mouseScrolled(x,y,dy);
        if(x>=split+5 && x<width-5 && y>=LIST_TOP && y<LIST_TOP+ROW*rows()){
            scroll=Math.clamp(scroll-(int)Math.signum(dy)*3,0,Math.max(0,options.size()-rows()));
            return true;
        }
        return super.mouseScrolled(x,y,dx,dy);
    }
    @Override public void removed(){map.setPrecisionInput(false);}
    @Override public void onClose(){atlas.closeAtlasTool();}
    public boolean isPauseScreen(){return false;}
    public void tick(){
        super.tick();
        if(state.getLong("remaining")>0 && ++refreshTicks>=100){
            refreshTicks=0;
            request(ClimateNetwork.Action.VIEW);
        }
    }
}
