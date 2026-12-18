package com.example.examplemod.client.screen;

import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import com.example.examplemod.network.CityBoundariesPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** Short local notice. Leaves vanilla titles, boss bars and the action bar untouched. */
public final class TerritoryArrivalHud {
    private static final String KEY = "gui.createcityexpansioncore.boundaries.";
    private TerritoryArrivalHud() {}

    public static void draw(GuiGraphics g, Font font, CityBoundariesPayload.CityView land, double progress) {
        boolean estate = land != null && land.estate() != null;
        int limit = Math.min(230, g.guiWidth() - 62);
        if (limit < 64) return;
        String title = fit(font, land == null ? Component.translatable(KEY + "wilderness")
                : Component.literal(estate ? land.estate().cityName() : land.name()), limit);
        String holding = estate ? fit(font, Component.literal(land.name()), limit) : "";
        String permission = land == null ? "" : fit(font, Component.translatable(
                KEY + (land.canBuild() ? "allowed" : "denied")), limit);
        int width = 42 + Math.max(font.width(title), Math.max(font.width(holding), font.width(permission)));
        int height = estate ? 49 : land == null ? 28 : 36;
        int x = (g.guiWidth() - width) / 2;
        int y = Math.max(32, g.guiHeight() / 2 - height - 19);
        int reveal = (int) Math.round(height * progress * (2 - progress));
        if (reveal < 1) return;
        g.enableScissor(x, y, x + width, y + reveal);
        try {
            rounded(g, x, y, width, height, 5, EDGE);
            rounded(g, x + 1, y + 1, width - 2, height - 2, 4, SURFACE);
            int colour = land == null ? MUTED : 0xff000000 | land.colour();
            g.fill(x + 2, y + 6, x + 4, y + height - 6, colour);
            (estate ? Icon.HOME : land == null ? Icon.SEARCH : Icon.CITY)
                    .draw(g, x + 10, y + height / 2 - 8, true, 0);
            g.drawString(font, title, x + 32, y + (land == null ? 10 : 7), TEXT, false);
            if (estate) g.drawString(font, holding, x + 32, y + 20, ACCENT, false);
            if (land != null) g.drawString(font, permission, x + 32, y + height - 16,
                    land.canBuild() ? 0xffafcb8c : MUTED, false);
        } finally {
            g.disableScissor();
        }
    }
}
