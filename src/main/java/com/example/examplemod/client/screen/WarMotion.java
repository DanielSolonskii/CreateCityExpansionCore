package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;

/** Small, pixel-aligned game glyphs. No timers, particles or input targets survive a frame. */
final class WarMotion {
    private static final int GOLD=0xffffc261, LIGHT=0xffffe8ac, BRASS=0xff985725, INK=0xff17140f;
    private static final int JADE=0xff78d3af, STEEL=0xffccd5cf, SHADE=0xff8a958e;
    enum Mark { SWORDS, SHIELD, COINS, FLAG, TIMER, MEDAL, TARGET, RESTORE, LOCK, UNLOCK, LINK, MOON }
    private WarMotion() {}
    private static float cycle(int period) {
        return CommunityFx.reduced ? .38f : Math.floorMod(Util.getMillis(),period)/(float)period;
    }

    /** Wind travels from the brass pole towards the free edge. */
    static void banner(GuiGraphics g,int x,int y,int color,boolean reverse) {
        int d=reverse?-1:1, pole=reverse?x+23:x;
        g.fill(pole,y,pole+2,y+26,BRASS);
        g.fill(pole,y,pole+1,y+25,LIGHT);
        g.fill(pole-1,y-2,pole+3,y+1,GOLD);
        double time=cycle(2600)*Math.PI*2;
        for(int i=1;i<=21;i++) {
            double wave=Math.sin(time-i*.33);
            int l=pole+1+d*i,t=y+2+(int)Math.round(wave*i*.106);
            int h=15-(i<15?0:Math.min(4,i-14));
            g.fill(l,t,l+1,t+h,color);
            g.fill(l,t,l+1,t+1,0x68fff4bf);
            g.fill(l,t+h-2,l+1,t+h,0x660d0c0b);
            if(i>=5 && i<=13) {
                int radius=4-Math.abs(9-i);
                g.fill(l,t+7-radius,l+1,t+8+radius,LIGHT);
                if (radius>=2) g.fill(l,t+9-radius,l+1,t+6+radius,color);
            }
            if (wave<-.15) g.fill(l,t,l+1,t+h,0x380d0c0b);
            if (wave>.65) g.fill(l,t,l+1,t+h,0x32fff2cc);
        }
    }

