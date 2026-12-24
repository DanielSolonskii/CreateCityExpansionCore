package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import net.minecraft.client.gui.GuiGraphics;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** Small pixel art marks. Each vote also has a text label in the roll call. */
final class CouncilArt {
    static final int YES=0xff99dbaf, NO=0xffff9a87;

    private CouncilArt() {}

    static void tally(GuiGraphics g,int x,int y,int w,int total,int yes,int no,int needed,double progress){
        for(int i=0;i<total;i++){
            int left=x+i*w/total,right=x+(i+1)*w/total-1;
            g.fill(left,y,right,y+4,EDGE);
            if(i<yes || i>=total-no){
                int width=(int)Math.round((right-left)*progress);
                if(width>0)g.fill(left,y,left+width,y+4,i<yes?YES:NO);
            }
        }
        int mark=x+Math.min(w-2,w*needed/total);
        g.fill(mark-1,y-2,mark+1,y+6,ACCENT);
    }

    static void seal(GuiGraphics g,int x,int y,int vote,boolean live){
        int ink=vote==1?YES:vote==-1?NO:live?ACCENT:MUTED;
        if(vote==0){
            for(int i=0;i<3;i++){
                int lift=!live || CommunityFx.reduced ? 0
                        : (int)Math.round(1.7*Math.sin(net.minecraft.Util.getMillis()*.005-i));
                g.fill(x+1+4*i,y+6+lift,x+3+4*i,y+8+lift,ink);
            }
            return;
        }
        rounded(g,x,y,13,13,5,ink);
        for(int i=0;i<7;i++){
            int dy=vote==1?6-Math.abs(i-2):3+i;
            g.fill(x+3+i,y+dy+1,x+5+i,y+dy+3,INSET);
            if(vote<0)g.fill(x+3+i,y+10-i,x+5+i,y+12-i,INSET);
        }
    }

    static void parchment(GuiGraphics g,int x,int y,boolean over){
        // A rolled charter, wax seal and a quill which writes on hover.
        rounded(g,x,y+7,38,33,3,INSET);
        g.fill(x+3,y+6,x+35,y+36,0xffdba968);
        g.fill(x+5,y+7,x+35,y+33,0xffefd299);
        for(int i=0;i<4;i++)g.fill(x+9,y+13+4*i,x+(i==3?18:27),y+14+4*i,0xff92603a);
        for(int end:new int[]{4,33}){
            rounded(g,x,y+end,38,5,2,0xffbe884b);
            g.fill(x+2,y+end,x+36,y+end+2,0xffffdf93);
        }
        g.fill(x+23,y+32,x+31,y+41,0xff9b3d2c);
        rounded(g,x+20,y+26,14,12,5,0xffa7442e);
        rounded(g,x+22,y+27,10,9,4,0xffe26742);
        g.fill(x+25,y+29,x+29,y+33,0xffffbe72);
        int dx=over&&!CommunityFx.reduced?(int)(Math.sin(net.minecraft.Util.getMillis()*.015)*3):0;
        for(int i=0;i<23;i++){
            int fx=x+28+i+dx,fy=y+23-i;
            int width=i<5?0:Math.min(5,Math.min(i-4,23-i));
            if(i!=9 && i!=13)g.fill(fx-width,fy,fx+width+1,fy+2,0xffffefd3);
            g.fill(fx,fy+1,fx+width+1,fy+2,0xffb7ac93);
            g.fill(fx,fy,fx+1,fy+1,0xff82634a);
        }
    }
}
