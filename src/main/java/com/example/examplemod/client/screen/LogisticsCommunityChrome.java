package com.example.examplemod.client.screen;

import net.minecraft.client.gui.GuiGraphics;

/** Makes the Community chrome available to the Cargo screens. */
public final class LogisticsCommunityChrome {
    public static final int SIDEBAR = CommunityPalette.INSET;
    public static final int PANEL = CommunityPalette.SURFACE;
    public static final int RAISED = CommunityPalette.RAISED;
    public static final int EDGE = CommunityPalette.EDGE;
    public static final int TEXT = CommunityPalette.TEXT;
    public static final int MUTED = CommunityPalette.MUTED;
    public static final int ACCENT = CommunityPalette.ACCENT;

    private LogisticsCommunityChrome() {}

    public static void panel(GuiGraphics graphics, int x, int y, int width, int height, int fill) {
        if (width < 5 || height < 5) return;
        int radius = Math.min(WorldMapChrome.RADIUS, height / 3);
        WorldMapChrome.rounded(graphics, x, y + 2, width, height, radius, 0x40000000);
        WorldMapChrome.rounded(graphics, x, y, width, height, radius, EDGE);
        WorldMapChrome.rounded(graphics, x + 1, y + 1, width - 2, height - 2, radius - 1, fill);
    }

    public static void badge(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        WorldMapChrome.rounded(graphics, x, y, width, height, 4, color);
    }

    public static final class Control {
        private final ControlMotion motion = new ControlMotion();

        public float draw(GuiGraphics graphics, int x, int y, int width, int height,
                          boolean enabled, boolean primary, boolean danger, boolean selected,
                          boolean hover, boolean pressed, boolean focused, boolean reduced) {
            var bounds = new WorldMapUiLayout.Rect(x, y, width, height);
            motion.update(System.nanoTime(), reduced, enabled && hover, enabled && pressed, selected);
            int tint = danger ? 0xffba614f : primary || selected ? ACCENT : 0xffa4bb82;
            double over = reduced ? (hover ? 1 : 0) : motion.hovered;
            int edge = !enabled ? CommunityPalette.DISABLED_EDGE : hover || selected ? tint : primary ? CommunityPalette.PRIMARY_EDGE : EDGE;
            int fill = !enabled ? SIDEBAR : danger ? 0xff522d28 : primary ? CommunityPalette.PRIMARY :
                    selected ? CommunityPalette.SELECTED : RAISED;
            WorldMapChrome.rounded(graphics,x,y,width,height,4,edge);
            WorldMapChrome.rounded(graphics,x+1,y+1,width-2,height-2,3,fill);
            if (enabled && over > 0) WorldMapChrome.rounded(graphics,x+1,y+1,width-2,height-2,3,
                    ((int)(over*(pressed ? 62 : 27)) << 24) | (tint & 0xffffff));
            if (enabled && focused && width > 8 && height > 8) {
                graphics.hLine(x + 4, bounds.right() - 5, bounds.bottom() - 2, ACCENT);
            }
            return reduced ? 0 : (float) motion.hovered;
        }
    }
}
