package com.example.examplemod.client.logistics;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.example.examplemod.client.logistics.LogisticsSkin.*;

/** Time axis uses observed server timestamps. Pauses leave a gap instead of invented ticks. */
final class MarketChart {
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Europe/Minsk"));
    private final long[][] points;
    private final String[] stamps;
    private final int first;
    private final long min,max;
    private final boolean bid,ask;

    MarketChart(CompoundTag row,boolean volume) {
        first=volume?3:1;
        String direction=row.getString("Direction");
        bid=volume||!direction.equals("IMPORT");
        ask=volume||!direction.equals("EXPORT");
        var data=row.getList("History",Tag.TAG_LONG_ARRAY);
        points=data.stream().map(t->((LongArrayTag)t).getAsLongArray()).filter(a->a.length==5).toArray(long[][]::new);
        stamps=new String[points.length];
        long low=Long.MAX_VALUE,high=0;
        for(int i=0;i<points.length;i++){
            long[] p=points[i];
            stamps[i]=CLOCK.format(Instant.ofEpochMilli(p[0]));
            if(bid){low=Math.min(low,p[first]);high=Math.max(high,p[first]);}
            if(ask){low=Math.min(low,p[first+1]);high=Math.max(high,p[first+1]);}
        }
        min=volume||points.length==0?0:low;
        max=high;
    }

    private int px(int index,int x,int w) {
        long start=points[0][0],span=points[points.length-1][0]-start;
        return span<=0?x+w/2:x+(int)Math.round((points[index][0]-start)*(double)w/span);
    }
    private int py(long value,int y,int h){
        return max==min?y+h/2:y+h-(int)Math.round((value-min)*(double)h/(max-min));
    }
    static Component label(String key,Object... values){return Component.translatable("ccec.center.exchange."+key,values);}
    private String reading(long[] p,boolean left){
        return label(first==1?(left?"bid":"ask"):(left?"demand":"supply"),p[first+(left?0:1)]).getString();
    }

    private void trace(GuiGraphics g,int col,int x,int y,int w,int h,int color) {
        int ax=0,ay=0;
        for(int i=0;i<points.length;i++) {
            int bx=px(i,x,w),by=py(points[i][col],y,h);
            if(i>0&&points[i][0]-points[i-1][0]<=180_000){
                int previous=ay;
                for(int k=1;k<=Math.max(1,bx-ax);k++){
                    int next=ay+Math.round((float)(by-ay)*k/Math.max(1,bx-ax));
                    int ix=Math.min(ax+k,bx);
                    g.fill(ix,Math.min(previous,next),ix+1,Math.max(previous,next)+2,color);
                    if(col==first)g.fill(ix,next+2,ix+1,y+h+2,(color&0xffffff)|0x18000000);
                    previous=next;
                }
            }
            if(points.length<=12||i==points.length-1||i==0||points[i][0]-points[i-1][0]>180_000)
                g.fill(bx-1,by-1,bx+2,by+3,color);
            ax=bx;ay=by;
        }
    }

    Component render(GuiGraphics g,Font font,int x,int y,int w,int h,int mx,int my,boolean enabled) {
        if(points.length==0){
            g.drawWordWrap(font,label(enabled?"collecting":"idle"),x+5,y+6,w-10,MUTED);
            return null;
        }
        int colW=bid&&ask?w/2:w;
        var last=points[points.length-1];
        if(bid)g.drawString(font,fit(reading(last,true),colW-3),x,y,TEAL,false);
        if(ask)g.drawString(font,fit(reading(last,false),colW),x+(bid?colW:0),y,BRASS,false);
        int gutter=Math.min(w/4,Math.max(16,font.width(Long.toString(max))+6));
        int left=x+gutter,top=y+21,pw=w-gutter-4,ph=Math.max(9,h-42);
        g.fill(left-2,top-5,left+pw+3,top+ph+6,0xff211f1a);
        for(int j=0;j<=4;j++){
            int gy=top+ph*j/4;
            g.fill(left-2,gy,left+pw+3,gy+1,0x24fbe5be);
        }
        g.drawString(font,fit(Long.toString(max),gutter-2),x,max==min?top+ph/2-3:top-3,MUTED,false);
        if(max!=min)g.drawString(font,fit(Long.toString(min),gutter-2),x,top+ph-3,MUTED,false);
        if(bid)trace(g,first,left,top,pw,ph,TEAL);
        if(ask)trace(g,first+1,left,top,pw,ph,BRASS);
        if(points.length>1)g.drawString(font,stamps[0],left,top+ph+11,MUTED,false);
        var end=stamps[points.length-1]+" UTC+3";
        g.drawString(font,end,x+w-font.width(end),top+ph+11,MUTED,false);
        if(mx<x||mx>x+w||my<y||my>y+h)return null;
        int closest=0;
        for(int i=1;i<points.length;i++)
            if(Math.abs(px(i,left,pw)-mx)<Math.abs(px(closest,left,pw)-mx))closest=i;
        var sample=points[closest];
        int cursor=px(closest,left,pw);
        g.fill(cursor,top-4,cursor+1,top+ph+5,0xaaf7e7cb);
        return Component.literal(stamps[closest]+" UTC+3"+(bid?"\n"+reading(sample,true):"")+(ask?"\n"+reading(sample,false):""));
    }
}
