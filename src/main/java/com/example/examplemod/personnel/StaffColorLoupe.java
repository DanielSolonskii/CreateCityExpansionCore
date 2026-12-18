package com.example.examplemod.personnel;

import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryStack;

final class StaffColorLoupe {
    private static final int SIDE=9, RADIUS=SIDE/2, CELL=6, SIZE=SIDE*CELL;
    final int[] colors=new int[SIDE*SIDE];
    private int pixelX=-1,pixelY;
    private String label="";

    void clear(){pixelX=-1;}
    boolean matches(int x,int y){return pixelX==x && pixelY==y;}
    int rgb(){return colors[colors.length/2]&0xffffff;}

    void capture(int x,int y,StaffColorSample background){
        try(var stack=MemoryStack.stackPush()){
            var data=stack.malloc(colors.length*4);
            GL11.glReadPixels(x-RADIUS,y-RADIUS,SIDE,SIDE,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,data);
            for(int row=0;row<SIDE;row++)for(int col=0;col<SIDE;col++){
                int i=4*((SIDE-1-row)*SIDE+col);
                colors[row*SIDE+col]=0xff000000 | (data.get(i)&255)<<16 | (data.get(i+1)&255)<<8 | data.get(i+2)&255;
            }
        }
        if(rgb()==background.rgb() && StaffColorSample.read(x,y).depth()==background.depth()){clear();return;}
        pixelX=x;pixelY=y;
        label=String.format(Locale.ROOT,"#%06X",rgb());
    }
    void draw(GuiGraphics g,Font font,int mx,int my){
        if(pixelX<0)return;
        int width=Math.max(SIZE+6,font.width(label)+16),height=SIZE+font.lineHeight+9;
        int left=mx+12+width<=g.guiWidth()?mx+12:mx-width-8;
        int top=my+10+height<=g.guiHeight()?my+10:my-height-8;
        left=Math.clamp(left,0,Math.max(0,g.guiWidth()-width));
        top=Math.clamp(top,0,Math.max(0,g.guiHeight()-height));
        int x=left+(width-SIZE)/2,y=top+3;
        g.pose().pushPose();g.pose().translate(0,0,600);
        LogisticsCommunityChrome.panel(g,left,top,width,height,LogisticsCommunityChrome.SIDEBAR);
        for(int row=0;row<SIDE;row++)for(int col=0;col<SIDE;col++){
            int l=x+col*CELL,t=y+row*CELL;
            g.fill(l,t,l+CELL,t+CELL,colors[row*SIDE+col]);
        }
        int cx=x+RADIUS*CELL,cy=y+RADIUS*CELL;
        g.renderOutline(cx-1,cy-1,CELL+2,CELL+2,0xff111111);
        g.renderOutline(cx,cy,CELL,CELL,0xffffffff);
        g.fill(left+4,y+SIZE+3,left+11,y+SIZE+10,0xff000000|rgb());
        g.drawString(font,label,left+14,y+SIZE+3,LogisticsCommunityChrome.TEXT,false);
        g.pose().popPose();
    }
}
