package com.example.examplemod.client.screen;

import com.example.examplemod.city.*;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.network.CampaignNetwork.AtlasRequest;
import com.example.examplemod.network.CampaignNetwork.AtlasReply;
import java.lang.ref.WeakReference;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/** A read-only comparison of two signatories at one historical instant. */
public final class HistoricAtlas {
    static final int COPPER=0xffffa26e, JADE=0xff72dfb1, GOLD=0xffffdb87;
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM.yyyy  HH:mm").withZone(WarCampaign.TIME_ZONE);
    private static WeakReference<HistoricAtlas> pending=new WeakReference<>(null);
    private static long serial;
    private long token,timeout;
    private ResourceLocation dimension;
    private CityPlot filter;
    private boolean focus;
    boolean after=true,failed;
    WarHeritage.Frame frame;
    private final Map<CityPlot,Boolean> tiles=new HashMap<>();
    private Set<CityPlot> moved=Set.of();

    boolean open() { return dimension!=null; }
    boolean filtered() { return filter!=null; }
    boolean waiting() { return token!=0; }
    void close() {
        if(pending.get()==this) pending.clear();
        frame=null; dimension=null; filter=null; token=0; focus=failed=false; after=true;
        tiles.clear(); moved=Set.of();
    }
    void open(CityMapPanel map,CityPlot filter) {
        close();
        dimension=map.dimensionId(); this.filter=filter;
        request(0);
    }
    void request(int index) {
        if(!open() || waiting()) return;
        pending=new WeakReference<>(this);
        token=++serial;
        failed=false;
        timeout=Util.getMillis()+4000;
        PacketDistributor.sendToServer(new AtlasRequest(token,dimension,filter,index));
    }
    public static void accept(AtlasReply reply) {
        var target=pending.get();
        if(target==null || !target.waiting() || target.token!=reply.token()
                || !reply.dimension().equals(target.dimension)) return;
        pending.clear();
        target.show(reply.dimension(),reply.frame());
    }
    void show(ResourceLocation dim,WarHeritage.Frame value) {
        dimension=dim; frame=value; token=0; failed=false;
        tiles.clear(); moved=Set.of();
        if(value==null) return;
        for(var p:value.donor()) tiles.put(p,false);
        for(var p:value.recipient()) tiles.put(p,true);
        moved=Set.copyOf(value.moved());
        for(var p:moved) tiles.put(p,false);
        focus=true;
    }
    void prepare(CityMapPanel map) {
        if(!open()) return;
        if(!dimension.equals(map.dimensionId())) {close();return;}
        if(waiting() && Util.getMillis()>=timeout) {token=0;failed=true;}
        if(focus && frame!=null) {
            focus=false;
            var p=filter==null?frame.event().plot():filter;
            double size=Math.min(map.viewportRight()-map.viewportLeft(),map.viewportBottom()-map.viewportTop());
            map.restoreView(p.centerX(),p.centerZ(),Math.clamp(size/(CityPlot.PLOT_SIZE*11.0),.18,.85));
        }
    }
    void center() { focus=true; }
    String date() {return DATE.format(Instant.ofEpochMilli(frame.event().time()));}
    String name(UUID id) {
        var event=frame.event();
        String s=id.equals(event.from())?event.fromName():event.toName();
        return s.isBlank()?"#"+id.toString().substring(0,6):s;
    }
    Component status(CityPlot hovered) {
        if(frame==null) return PoliticalAtlas.tr(failed?"archive.retry":waiting()?"archive.loading":"archive.empty");
        if(hovered!=null) {
            var owner=frame.owner(hovered,after);
            if(owner!=null) return PoliticalAtlas.tr("archive.hover",name(owner),hovered.centerX(),hovered.centerZ());
        }
        return PoliticalAtlas.tr(frame.complete()?"archive.tip":"archive.partial");
    }
    private boolean recipient(CityPlot p) {
        return after && moved.contains(p) || Boolean.TRUE.equals(tiles.get(p));
    }
    private boolean edge(CityPlot p,boolean owner) {
        return !tiles.containsKey(p) || owner!=recipient(p);
    }
    void paint(GuiGraphics g,CityMapPanel map) {
        if(frame==null) return;
        int left=map.viewportLeft(),right=map.viewportRight(),top=map.viewportTop(),bottom=map.viewportBottom();
        g.fill(left,top,right,bottom,0x651e1913);
        for(var p:tiles.keySet()) {
            int x=map.worldToScreenX(p.minX()),z=map.worldToScreenY(p.minZ());
            int r=Math.max(x+1,map.worldToScreenX(p.maxX()+1)), b=Math.max(z+1,map.worldToScreenY(p.maxZ()+1));
            if(r<=left || x>=right || b<=top || z>=bottom) continue;
            boolean second=recipient(p),changed=moved.contains(p);
            int color=second?JADE:COPPER;
            g.fill(x,z,r,b,(color&0xffffff)|(changed?0xc0000000:0x66000000));
            if(r-x>=12) g.renderOutline(x,z,r-x,b-z,0x2418140f);
            if(edge(p.offset(-1,0),second))g.fill(x,z,x+1,b,color);
            if(edge(p.offset(1,0),second))g.fill(r-1,z,r,b,color);
            if(edge(p.offset(0,-1),second))g.fill(x,z,r,z+1,color);
            if(edge(p.offset(0,1),second))g.fill(x,b-1,r,b,color);
        }
        for(var p:moved) {
            int x=map.worldToScreenX(p.minX()),z=map.worldToScreenY(p.minZ());
            int w=Math.max(2,map.worldToScreenX(p.maxX()+1)-x),h=Math.max(2,map.worldToScreenY(p.maxZ()+1)-z);
            if(x+w<=left || x>=right || z+h<=top || z>=bottom) continue;
            g.renderOutline(x,z,w,h,GOLD);
            if(w>=10)g.renderOutline(x+2,z+2,w-4,h-4,0xff47321b);
            if(w>=20){
                int cx=x+w/2,cz=z+h/2;
                g.fill(cx-8,cz-8,cx+8,cz+8,0xde241f18);
                WarMotion.draw(g,WarMotion.Mark.FLAG,cx,cz);
            }
        }
    }
}
