package com.example.examplemod.client.screen;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Pylon pages share their surfaces and controls with the community dashboard. */
public final class CityPylonTheme {
    public static final int BG = CommunityStyle.INSET, METAL = CommunityStyle.RAISED;
    public static final int PANEL = CommunityStyle.SURFACE, DEEP = CommunityStyle.INSET;
    public static final int LINE = CommunityStyle.EDGE, TEXT = CommunityStyle.TEXT, MUTED = CommunityStyle.MUTED;
    public static final int BRASS = 0xffad8043, BRASS_TEXT = CommunityStyle.ACCENT, GREEN = 0xFF9CBEA6;
    public static final int GAP=13, RADIUS=6;
    private CityPylonTheme() {}

    public static void rounded(GuiGraphics g,int x,int y,int w,int h,int radius,int color) {
        if(w<=0||h<=0)return;
        int r=Math.min(radius,Math.min(w,h)/2);
        g.fill(x+r,y,x+w-r,y+h,color);
        g.fill(x,y+r,x+w,y+h-r,color);
        for(int row=0;row<r;row++) {
            int inset=(int)Math.ceil(r-Math.sqrt(r*r-(r-row-0.5)*(r-row-0.5)));
            g.fill(x+inset,y+row,x+w-inset,y+row+1,color);
            g.fill(x+inset,y+h-row-1,x+w-inset,y+h-row,color);
        }
    }
    public static void panel(GuiGraphics g,int x,int y,int w,int h) {
        CommunityStyle.panel(g, x, y, w, h);
    }

    static void dialog(GuiGraphics g, int x, int y, int width, int height, int header) {
        panel(g, x, y, width, height);
        rounded(g, x + 1, y + 1, width - 2, header, RADIUS - 1, METAL);
        g.fill(x + 1, y + header - RADIUS, x + width - 1, y + header, METAL);
        g.fill(x + 1, y + header, x + width - 1, y + header + 1, LINE);
    }
    public static Component fit(Font font,Component text,int width) {
        return font.width(text)<=width?text:Component.literal(font.plainSubstrByWidth(text.getString(),Math.max(1,width-6))+"…");
    }
    public static void button(GuiGraphics g,Font font,int x,int y,int w,int h,Component text,boolean primary,boolean hover) {
        CommunityStyle.control(g, new WorldMapUiLayout.Rect(x, y, w, h), false, hover, true, primary);
        g.drawCenteredString(font,fit(font,text,w-14),x+w/2,y+(h-8)/2,TEXT);
    }
}
