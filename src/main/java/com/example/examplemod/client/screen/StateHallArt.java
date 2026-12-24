package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.map.DispatchMotion;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** Pixel scenery for the state hall. Keep the left part clear for variable-length names. */
final class StateHallArt {
    private StateHallArt() {}

    static int tint(int rgb,float k) { return DispatchMotion.tint(INSET, 0xff000000|rgb,k); }

    static void panorama(GuiGraphics g,AllianceLayout.Rect r,int rgb) {
        int right=r.right()-3, ground=r.bottom()-4, left=right-149;
        rounded(g,r.x(),r.y(),r.width(),r.height(),6,tint(rgb,.17f));
        int sky=tint(rgb,.34f);
        for(int i=0;i<16;i++)
            g.fill(left-48+i*3,r.y()+3,left-45+i*3,ground,DispatchMotion.tint(tint(rgb,.17f),sky,i/16f));
        g.fill(left,r.y()+3,right,ground,sky);
        // Setting sun over two ridges and the walled town.
        for(int i=-10;i<=10;i++){
            int w=(int)Math.sqrt(110-i*i);
            g.fill(right-38-w,ground-43+i,right-37+w,ground-42+i,0xffedb96e);
        }
        for(int i=0;i<75;i++){
            int x=left+2*i;
            int h=Math.min(i,13+(int)(9*Math.sin(i*.27)+4*Math.cos(i*.47))+9);
            g.fill(x,ground-h,Math.min(x+2,right),ground,tint(rgb,.49f));
            int near=Math.min(i,12+(int)(6*Math.cos(i*.19)));
            g.fill(x,ground-near,Math.min(x+2,right),ground,tint(rgb,.26f));
        }
        int dark=0xff201d1b;
        for(int i=0;i<12;i++){
            int x=left+16+i*11;
            int y=ground-7-(i*17%11 + i*7%8);
            g.fill(x,y,x+10,ground,dark);
            for(int j=0;j<4;j++)g.fill(x+j,y-j,x+10-j,y-j+1,dark);
            g.fill(x+3,y+3,x+5,y+5,i%3==0?ACCENT:0xff916647);
        }
        for(int i=-1;i<=1;i++){
            int x=right-87+18*i,y=ground-(i==0?40:29);
            g.fill(x,y,x+14,ground,dark);
            g.fill(x-2,y-2,x+16,y+2,dark);
            for(int j=0;j<4;j++)g.fill(x-2+5*j,y-5,x+1+5*j,y-2,dark);
            for(int j=0;j<2;j++)g.fill(x+3+6*j,y+6,x+5+6*j,y+11,0xffe6b56f);
            if(i==0){
                g.fill(x+6,y-23,x+7,y-1,0xffeed2a2);
                double phase=CommunityFx.reduced ? 0 : (net.minecraft.Util.getMillis()%2200)*Math.PI/1100;
                for(int j=0;j<19;j++){
                    int top=y-22+(int)Math.round(1.4*Math.sin(j*.35-phase));
                    g.fill(x+7+j,top,x+8+j,top+9,0xff000000|rgb);
                    g.fill(x+7+j,top,x+8+j,top+1,0xffffd795);
                }
            }
        }
        g.fill(left+10,ground-2,right,ground,dark);
    }

    /** One pixel tile per real plot around the pylon. The centre always marks the seat. */
    static void district(GuiGraphics g,int x,int y,CompoundTag city,int rgb,boolean hover){
        rounded(g,x,y,40,32,3,INSET);
        long town=city.getLong("TownMask"), land=city.getLong("LandMask");
        for(int i=0;i<63;i++){
            int px=x+2+i%9*4,py=y+2+i/9*4;
            int ink=(town & 1L<<i)!=0 ? (0xff000000|rgb)
                    : (land & 1L<<i)!=0 ? tint(rgb,.56f) : 0xff37332b;
            g.fill(px,py,px+3,py+3,ink);
        }
        g.renderOutline(x+16,y+12,7,7,hover?ACCENT:TEXT);
    }
}
