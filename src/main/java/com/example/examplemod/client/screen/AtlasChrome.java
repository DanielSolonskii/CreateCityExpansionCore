package com.example.examplemod.client.screen;

import com.example.examplemod.client.map.DispatchMotion;
import net.minecraft.client.gui.GuiGraphics;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** Only chrome uses the Community palette. Map ink still describes ownership, routes and severity. */
final class AtlasChrome {
    private AtlasChrome() {}

    static void panel(GuiGraphics g, int x, int y, int width, int height) {
        LogisticsCommunityChrome.panel(g, x, y, width, height, SURFACE);
    }

    static void field(GuiGraphics g, int x, int y, int width, int height, boolean focus, boolean hover) {
        rounded(g, x, y, width, height, 4, focus ? ACCENT : hover ? MUTED : EDGE);
        rounded(g, x+1, y+1, width-2, height-2, 3, INSET);
    }

    static void control(GuiGraphics g, WorldMapUiLayout.Rect r, boolean enabled, boolean primary,
                        boolean danger, boolean quiet, ControlMotion motion, boolean hover, boolean active) {
        double over = motion == null ? (hover ? 1 : 0) : motion.hovered;
        double selected = motion == null ? (active ? 1 : 0) : motion.selected;
        double press = motion == null ? 0 : motion.pressed;
        int accent = danger ? 0xffff947e : ACCENT;
        int base = !enabled ? INSET : danger ? 0xff4a2923 : primary ? 0xff674720 : quiet ? SURFACE : 0xff211f1a;
        int fill = DispatchMotion.tint(base, 0xff493c29, selected);
        fill = DispatchMotion.tint(fill, accent, over * .11);
        fill = DispatchMotion.tint(fill, INSET, press * .48);
        if (quiet) {
            if (fill != SURFACE) rounded(g,r.x(),r.y(),r.width(),r.height(),4,fill);
        } else {
            int edge = !enabled ? 0xff38352e : DispatchMotion.tint(primary ? 0xffad8043 : EDGE, accent,
                    Math.max(danger ? .65 : 0, Math.max(selected,over)));
            rounded(g,r.x(),r.y(),r.width(),r.height(),4,edge);
            rounded(g,r.x()+1,r.y()+1,r.width()-2,r.height()-2,3,fill);
        }
    }

    static void toggle(GuiGraphics g, int x, int y, double value, int accent) {
        rounded(g,x,y,18,10,5,DispatchMotion.tint(EDGE,accent,value * .78));
        rounded(g,x+2+(int)Math.round(8*value),y+2,6,6,3,DispatchMotion.tint(MUTED,INSET,value));
    }

    static void panelIcon(GuiGraphics g, int x, int y, double progress) {
        int color = DispatchMotion.tint(MUTED,ACCENT,progress);
        g.renderOutline(x+1,y+2,15,12,color);
        int right = x+14;
        int left = right - 1 - (int)Math.round(3*progress);
        g.fill(left,y+4,right,y+12,color);
        g.fill(x+3,y+5,x+8,y+6,color);
        g.fill(x+3,y+8,x+6,y+9,color);
    }

    /** Tiny compass with a two-colour needle. The map is always north-up. */
    static void compass(GuiGraphics g, int x, int y, double intro) {
        rounded(g,x,y,22,22,10,EDGE);
        rounded(g,x+1,y+1,20,20,9,INSET);
        g.fill(x+1,y+10,x+4,y+12,MUTED);
        g.fill(x+18,y+10,x+21,y+12,MUTED);
        int lean=(int)Math.round((1-intro)*5);
        for (int i=0;i<8;i++) {
            int half=i/3;
            int shift=lean*(8-i)/8;
            g.fill(x+10-half+shift,y+3+i,x+12+half+shift,y+4+i,ACCENT);
            g.fill(x+10-half-shift,y+18-i,x+12+half-shift,y+19-i,0xff78b8af);
        }
    }

    static void skyline(GuiGraphics g, int right, int bottom, double progress, boolean geology) {
        final int line = geology ? 0xffc99169 : 0xff83bcad;
        for (int i=0;i<8;i++) {
            int x = right - 48 + i*6;
            int height = geology ? ROCKS[i] : TOWERS[i];
            int y = bottom - (int)Math.round(height*Math.clamp(progress*1.6-i*.08,0,1));
            if (y>=bottom) continue;
            g.fill(x,y,x+5,bottom,INSET);
            g.fill(x,y,x+5,y+1,line);
            if (!geology && bottom-y>7) g.fill(x+2,y+3,x+3,y+5,i%2==0?ACCENT:line);
        }
        g.fill(right-50,bottom,right+1,bottom+1,EDGE);
    }

    private static final int[] TOWERS = {5,9,6,14,18,8,12,5};
    private static final int[] ROCKS = {5,10,15,9,7,12,7,4};
}
