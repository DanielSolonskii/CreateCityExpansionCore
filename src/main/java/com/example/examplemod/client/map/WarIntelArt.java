package com.example.examplemod.client.map;

import com.example.examplemod.city.*;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;

/** Bounded cells only. No entity lookup, no individual blips. */
final class WarIntelArt {
    private static final int PAPER=0xffffdf93, INK=0xff221b15, OLD=0xffc7bca4, HOT=0xffff8c5c;
    private WarIntelArt(){}
    private static int axis(int center,int part,boolean outer) {
        return center+(part-1)*(outer?50:17);
    }
    static void fog(GuiGraphics g,int x,int y,int r,WarIntel info){
        if(r<17)return;
        for(int n=0;n<9;n++){
            int u=n%3,v=n/3;
            int l=x-r+u*2*r/3,t=y-r+v*2*r/3,right=x-r+(u+1)*2*r/3,bottom=y-r+(v+1)*2*r/3;
            boolean found=info.sector()==n;
            g.fill(l+1,t+1,right,bottom,found?info.age()<WarIntel.FRESH?0x56f49645:0x40cba372:0x69201e1b);
            if(found)g.renderOutline(l+1,t+1,right-l-1,bottom-t-1,info.age()<WarIntel.FRESH?PAPER:OLD);
            else if(r>=33){
                int step=Math.max(6,r/10);
                for(int yy=t+4;yy<bottom-1;yy+=step-1)for(int xx=l+3+Math.floorMod(yy,5);xx<right-1;xx+=step)
                    g.fill(xx,yy,xx+1,yy+1,0x44695840);
            }
        }
    }
    static void markers(GuiGraphics g,CityMapPanel map,CityPlot point,WarIntel i,boolean mini,boolean animate){
        if(i.empty())return;
        // On the overview keep just one symbol. At tactical scale use the centre of
        // each sector and separate only symbols that actually share a sector.
        boolean detail=map.zoom()*17>=(mini?8:14);
        int gap=mini?8:14;
        if(i.wall()>=0 && (detail || !i.seen() && i.cannon()<0)){
            boolean shared=i.wall()==i.sector() || i.wall()==i.cannon();
            mark(g,map,point,i.wall(),i.wallAge(),-1,1,mini,animate,shared?-gap:0);
        }
        if(i.cannon()>=0 && (detail || !i.seen()))
            mark(g,map,point,i.cannon(),i.cannonAge(),-1,2,mini,animate,i.cannon()==i.sector()?gap:0);
        if(i.seen())mark(g,map,point,i.sector(),i.age(),i.heading(),0,mini,animate,0);
    }
    private static void mark(GuiGraphics g,CityMapPanel map,CityPlot p,int sector,int age,int heading,int kind,
                             boolean mini,boolean animate,int offset) {
        int x=map.worldToScreenX(axis(p.centerX(),sector%3,sector>=9))+offset;
        int y=map.worldToScreenY(axis(p.centerZ(),sector%9/3,sector>=9));
        int ink=age>=WarIntel.FRESH?OLD:kind==0?HOT:PAPER;
        if(mini){
            g.fill(x-3,y-3,x+4,y+4,INK);
            if(kind==0)g.renderOutline(x-2,y-2,5,5,ink);
            else if(kind==1){
                g.fill(x-2,y,x+3,y+2,ink);
                for(int u=-2;u<=2;u+=2)g.fill(x+u,y-2,x+u+1,y,ink);
            }else for(int u=-2;u<=2;u++)g.fill(x+u,y-u-1,x+u+1,y-u+1,ink);
            return;
        }
        if(kind==0){
            int pulse=animate && age<WarIntel.FRESH?(int)((Util.getMillis()/270)%3):0;
            for(int j=-6;j<=6;j++){
                int r=6-Math.abs(j);
                g.fill(x-r,y+j,x+r+1,y+j+1,INK);
                if(r>=2)g.fill(x-r+2,y+j,x+r-1,y+j+1,ink);
            }
            if(age>=WarIntel.FRESH)g.fill(x-2,y-2,x+3,y+3,INK);
            else if(heading>=0){
                double a=heading*Math.PI/4;
                for(int j=6;j<14+pulse;j++){
                    int u=x+(int)Math.round(j*Math.sin(a)),v=y-(int)Math.round(j*Math.cos(a));
                    g.fill(u-1,v-1,u+2,v+2,INK);g.fill(u,v,u+1,v+1,PAPER);
                }
                for(int side:new int[]{-1,1})for(int d=0;d<5;d++){
                    int u=x+(int)Math.round((13+pulse-d)*Math.sin(a)+d*side*Math.cos(a));
                    int v=y+(int)Math.round(-(13+pulse-d)*Math.cos(a)+d*side*Math.sin(a));
                    g.fill(u,v,u+2,v+2,PAPER);
                }
            }else if(pulse>0)g.renderOutline(x-6-pulse,y-6-pulse,13+2*pulse,13+2*pulse,0x99ffce82);
        } else {
            g.fill(x-6,y-6,x+7,y+7,INK);
            if(kind==1){
                g.fill(x-4,y,x+5,y+4,ink);
                for(int j=-4;j<5;j+=3)g.fill(x+j,y-3,x+j+2,y,ink);
            }else{
                g.renderOutline(x-4,y,5,5,ink);
                for(int j=0;j<7;j++)g.fill(x-3+j,y+1-j,x+j,y+4-j,ink);
            }
        }
    }
}
