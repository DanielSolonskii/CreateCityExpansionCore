package com.example.examplemod.client.logistics;

import net.minecraft.client.gui.GuiGraphics;

/** Decorative terminal vignette. No live train positions are implied. */
final class FreightScene {
    private FreightScene() {}

    static void draw(GuiGraphics g, int right, int bottom, int width, int height, long clock) {
        if (width < 85 || height < 34) return;
        g.enableScissor(right-width, bottom-height, right, bottom);
        g.pose().pushPose();
        g.pose().translate(right, bottom, 0);
        int sky = 0xffc28b4d;
        int sunset = -Math.min(89,width/2);
        int horizon = -Math.min(39,height-13);
        for (int j=-10;j<=10;j+=2) {
            int r=(int)Math.sqrt(110-j*j);
            g.fill(sunset-r,horizon+j,sunset+r,horizon+j+2,0xffffca76);
        }
        for(int i=0;i<width;i+=4) {
            int top=-20-(int)(7*Math.sin(i*.084)+5*Math.sin(i*.138));
            g.fill(-i-4,top,-i,0,0xff796043);
        }
        for(int i=12;i<width;i+=26) {
            int top = -20-(i*7%13);
            g.fill(-i-24,top,-i,0,0xff443b30);
            for(int j=4;j<24;j+=6)g.fill(-i-j,top+3,-i-j+3,top+6,sky);
        }
        for(int x=-44;x<0;x+=16) {
            g.fill(x,-44,x+6,-21,0xff332d26);
            g.fill(x-1,-45,x+7,-42,0xffa66c3f);
        }
        g.fill(-width,-6,0,0,0xff221f1c);
        for(int i=0;i<width;i+=9)g.fill(-i-6,-6,-i,-2,0xff715642);
        g.fill(-width,-8,0,-6,0xffaa9071);
        int x=-Math.min(62,width/3)+(int)(7*Math.sin(clock/2100.0));
        for(int j=0;j<4;j++) {
            int left=x-45-j*33;
            g.fill(left-29,-25,left,-12,0xff24221d);
            g.fill(left-28,-24,left-1,-14,j%2==0?0xff945235:0xff5d683d);
            for(int i=4;i<29;i+=6) g.fill(left-i,-23,left-i+1,-14,0x55ffdc83);
            g.fill(left-29,-26,left,-24,0xffd69750);
        }
        g.fill(x-42,-29,x-24,-13,0xff24342b);
        g.fill(x-44,-31,x-22,-28,0xffd19648);
        g.fill(x-39,-26,x-34,-21,0xfffcd78e);
        g.fill(x-32,-26,x-27,-21,0xfffcd78e);
        g.fill(x-25,-23,x-3,-13,0xff202421);
        g.fill(x-11,-29,x-6,-23,0xff24231e);
        g.fill(x-13,-30,x-4,-28,0xffdba255);
        g.fill(x-25,-21,x-4,-20,0xffcf914e);
        g.fill(x-4,-20,x,-16,0xffffdf93);
        g.fill(x-170,-14,x+2,-11,0xff1a1714);
        g.fill(x-41,-15,x+2,-13,0xffcb6030);
        for (int i=0;i<20;i++) {
            int cx=x-6-i*8;
            g.fill(cx-3,-13,cx+3,-8,0xff191715);
            g.fill(cx-1,-12,cx+1,-10,0xffb89964);
        }
        for (int i=0;i<5;i++) {
            int t=(int)((clock/33+i*9)%45);
            int px=x-9-t,py=-31-t/2;
            int r=1+t/8;
            g.fill(px-r,py-r,px+r,py+r,(Math.max(0,148-3*t)<<24)|0xffe8bf);
        }
        for(int i=0;i<20;i++) g.fill(-width+i*2,-height,-width+i*2+2,0,((20-i)*12<<24)|0x483624);
        g.pose().popPose();
        g.disableScissor();
    }
}
