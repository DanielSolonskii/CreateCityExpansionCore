package com.example.examplemod.personnel;

import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** The gap next to the anchor belongs to the popup so that the pointer can reach its rows. */
final class StaffWearMenu {
    private static final int ROW=15, PAD=2, GAP=5, EYE=16;
    private List<StaffScene.Worn> rows=List.of();
    private int left,top,width,visible,first,anchorX,anchorY;

    void close(){rows=List.of();first=0;}
    boolean open(){return !rows.isEmpty();}
    boolean contains(double x,double y){
        return open() && x>=left && x<left+width && y>=top && y<top+2*PAD+visible*ROW;
    }
    boolean holds(double x,double y){
        if((int)x==anchorX && (int)y!=anchorY)return false;
        return open() && x>=Math.min(anchorX,left) && x<=Math.max(anchorX,left+width-1)
                && y>=top && y<top+2*PAD+visible*ROW;
    }
    StaffScene.Worn row(double x,double y){
        if(!contains(x,y) || y<top+PAD || y>=top+PAD+visible*ROW)return null;
        return rows.get(first+(int)((y-top-PAD)/ROW));
    }
    boolean eyeAt(double x,double y){return row(x,y)!=null && x>=left+width-PAD-EYE;}
    private String label(StaffScene.Worn item){return PersonnelScreen.wearName(item.pack())+" · "+PersonnelScreen.slotLabel(item.slot());}
    void layout(List<StaffScene.Worn> items,String active,int x,int y,int screenWidth,int screenHeight,Font font){
        if(open() && x==anchorX && y==anchorY){
            var order=new HashMap<String,Integer>();
            for(int i=0;i<rows.size();i++)order.put(rows.get(i).fitKey(),i);
            items.sort(Comparator.comparingInt(item->order.getOrDefault(item.fitKey(),Integer.MAX_VALUE)));
        }
        rows=items;
        if(rows.isEmpty()){close();return;}
        anchorX=x;anchorY=y;
        int desired=rows.stream().mapToInt(item->font.width(label(item))).max().orElse(0)+14+EYE;
        int room=Math.max(x-GAP,screenWidth-x-GAP);
        width=Math.min(desired,Math.max(1,room));
        left=x+GAP+width<=screenWidth?x+GAP:x-GAP-width;
        visible=Math.min(rows.size(),Math.max(1,(screenHeight-2*PAD)/ROW));
        top=Math.clamp(y-ROW/2-PAD,0,Math.max(0,screenHeight-visible*ROW-2*PAD));
        first=Math.clamp(first,0,rows.size()-visible);
        for(int i=0;i<rows.size();i++)if(rows.get(i).fitKey().equals(active)){
            first=Math.clamp(first,Math.max(0,i-visible+1),i);break;
        }
    }
    void draw(GuiGraphics g,Font font,String active,String selected,Set<String> hidden,int mx,int my){
        if(!open())return;
        g.pose().pushPose();g.pose().translate(0,0,500);
        int bottom=top+2*PAD+visible*ROW;
        LogisticsCommunityChrome.panel(g,left,top,width,bottom-top,LogisticsCommunityChrome.SIDEBAR);
        for(int i=0;i<visible;i++){
            var item=rows.get(first+i);
            int y=top+PAD+i*ROW,color=LogisticsCommunityChrome.TEXT;
            if(item.fitKey().equals(active)){
                color=item.fitKey().equals(selected)?StaffWearOutline.SELECTED:StaffWearOutline.HOVER;
                g.fill(left+PAD,y,left+width-PAD,y+ROW,LogisticsCommunityChrome.RAISED);
                g.fill(left+PAD,y,left+PAD+2,y+ROW,color);
            }
            boolean off=hidden.contains(item.pack());
            int cx=left+width-PAD-EYE/2, cy=y+ROW/2;
            if(eyeAt(mx,my) && my>=y && my<y+ROW)g.fill(cx-EYE/2,y,cx+EYE/2,y+ROW,LogisticsCommunityChrome.EDGE);
            int ink=off?LogisticsCommunityChrome.MUTED:LogisticsCommunityChrome.TEXT;
            for(int dx=-5;dx<=5;dx++){
                int dy=(6-Math.abs(dx))/2;
                g.fill(cx+dx,cy-dy,cx+dx+1,cy-dy+1,ink);
                g.fill(cx+dx,cy+dy,cx+dx+1,cy+dy+1,ink);
            }
            if(off){
                for(int dx=-4;dx<=4;dx++)g.fill(cx+dx,cy-dx,cx+dx+1,cy-dx+1,ink);
                color=ink;
            }else g.fill(cx-1,cy-1,cx+2,cy+2,ink);
            g.drawString(font,font.plainSubstrByWidth(label(item),Math.max(0,width-12-EYE)),left+7,y+3,color,false);
        }
        g.pose().popPose();
    }
}
