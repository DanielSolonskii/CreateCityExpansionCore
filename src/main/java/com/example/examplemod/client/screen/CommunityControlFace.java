package com.example.examplemod.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FastColor;

/** Animated colour stays inside the exact rectangle used by the input handler. */
final class CommunityControlFace {
    private final SocialHubIcons.HoverMotion motion = new SocialHubIcons.HoverMotion();

    void beginFrame() {
        motion.beginFrame();
    }

    void draw(GuiGraphics g, WorldMapUiLayout.Rect bounds, boolean hovered, boolean selected, boolean enabled) {
        float amount = motion.amount(bounds, enabled && hovered);
        if (com.example.examplemod.client.CommunityFx.reduced) amount = enabled && hovered ? 1 : 0;
        int edge = FastColor.ARGB32.lerp(amount, selected ? CommunityPalette.PRIMARY_EDGE : WorldMapChrome.EDGE, WorldMapChrome.ACCENT);
        int surface = FastColor.ARGB32.lerp(amount, selected ? CommunityPalette.SELECTED : WorldMapChrome.INSET, 0xff493b29);
        WorldMapChrome.rounded(g,bounds.x(),bounds.y(),bounds.width(),bounds.height(),4,enabled ? edge : CommunityPalette.DISABLED_EDGE);
        WorldMapChrome.rounded(g,bounds.x()+1,bounds.y()+1,bounds.width()-2,bounds.height()-2,3,enabled ? surface : WorldMapChrome.INSET);
    }
}
