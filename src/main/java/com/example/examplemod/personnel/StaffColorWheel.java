package com.example.examplemod.personnel;

import java.awt.Color;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

final class StaffColorWheel extends AbstractWidget {
    private static final ResourceLocation TEXTURE=Personnel.id("textures/gui/personnel_color_wheel.png");
    private static final int GAP=9, STRIP=12;
    private final IntConsumer changed;
    private float hue,saturation,brightness;
    private boolean adjustingBrightness;

    StaffColorWheel(int x,int y,int diameter,int rgb,IntConsumer changed){
        super(x,y,diameter+GAP+STRIP,diameter,Component.literal("Цветовой круг и яркость"));
        this.changed=changed;
        setRgb(rgb);
    }
    void setRgb(int rgb){
        if(rgb==rgb())return;
        float[] hsv=Color.RGBtoHSB(rgb>>16&255,rgb>>8&255,rgb&255,null);
        if(hsv[1]>0)hue=hsv[0];
        if(hsv[2]>0)saturation=hsv[1];
        brightness=hsv[2];
    }
    private int rgb(){return Color.HSBtoRGB(hue,saturation,brightness)&0xffffff;}
    @Override public boolean mouseClicked(double x,double y,int button){
        double radius=height/2d;
        if(x<getX()+height+GAP && Math.hypot(x-getX()-radius,y-getY()-radius)>radius)return false;
        return super.mouseClicked(x,y,button);
    }
    @Override public void onClick(double x,double y){
        adjustingBrightness=x>=getX()+height+GAP;
        update(x,y);
    }
    @Override protected void onDrag(double x,double y,double dx,double dy){update(x,y);}
    private void update(double x,double y){
        if(adjustingBrightness)brightness=1-(float)Math.clamp((y-getY())/(height-1),0,1);
        else{
            double radius=height/2d,dx=x-getX()-radius,dy=getY()+radius-y;
            saturation=(float)Math.min(1,Math.hypot(dx,dy)/radius);
            if(saturation>0)hue=(float)((Math.atan2(dy,dx)/(2*Math.PI)+1)%1);
        }
        changed.accept(rgb());
    }
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial){
        int x=getX(),y=getY(),bar=x+height+GAP;
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blit(TEXTURE,x,y,height,height,0,0,192,192,192,192);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
        g.fillGradient(bar,y,bar+STRIP,y+height,Color.HSBtoRGB(hue,saturation,1),0xff000000);
        int by=y+Math.round((1-brightness)*(height-1));
        g.renderOutline(bar-2,by-1,STRIP+4,3,0xff171c20);
        g.fill(bar-1,by,bar+STRIP+1,by+1,0xffffffff);
        double angle=2*Math.PI*hue,radius=height/2d;
        int cx=x+(int)Math.round(radius+radius*saturation*Math.cos(angle));
        int cy=y+(int)Math.round(radius-radius*saturation*Math.sin(angle));
        g.renderOutline(cx-3,cy-3,7,7,0xff171c20);
        g.renderOutline(cx-2,cy-2,5,5,0xffffffff);
    }
    @Override protected void updateWidgetNarration(NarrationElementOutput out){defaultButtonNarrationText(out);}
}
