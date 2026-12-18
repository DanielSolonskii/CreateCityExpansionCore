package com.example.examplemod.client.cutscene;

import com.example.examplemod.client.screen.CommunityPalette;

import com.example.examplemod.cutscene.CutsceneNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static com.example.examplemod.client.cutscene.CutsceneCatalogClient.text;

final class CutsceneCatalogScreen extends Screen implements CutsceneCatalogClient.Host {
    private static final int ROW_TOP = 48;
    private static final int ROW_HEIGHT = 24;
    private final Screen parent;
    private final CutsceneCatalogClient catalog = new CutsceneCatalogClient(true, this::rebuildWidgets);
    private int left;
    private int right;
    private int rows;

    CutsceneCatalogScreen(Screen parent) {
        super(text("title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        left = Math.max(10, (width - 430) / 2);
        right = width - left;
        rows = Math.clamp((height - ROW_TOP - 42) / ROW_HEIGHT, 1, CutsceneNetwork.CATALOG_MAX_ROWS);
        catalog.resize(rows);
        boolean enabled = CutsceneCatalogClient.supported() && !catalog.busy();
        int index = 0;
        for (var entry : catalog.entries().stream().limit(rows).toList()) {
            int y = ROW_TOP + index++ * ROW_HEIGHT;
            Component label = text(entry.ready() ? "unpublish" : "publish", entry.id());
            Button star = addRenderableWidget(CutsceneEditorScreen.button(entry.ready() ? "★" : "☆",
                    right - 28, y + 1, 24, entry.ready(), () -> catalog.mark(entry)));
            star.setTooltip(Tooltip.create(label));
            star.active = enabled;
        }
        int footer = height - 23;
        addRenderableWidget(CutsceneEditorScreen.button("‹", left, footer, 23, false, () -> catalog.move(-1)))
                .active = enabled && catalog.page() > 0;
        addRenderableWidget(CutsceneEditorScreen.button("›", left + 79, footer, 23, false, () -> catalog.move(1)))
                .active = enabled && catalog.page() + 1 < catalog.pages();
        addRenderableWidget(CutsceneEditorScreen.button(text("refresh").getString(), right - 80, footer, 80,
                false, catalog::refresh)).active = enabled;
        addRenderableWidget(CutsceneEditorScreen.button(Component.translatable("gui.back").getString(),
                right - 70, 9, 70, false, this::onClose));
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, CommunityPalette.INSET);
        graphics.drawString(font, title, left, 14, CommunityPalette.TEXT, false);
        graphics.drawString(font, font.plainSubstrByWidth(text("visibility").getString(), right - left),
                left, 32, CommunityPalette.ACCENT, false);
        int index = 0;
        for (var entry : catalog.entries().stream().limit(rows).toList()) {
            int y = ROW_TOP + index++ * ROW_HEIGHT;
            graphics.fill(left, y, right, y + ROW_HEIGHT - 2, CommunityPalette.SURFACE);
            graphics.drawString(font, font.plainSubstrByWidth(entry.id(), right - left - 42),
                    left + 8, y + 7, CommunityPalette.TEXT, false);
        }
        graphics.drawString(font, font.plainSubstrByWidth(catalog.status().getString(), right - left),
                left, height - 37, CommunityPalette.MUTED, false);
        if (catalog.pages() > 0) graphics.drawCenteredString(font,
                (catalog.page() + 1) + " / " + catalog.pages(), left + 51, height - 17, CommunityPalette.MUTED);
    }

    @Override
    public CutsceneCatalogClient cutsceneCatalog() {
        return catalog;
    }

    @Override
    public void tick() {
        catalog.tick();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
