package com.example.examplemod.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import static com.example.examplemod.client.screen.WorldMapChrome.*;

/** Project boards and the atlas directory share the Community palette and a dusk skyline. */
final class ProjectChrome {
    static final int PAPER=CommunityStyle.TEXT, GOLD=CommunityStyle.ACCENT, DARK=CommunityStyle.INSET,
            PANEL=CommunityStyle.SURFACE, LINE=CommunityStyle.EDGE, SOFT=CommunityStyle.MUTED;
    static final int MINT=0xff74e1c0; // Progress and cartography use the same project colour.
    private ProjectChrome(){}

    static void frame(GuiGraphics g,int x,int y,int w,int h){
        CommunityStyle.panel(g,x,y,w,h);
        for(int dx:new int[]{4,w-6})for(int dy:new int[]{4,h-6})g.fill(x+dx,y+dy,x+dx+2,y+dy+2,0xff9f8963);
    }

    static void meter(GuiGraphics g,int x,int y,int w,long n,long total){
        int filled=total<=0?0:(int)(w*Math.min(1.0,(double)n/total));
        g.fill(x,y,x+w,y+4,LINE);
        if(filled>0)g.fill(x,y,x+filled,y+4,MINT);
        for(int i=1;i<8;i++)g.fill(x+w*i/8,y,x+w*i/8+1,y+4,DARK);
    }

    /** A 32-pixel dusk panorama. Keep the left half clear for project names. */
    static void skyline(GuiGraphics g,int x,int y,int width){
        int r=x+width, ground=y+32;
        g.fillGradient(x,y,r,ground,0xff604632,0xffdb8959);
        int sun=r-65;
        for(int i=-9;i<=9;i++){
            int d=(int)Math.sqrt(90-i*i);
            g.fill(sun-d,y+14+i,sun+d,y+15+i,i<3?0xffffdc8b:0xffffac65);
        }
        for(int i=0;i<17;i++){
            int u=r-146+9*i,h=5+(i*17%11);
            g.fill(u,ground-h,Math.min(r,u+8),ground,0xff78563b);
        }
        int shadow=PANEL;
        for(int i=0;i<9;i++){
            int u=r-142+i*16,h=5+i*7%10;
            g.fill(u,ground-h,u+13,ground,shadow);
            for(int j=0;j<3;j++)if((i+j)%3!=0)g.fill(u+2+3*j,ground-h+2,u+4+3*j,ground-h+4,0xffe7ac65);
        }
        // Trussed crane, hook, striped stacks and a lit viaduct.
        int c=r-100;
        g.fill(c,y+3,c+2,ground,shadow);
        g.fill(c+4,y+9,c+5,ground,shadow);
        g.fill(c-11,y+8,c+30,y+10,shadow);
        for(int i=0;i<5;i++){
            g.fill(c+i*4,y+3+i,c+i*4+5,y+4+i,shadow);
            g.fill(c-i*2,y+3+i,c-i*2+2,y+4+i,shadow);
            g.fill(c+1,y+11+i*3,c+4,y+12+i*3,shadow);
        }
        g.fill(c-10,y+10,c-5,y+13,shadow);
        g.fill(c+24,y+10,c+25,y+17,shadow);
        g.fill(c+22,y+17,c+27,y+20,shadow);
        for(int i=0;i<2;i++){
            int u=r-33+i*9,v=y+5+i*5;
            g.fill(u,v,u+5,ground,shadow);
            g.fill(u-1,v,u+6,v+2,shadow);
            g.fill(u,v+4,u+5,v+6,0xffcc7752);
            g.fill(u+2,v-3,u+7,v-2,SOFT);
        }
        g.fill(r-155,y+24,r,ground,DARK);
        g.fill(r-155,y+24,r,y+25,0xff936e50);
        for(int i=0;i<10;i++){
            int u=r-150+15*i;
            g.fill(u,y+28,u+10,ground,LINE);
            g.fill(u+2,y+27,u+8,y+28,LINE);
        }
        g.fill(x,y,r-150,ground,DARK);
        for(int i=0;i<30;i++)g.fill(r-150+i*2,y,r-148+i*2,ground,((255-i*8)<<24)|(DARK&0xffffff));
    }

    static final class Control extends CommunityButton {
        private final boolean primary,selected;
        Control(int x,int y,int w,Component label,Runnable action,boolean primary,boolean selected){
            super(x,y,w,18,label,b->action.run());
            this.primary=primary;this.selected=selected;
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial){
            int x=getX(),y=getY(),w=getWidth();
            boolean hover=active && isHoveredOrFocused();
            // Current tabs are deliberately non-clickable; keep their selection visible.
            CommunityStyle.control(g,new WorldMapUiLayout.Rect(x,y,w,getHeight()),selected,hover,active || selected,primary);
            if(selected)g.fill(x+1,y+4,x+3,y+14,GOLD);
            var font=Minecraft.getInstance().font;
            String label=fit(font,getMessage(),w-6);
            int color=selected || (hover && !primary) ? GOLD : active ? PAPER : SOFT;
            g.drawString(font,label,x+(w-font.width(label))/2,y+5,color,false);
        }
    }
}
