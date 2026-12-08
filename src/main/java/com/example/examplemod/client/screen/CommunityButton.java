package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Shared chrome for native buttons; Minecraft retains focus, narration and click handling. */
public class CommunityButton extends Button {
    private final SocialHubIcons.HoverMotion motion = new SocialHubIcons.HoverMotion();

    public CommunityButton(Builder builder) {
        super(builder);
        CommunityFx.load();
    }

    protected CommunityButton(int x, int y, int w, int h, Component label, OnPress action) {
        super(x, y, w, h, label, action, DEFAULT_NARRATION);
        CommunityFx.load();
    }

    @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
        drawControl(g, false, WorldMapChrome.ACCENT, ItemStack.EMPTY);
    }

    protected final void drawControl(GuiGraphics g, boolean selected, int accent, ItemStack item) {
        var bounds = new WorldMapUiLayout.Rect(getX(), getY(), getWidth(), getHeight());
        boolean lit = active && (isHoveredOrFocused() || selected);
        motion.beginFrame();
        float hover = motion.amount(bounds, active && isHoveredOrFocused());
        g.pose().pushPose();
        try {
            SocialHubIcons.scaleButton(g, bounds, hover);
            WorldMapChrome.control(g, bounds, lit, isHoveredOrFocused(), active, false);
            if (lit) {
                WorldMapChrome.rounded(g, getX(), getY(), getWidth(), getHeight(), 4, accent);
                WorldMapChrome.rounded(g, getX()+1, getY()+1, getWidth()-2, getHeight()-2, 3, WorldMapChrome.RAISED);
            }
            var font = Minecraft.getInstance().font;
            var label = getMessage();
            var icon = SocialHubIcons.buttonIcon(label);
            boolean hasItem = item != null && !item.isEmpty();
            boolean showIcon = getHeight() >= 16 && (hasItem || (icon != SocialHubIcons.Icon.ACTION
                    && getWidth() >= font.width(label) + 27));
            int inset = showIcon ? 21 : 0;
            if (showIcon) {
                int y = getY() + (getHeight()-16)/2;
                if (hasItem) g.renderItem(item, getX()+4, y);
                else icon.draw(g, getX()+4, y, lit, hover);
            }
            String text = WorldMapChrome.fit(font, label, Math.max(1,getWidth()-inset-6));
            g.drawString(font, text, getX()+(getWidth()+inset-font.width(text))/2,
                    getY()+(getHeight()-font.lineHeight)/2, !active ? WorldMapChrome.MUTED
                    : lit ? accent : WorldMapChrome.TEXT, false);
        } finally {
            g.pose().popPose();
        }
    }
}
