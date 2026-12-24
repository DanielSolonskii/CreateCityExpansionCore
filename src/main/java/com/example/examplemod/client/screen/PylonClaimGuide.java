package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.LandPrices;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.network.LandMarketPayload;
import com.mojang.logging.LogUtils;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static com.example.examplemod.client.screen.WorldMapChrome.*;
import static com.example.examplemod.client.screen.WorldMapUiLayout.Rect;

/** Help for the management map. A pylon can open before the public atlas knows its world ID. */
final class PylonClaimGuide {
    private final Path receipt;
    private boolean unread;
    boolean controls;

    PylonClaimGuide(Path gameDirectory, UUID player) {
        receipt = gameDirectory.resolve("config/ccec-guides").resolve(player + "-city-plots.seen");
        unread = !Files.exists(receipt);
    }

    boolean shouldOpen(boolean skipped) {
        return unread && !skipped;
    }

    void dismiss() {
        controls = false;
        if (!unread) return;
        unread = false;
        try {
            Files.createDirectories(receipt.getParent());
            Files.writeString(receipt, "1");
        } catch (IOException error) {
            LogUtils.getLogger().warn("Could not save city plot guide progress", error);
        }
    }

    static Component text(String key, Object... args) {
        return Component.translatable("gui.createcityexpansioncore.world_map.plots." + key, args);
    }

    static Component status(LandMarketPayload market) {
        if (market == null) return Component.translatable("land.loading");
        int limit = Math.min(100, market.limit());
        if (market.owned() >= limit) return text("limit", market.owned(), limit);
        long price = LandPrices.total(LandPrices.breakdown(market.prices(), market.owned(), 1));
        if (price > market.balance()) return text("short", market.owned(), limit, price, price - market.balance());
        return text("status", market.owned(), limit, price, market.balance());
    }

    static void showPlots(CityMapPanel map, CityPlot pylon) {
        map.cancelPersonalTools();
        map.clearSelection();
        map.setOverlay(CityMapPanel.Overlay.TERRITORIES, true);
        map.setOverlay(CityMapPanel.Overlay.CITIES, true);
        map.setTerritoryPresentation(1, true);
        // Leave room for all four immediate neighbours, even in a narrow viewport.
        int side = Math.min(map.viewportRight() - map.viewportLeft(), map.viewportBottom() - map.viewportTop());
        double zoom = Math.clamp(side / (4.0 * CityPlot.PLOT_SIZE), .32, .85);
        map.restoreView(pylon.centerX(), pylon.centerZ(), zoom);
    }

    enum Action {
        SWITCH, CLOSE, SHOW;

        Rect bounds(Rect panel) {
            int space = panel.width() - 24;
            int left = panel.x() + 12;
            int y = panel.bottom() - 30;
            int third = space / 3;
            return switch (this) {
                case SWITCH -> new Rect(left, y, third - 4, 22);
                case CLOSE -> new Rect(left + third, y, third - 12, 22);
                case SHOW -> new Rect(left + third * 2 - 8, y, space - third * 2 + 8, 22);
            };
        }
    }

    int draw(GuiGraphics g, Font font, Rect panel, int scroll, LandMarketPayload market) {
        int x = panel.x() + 16, w = panel.width() - 32;
        int top = panel.y() + 30, bottom = panel.bottom() - 36;
        var title = controls ? Component.translatable("gui.createcityexpansioncore.world_map.guide.title") : text("title");
        g.drawString(font, fit(font, title, w), x, panel.y() + 11, ACCENT, false);
        g.hLine(x, x + w, top - 7, EDGE);
        g.enableScissor(x, top, x + w, bottom);
        int y = top - scroll;
        if (controls) {
            y = paragraph(g, font, text("shortcuts"), x, y, w, ACCENT);
            y = paragraph(g, font, Component.translatable("gui.createcityexpansioncore.world_map.guide.text"),
                    x, y + 8, w, TEXT);
        } else {
            diagram(g, font, x, y);
            int next = step(g, font, "choose", x + 62, y, w - 62);
            y = Math.max(y + 52, next) + 7;
            y = step(g, font, "select", x, y, w) + 7;
            y = step(g, font, "confirm", x, y, w) + 6;
            y = paragraph(g, font, status(market), x, y, w, ACCENT) + 6;
            y = paragraph(g, font, text("release"), x, y, w, WARNING);
        }
        g.disableScissor();
        int overflow = Math.max(0, y + scroll - bottom);
        if (overflow > 0) {
            int height = bottom - top;
            int thumb = Math.max(8, height * height / (height + overflow));
            int start = top + (height - thumb) * Math.min(scroll, overflow) / overflow;
            g.fill(panel.right() - 9, top, panel.right() - 7, bottom, EDGE);
            g.fill(panel.right() - 9, start, panel.right() - 7, start + thumb, ACCENT);
        }
        return overflow;
    }

    private static int step(GuiGraphics g, Font font, String key, int x, int y, int width) {
        int body = paragraph(g, font, text(key + ".title"), x, y, width, ACCENT);
        return paragraph(g, font, text(key), x, body + 3, width, TEXT);
    }

    private static int paragraph(GuiGraphics g, Font font, Component text, int x, int y, int width, int color) {
        for (var line : font.split(text, width)) {
            g.drawString(font, line, x, y, color, false);
            y += font.lineHeight + 1;
        }
        return y;
    }

    private static void diagram(GuiGraphics g, Font font, int x, int y) {
        for (int row = -1; row <= 1; row++) {
            for (int col = -1; col <= 1; col++) {
                int left = x + (col + 1) * 18, top = y + (row + 1) * 18;
                int distance = Math.abs(row) + Math.abs(col);
                int color = distance == 0 ? POSITIVE : distance == 1 ? ACCENT : MUTED;
                g.fill(left, top, left + 16, top + 16, distance == 0 ? 0xff314733 : INSET);
                g.renderOutline(left, top, 16, 16, distance == 2 ? EDGE : color);
                g.drawCenteredString(font, distance == 0 ? "◆" : distance == 1 ? "+" : "×",
                        left + 8, top + 4, color);
            }
        }
    }
}
