package com.example.examplemod.client.screen;

import net.minecraft.client.gui.GuiGraphics;

/** Shared 30 px banner for the roster and community sidebar. */
public final class NewYearHeader {
    public static final int GOLD = 0xFFFFCE83;
    public static final int TITLE_X = 31;
    private static final int SNOW = 0xFFE0F5F5;
    private static final int[] LIGHTS = { GOLD, 0xFFEF7971, 0xFF81E3BD, 0xFF98D9FF };

    private NewYearHeader() {}

    public static void draw(GuiGraphics g, int x, int y, int width) {
        WorldMapChrome.rounded(g, x, y, width, 30, 5, CommunityPalette.RAISED);
        g.fillGradient(x+3, y+2, x+width-3, y+28, 0x80337165, 0x0011292A);
        // Scalloped string of lights above the text baseline.
        for (int i=0, px=x+27; px<x+width-5; i++, px+=9) {
            int py = y+2+Math.min(i%6, 6-i%6);
            int color = LIGHTS[i%LIGHTS.length];
            g.fill(px-4, py, Math.min(px+5, x+width-3), py+1, 0xFF528779);
            g.fill(px-2, py, px+3, py+5, 0x30000000 | (color & 0xFFFFFF));
            g.fill(px-1, py+1, px+2, py+4, color);
        }
        int cx = x+15;
        g.fill(cx-2, y+22, cx+2, y+26, GOLD);
        for (int tier=2; tier>=0; tier--) {
            int top = y+7+tier*4;
            for (int row=0; row<4; row++) {
                int radius = tier+row*2;
                g.fill(cx-radius, top+row*2, cx+radius+1, top+row*2+2,
                        row==0 ? SNOW : tier==1 ? 0xFF50B596 : 0xFF30896F);
            }
        }
        g.fill(cx-2, y+5, cx+3, y+6, GOLD);
        g.fill(cx, y+3, cx+1, y+8, GOLD);
        g.fill(cx-3, y+15, cx-1, y+17, LIGHTS[1]);
        g.fill(cx+2, y+18, cx+4, y+20, GOLD);
        g.fill(cx-5, y+21, cx-3, y+23, SNOW);
    }
}
