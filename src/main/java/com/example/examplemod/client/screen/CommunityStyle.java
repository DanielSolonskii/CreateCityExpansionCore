package com.example.examplemod.client.screen;

import net.minecraft.client.gui.GuiGraphics;

/** Community pages share the freight desk surfaces and treasury accents. */
final class CommunityStyle {
    static final int SURFACE = LogisticsCommunityChrome.PANEL;
    static final int RAISED = LogisticsCommunityChrome.RAISED;
    static final int INSET = LogisticsCommunityChrome.SIDEBAR;
    static final int EDGE = LogisticsCommunityChrome.EDGE;
    static final int TEXT = LogisticsCommunityChrome.TEXT;
    static final int MUTED = LogisticsCommunityChrome.MUTED;
    static final int ACCENT = LogisticsCommunityChrome.ACCENT;

    private CommunityStyle() {}

    static void panel(GuiGraphics g, int x, int y, int width, int height) {
        LogisticsCommunityChrome.panel(g, x, y, width, height, SURFACE);
    }

    static void control(GuiGraphics g, WorldMapUiLayout.Rect bounds, boolean active,
                        boolean hovered, boolean enabled, boolean primary) {
        int edge = !enabled ? CommunityPalette.DISABLED_EDGE : hovered || active ? ACCENT : primary ? CommunityPalette.PRIMARY_EDGE : EDGE;
        int fill = !enabled ? INSET : primary ? (hovered ? CommunityPalette.PRIMARY_HOVER : CommunityPalette.PRIMARY)
                : active ? CommunityPalette.SELECTED : hovered ? RAISED : CommunityPalette.CONTROL;
        WorldMapChrome.rounded(g, bounds.x(), bounds.y(), bounds.width(), bounds.height(), 4, edge);
        WorldMapChrome.rounded(g, bounds.x()+1, bounds.y()+1, bounds.width()-2, bounds.height()-2, 3, fill);
    }
}
