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
        int edge = FastColor.ARGB32.lerp(amount, selected ? WorldMapChrome.PRIMARY : WorldMapChrome.EDGE, WorldMapChrome.ACCENT);
        int surface = FastColor.ARGB32.lerp(amount, selected ? 0xff383126 : WorldMapChrome.INSET, 0xff493b29);
        WorldMapChrome.rounded(g,bounds.x(),bounds.y(),bounds.width(),bounds.height(),4,enabled ? edge : 0xff303c41);
        WorldMapChrome.rounded(g,bounds.x()+1,bounds.y()+1,bounds.width()-2,bounds.height()-2,3,enabled ? surface : WorldMapChrome.INSET);
    }
}