    static void draw(GuiGraphics g,Mark mark,int x,int y) {
        float t=cycle(2000);
        int bob=CommunityFx.reduced?0:(int)Math.round(Math.sin(t*6.283)*1.1);
        switch (mark) {
            case SWORDS -> {
                float phase=cycle(2200);
                int gap=CommunityFx.reduced?0:(int)Math.round(3*Math.pow(Math.sin(Math.PI*phase),4));
                for(int sign:new int[]{-1,1}) {
                    int cx=x+sign*gap;
                    for(int i=-7;i<=8;i++) {
                        int px=cx-sign*i,py=y-i;
                        g.fill(px-1,py,px+2,py+2,i< -3?BRASS:SHADE);
                        g.fill(px,py,px+1,py+1,i< -3?GOLD:0xfffff6dc);
                    }
                    for(int i=-3;i<=3;i++) {
                        int px=cx+sign*(4+i);
                        g.fill(px,y+4+i,px+2,y+6+i,GOLD);
                    }
                }
                if (!CommunityFx.reduced && phase<.29f) {
                    for(int i=0;i<6;i++) {
                        double a=i*1.047+.12;
                        int dx=(int)((4+phase*30)*Math.cos(a));
                        int dy=(int)((4+phase*30)*Math.sin(a)+phase*phase*24);
                        g.fill(x+dx,y+dy,x+dx+2,y+dy+2,phase<.12?LIGHT:GOLD);
                    }
                }
            }
            case SHIELD, RESTORE -> {
                for(int i=0;i<16;i++) {
                    int r=i<8?8:16-i;
                    g.fill(x-r,y-8+i,x+r,y-7+i,JADE);
                    if (i>1 && r>2) g.fill(x-r+2,y-8+i,x+r-2,y-7+i,0xff26493e);
                }
                if (mark==Mark.RESTORE) {
                    g.fill(x-4,y-2,x+4,y,JADE);g.fill(x-1,y-5,x+1,y+3,JADE);
                } else for(int i=-3;i<=5;i++) {
                    int px=x-1+i,py=y+1-Math.abs(i);
                    g.fill(px,py,px+2,py+2,LIGHT);
                }
                if(!CommunityFx.reduced && t<.4f) sparkle(g,x+6,y-7,1+(int)(2*Math.sin(t*7.85)));
            }
            case LOCK, UNLOCK -> {
                int dx=mark==Mark.UNLOCK?7:0;
                g.fill(x-5+dx,y-7,x+5+dx,y+1,LIGHT);
                g.fill(x-3+dx,y-5,x+3+dx,y,INK);
                g.fill(x-7,y-1,x+7,y+8,BRASS);
                g.fill(x-7,y-2,x+7,y+6,GOLD);
                if (!CommunityFx.reduced && t<.5f) {
                    int s=x-7+(int)(t*24);
                    g.fill(s,y-2,s+2,y+6,LIGHT);
                }
                g.fill(x-1,y,x+1,y+4,INK);
            }
            case LINK -> {
                for(int i=0;i<4;i++) {
                    int px=x-8+i*4;
                    g.fill(px,y+3-3*i,px+3,y+7,i<=t*5?GOLD:SHADE);
                }
                for(int i=-7;i<=7;i++)g.fill(x-i,y+i,x-i+2,y+i+2,0xffff8c65);
            }
            case MOON -> {
                for(int i=-7;i<=7;i++) {
                    int r=(int)Math.sqrt(55-i*i);
                    g.fill(x-r,y+i,x+r+1,y+i+1,LIGHT);
                    if(i<5) {
                        int cut=(int)Math.sqrt(46-(i+2)*(i+2));
                        int l=x+3-cut;
                        if(l<=x+r)g.fill(l,y+i,x+r+1,y+i+1,0xff292720);
                    }
                }
                sparkle(g,x+5,y-4,2+bob);
            }
            case COINS -> {
                for(int i=0;i<4;i++) {
                    int l=x-8+(i==0?0:3),top=y+5-4*i+(i==3?bob:0);
                    g.fill(l,top,l+13,top+4,BRASS);
                    g.fill(l+1,top,l+12,top+3,GOLD);
                    g.fill(l+3,top,l+6,top+3,LIGHT);
                }
                if (!CommunityFx.reduced && t<.45f) sparkle(g,x-7,y-5,2);
            }
            case FLAG -> {
                g.fill(x-7,y-8,x-5,y+9,GOLD);
                for (int i=0;i<13;i++) {
                    int top=y-8+(int)Math.round(Math.sin(t*6.28-i*.55)*i*.12);
                    g.fill(x-5+i,top,x-4+i,top+9,i<8?GOLD:BRASS);
                }
                g.fill(x-9,y+7,x,y+9,BRASS);
            }
            case TIMER -> {
                g.fill(x-7,y-8,x+7,y-6,GOLD);
                g.fill(x-7,y+6,x+7,y+8,GOLD);
                for(int i=-6;i<6;i++){
                    int r=Math.abs(i);
                    g.fill(x-r-1,y+i,x+r+1,y+i+1,STEEL);
                    g.fill(x-r,y+i,x+r,y+i+1,i<0 && -i<6*(1-t) || i>0 && i>=6*(1-t)?GOLD:INK);
                }
                g.fill(x-1,y,x+1,y+4,GOLD);
            }
            case MEDAL -> SocialHubIcons.Icon.MEDAL.draw(g,x-8,y-8+bob,true,0);
            case TARGET -> {
                int r=7+bob;
                g.fill(x-2,y-2,x+2,y+2,GOLD);
                for(int i=-1;i<=1;i+=2) {
                    g.fill(x+i*r-1,y-3,x+i*r+1,y+3,STEEL);
                    g.fill(x-3,y+i*r-1,x+3,y+i*r+1,STEEL);
                }
            }
        }
    }

    private static void sparkle(GuiGraphics g,int x,int y,int radius) {
        g.fill(x-radius,y,x+radius+1,y+1,LIGHT);
        g.fill(x,y-radius,x+1,y+radius+1,LIGHT);
    }

    static void march(GuiGraphics g,int x,int y,int width,boolean right,int color) {
        if(width<12 || CommunityFx.reduced) return;
        int offset=(int)(cycle(1000)*16);
        for(int i=offset+3;i<width-3;i+=16) {
            int tip=right?x+i:x+width-i;
            for(int j=-2;j<=2;j++) {
                int p=tip+(right?-1:1)*Math.abs(j);
                g.fill(p,y+j,p+2,y+j+1,color);
            }
        }
    }
}
