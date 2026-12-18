package com.example.examplemod.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import com.example.examplemod.client.screen.CommunityButton;
import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import net.minecraft.network.chat.Component;

public class CityButton extends CommunityButton {
    public enum Style { CITY, INDUSTRIAL, DANGER }

    private boolean selected;
    private final Style style;
    /** Optional leading icon. Null for every existing button, so those render unchanged. */
    private net.minecraft.world.item.ItemStack icon;

    public void setIcon(net.minecraft.world.item.ItemStack icon) {
        this.icon = icon;
    }

    public void setActive(boolean active) {
        this.selected = active;
    }

    public boolean isActive() {
        return this.selected;
    }
    public CityButton(
            int x,
            int y,
            int width,
            int height,
            Component message,
            OnPress onPress
    ) {
        this(x, y, width, height, message, onPress, Style.CITY);
    }

    public CityButton(int x, int y, int width, int height, Component message,
                      OnPress onPress, Style style) {
        super(
                x,
                y,
                width,
                height,
                message,
                onPress
        );
        this.style = style;
    }

    @Override
    protected void renderWidget(
            GuiGraphics guiGraphics,
            int mouseX,
            int mouseY,
            float partialTick
    ) {

        int accent = switch (style) {
            case CITY, INDUSTRIAL -> LogisticsCommunityChrome.ACCENT;
            case DANGER -> 0xFFFF5A4F;
        };
        drawControl(guiGraphics, selected, accent, icon);
    }
}
