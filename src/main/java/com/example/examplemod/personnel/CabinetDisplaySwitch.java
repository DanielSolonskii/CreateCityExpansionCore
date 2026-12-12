package com.example.examplemod.personnel;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

final class CabinetDisplaySwitch extends Button {
    private static final ResourceLocation TRACK=Personnel.id("personnel/cabinet_switch");
    private static final ResourceLocation THUMB=Personnel.id("personnel/cabinet_thumb");
    private static final String PREFIX="container.createcityexpansioncore.sample_cabinet.";
    private final Consumer<Boolean> select;
    private boolean instruments;
    private boolean pressed;
    private double pressX;

    CabinetDisplaySwitch(int x,int y,boolean instruments,Consumer<Boolean> select) {
        super(x,y,58,14,Component.empty(),button->{},DEFAULT_NARRATION);
        this.select=select;
        setMode(instruments);
    }
    void setMode(boolean value) {
        instruments=value;
        String key=PREFIX+(value?"instruments":"samples");
        setMessage(Component.translatable(key));
        setTooltip(Tooltip.create(Component.translatable(key+"_hint")));
    }
    @Override public void onPress() { select.accept(!instruments); }
    @Override public void onClick(double mx,double my) {
        pressed=true;
        pressX=mx;
    }
    boolean pressed() { return pressed; }
    @Override public void onRelease(double mx,double my) {
        if (!pressed) return;
        pressed=false;
        double x=mx-getX();
        // Click a pictogram to select its mode, click the track to toggle, or drag the thumb.
        boolean mode;
        if (Math.abs(mx-pressX)>=2) mode=x<width/2.0;
        else if (x<16) mode=true;
        else if (x>=42) mode=false;
        else mode=!instruments;
        if (mode!=instruments) select.accept(mode);
    }
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial) {
        int x=getX(),y=getY();
        g.blitSprite(TRACK,x,y,width,height);
        int thumb=instruments?16:32;
        if (pressed && Math.abs(mx-pressX)>=2) thumb=Math.clamp(mx-x-5,16,32);
        g.blitSprite(THUMB,x+thumb,y,10,14);
        if (isFocused()) g.hLine(x+16,x+41,y+height,0xff5b4933);
    }
}
