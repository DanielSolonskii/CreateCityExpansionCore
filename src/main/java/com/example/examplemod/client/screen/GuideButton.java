package com.example.examplemod.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Uses the same controls, focus palette and reduced-motion setting as the social hub. */
public final class GuideButton extends Button {
    public enum Symbol {
        MAP(SocialHubIcons.Icon.CITY), BOOK(SocialHubIcons.Icon.PROJECTS), PLAY(SocialHubIcons.Icon.CHECK),
        BACK(SocialHubIcons.Icon.CHAT_BACK), NEXT(SocialHubIcons.Icon.NEXT), CLOSE(SocialHubIcons.Icon.CLOSE),
        LATER(SocialHubIcons.Icon.HOME), SKIP(SocialHubIcons.Icon.SETTINGS);
        final SocialHubIcons.Icon icon;
        Symbol(SocialHubIcons.Icon icon) { this.icon = icon; }
    }

    private final Symbol symbol;
    private final SocialHubIcons.HoverMotion motion = new SocialHubIcons.HoverMotion();

    public GuideButton(int x, int y, int w, int h, Component label, Symbol symbol, Runnable action) {
        super(x, y, w, h, label, b -> action.run(), DEFAULT_NARRATION);
        this.symbol = symbol;
    }

    @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
        motion.beginFrame();
        var bounds = new WorldMapUiLayout.Rect(getX(), getY(), getWidth(), getHeight());
        SocialHubIcons.paintButton(g, Minecraft.getInstance().font, bounds,
                getWidth() <= 36 ? Component.empty() : getMessage(), symbol.icon, motion,
                isHoveredOrFocused(), active, isHoveredOrFocused(), false);
    }

    public static void panel(GuiGraphics g, int x, int y, int width, int height) {
        WorldMapChrome.panel(g, x, y, width, height);
    }
}
