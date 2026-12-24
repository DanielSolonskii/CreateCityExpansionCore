package com.example.examplemod.client.screen;

import com.example.examplemod.city.WarChronicle.Medal;
import com.example.examplemod.client.CommunityFx;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;

/** 21-pixel ribbons, hand cut insignia and a stamped brass rim. */
final class ChronicleArt {
    private ChronicleArt(){}
    private static final int[] SILK={0xffdb7149,0xff64bfa4,0xffe6bd64,0xffc65347,
            0xffc9c4aa,0xffcb804a,0xff8fc373,0xffcd6143};
    private static final int[][] EMBLEM={
            {65,34,20,8,20,42,65},{62,34,42,42,34,20,8},
            {16,32,127,33,17,1,62},{8,10,30,124,62,20,54},
            {62,28,8,8,8,28,62},{28,62,8,8,8,8,8},
            {8,28,62,73,73,73,62},{8,8,127,62,28,54,34}};
    static void draw(GuiGraphics g,Medal medal,int x,int y,boolean earned,float scale) {
        int gold=earned?0xffffc461:0xff827867,light=earned?0xffffedb6:0xffa89a81;
        int silk=earned?SILK[medal.ordinal()]:0xff584f46;
        int dark=earned?0xff532c16:0xff2b2621,shade=earned?0xffb16a32:0xff453e34;
        g.pose().pushPose();g.pose().translate(x,y,0);g.pose().scale(scale,scale,1);
        g.fill(-8,-12,8,-9,shade);
        g.fill(-7,-12,7,-11,light);
        for(int i=0;i<9;i++){
            int r=7-Math.max(0,i-3)/2;
            g.fill(-r,i-10,r+1,i-9,silk);
            g.fill(-r+1,i-10,-r+2,i-9,light);
            g.fill(r-1,i-10,r,i-9,light);
            g.fill(-1,i-10,2,i-9,0x443b1b15);
        }
        for(int i=-8;i<=8;i++) {
            int r=Math.min(8,12-Math.abs(i));
            g.fill(-r,i+4,r+1,i+5,shade);
            g.fill(1-r,i+3,r,i+4,i<-5?light:gold);
            if(Math.abs(i)<7)g.fill(2-r,i+3,r-1,i+4,dark);
            if(Math.abs(i)<6)g.fill(3-r,i+3,r-2,i+4,earned?0xff875124:0xff403931);
        }
        int[] ink=EMBLEM[medal.ordinal()];
        for(int row=0;row<7;row++)for(int col=0;col<7;col++)
            if((ink[row]&(64>>col))!=0)g.fill(col-3,row,col-2,row+1,light);
        if(earned && !CommunityFx.reduced && (Util.getMillis()+medal.ordinal()*517L)%4300<320){
            g.fill(3,-2,10,-1,light);g.fill(6,-5,7,2,light);
        }
        g.pose().popPose();
    }
}
