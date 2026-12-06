package com.example.examplemod.client.logistics;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;

/** Native 16-pixel artwork authored for Cargo, arranged in ordinal order in its texture. */
enum LogisticsGlyph {
    OVERVIEW, MAP, TRAIN, RAIL, TERMINAL, WAREHOUSE, MARKET, PARCEL,
    ACCESS, REMOVE, LINK, STATION, COMPANY, WARNING, TARGET, GUIDE,
    REFRESH, SORT, BACK, NEXT, CHECK, SETTINGS, LEDGER, CUSTOMS,
    INFO, SEND, SEARCH, ACTIONS, EQUIPMENT, SCHEDULE, TRANSFER, RECEIVER;

    private static final int SIZE = 16, CELL = 20, COLUMNS = 8, WIDTH = 160, HEIGHT = 80;
    private static final LogisticsGlyph[] BY_TILE = values();
    private static final ResourceLocation ATLAS = ResourceLocation.fromNamespaceAndPath(
            "createcityexpansioncore", "textures/gui/logistics/cargo_icons.png");

    static LogisticsGlyph of(int tile) {
        return tile >= 0 && tile < BY_TILE.length ? BY_TILE[tile] : INFO;
    }

    static LogisticsGlyph forButton(Component label) {
        switch (label.getString()) {
            case "↻" -> { return REFRESH; }
            case "↕" -> { return SORT; }
            case "!" -> { return WARNING; }
            case "?" -> { return GUIDE; }
            case "‹", "←" -> { return BACK; }
            case "›", "→" -> { return NEXT; }
            case "×", "✕" -> { return REMOVE; }
            case "⚙" -> { return SETTINGS; }
        }
        if (label.getContents() instanceof TranslatableContents key) {
            String path = key.getKey().substring(key.getKey().lastIndexOf('.') + 1);
            return switch (path) {
                case "back" -> BACK;
                case "next" -> NEXT;
                case "cancel", "close", "skip" -> REMOVE;
                case "help" -> GUIDE;
                case "motion", "network", "player" -> SETTINGS;
                case "start", "again", "find" -> TARGET;
                case "calculate", "compare", "search" -> SEARCH;
                case "confirm", "confirm_price", "finish" -> CHECK;
                case "map", "open_map", "atlas" -> MAP;
                case "actions" -> ACTIONS;
                case "BUY", "buy", "sell" -> MARKET;
                case "SEND", "send" -> SEND;
                case "explain", "open_linked" -> INFO;
                default -> null;
            };
        }
        return null;
    }

    void draw(GuiGraphics graphics, int x, int y, float hover) {
        int u = ordinal() % COLUMNS * CELL + 2;
        int v = ordinal() / COLUMNS * CELL + 2;
        graphics.pose().pushPose();
        try {
            float scale = 1 + 0.10f * hover;
            if (scale != 1) {
                graphics.pose().translate(x + SIZE / 2f, y + SIZE / 2f, 0);
                graphics.pose().scale(scale, scale, 1);
                graphics.pose().translate(-x - SIZE / 2f, -y - SIZE / 2f, 0);
            }
            graphics.blit(ATLAS, x, y, u, v, SIZE, SIZE, WIDTH, HEIGHT);
        } finally {
            graphics.pose().popPose();
        }
    }
}
