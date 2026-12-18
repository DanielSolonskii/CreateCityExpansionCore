package com.example.examplemod.client.screen;

import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.CityWorldMapSession;
import com.example.examplemod.client.cutscene.CutsceneCatalogClient;
import com.example.examplemod.client.journey.JourneyClient;
import com.example.examplemod.client.journey.JourneyScreen;
import com.example.examplemod.client.quests.QuestWorkshopScreen;
import com.example.examplemod.journey.JourneyRequestPayload;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import static com.example.examplemod.client.screen.WorldMapChrome.ACCENT;
import static com.example.examplemod.client.screen.WorldMapChrome.EDGE;
import static com.example.examplemod.client.screen.WorldMapChrome.INSET;
import static com.example.examplemod.client.screen.WorldMapChrome.MUTED;
import static com.example.examplemod.client.screen.WorldMapChrome.RAISED;
import static com.example.examplemod.client.screen.WorldMapChrome.TEXT;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

public final class TabletScreen extends Screen implements CutsceneCatalogClient.Host {
    private static final int FRAME_WIDTH = 370;
    private static final int FRAME_HEIGHT = 240;
    private static final int BEZEL = 14;
    private static final int GAP = 8;
    private static final int CASE = 0xFF2C2824;
    private static final int CASE_EDGE = 0xFF8C6C4C;
    private static final int DISPLAY = CommunityPalette.INSET;
    private static final int CATALOG_ROW = 23;

    private enum Page {
        HOME("home"), QUESTS("quests"), CUTSCENES("cutscenes");

        final String key;

        Page(String key) {
            this.key = key;
        }
    }

    private enum AppIcon {
        NONE(null), MAP(SocialHubIcons.Icon.CITY), COMMUNITY(SocialHubIcons.Icon.FRIENDS),
        BANK(SocialHubIcons.Icon.BANK), KNOWLEDGE(null), JOURNAL(SocialHubIcons.Icon.PROJECTS),
        WORKSHOP(SocialHubIcons.Icon.SETTINGS);

        private final SocialHubIcons.Icon glyph;

        AppIcon(SocialHubIcons.Icon glyph) {
            this.glyph = glyph;
        }

        void draw(GuiGraphics graphics, int x, int y, boolean highlighted) {
            if (this == KNOWLEDGE) {
                KnowledgeChrome.brainMark(graphics, x - 3, y + 1, 23, 15);
            } else {
                glyph.draw(graphics, x, y, highlighted, 0);
            }
        }
    }

    private final Screen inventory;
    private final CutsceneCatalogClient catalog = new CutsceneCatalogClient(false, this::rebuildWidgets);
    private Page page = Page.HOME;
    private int left;
    private int top;
    private int frameWidth;
    private int frameHeight;

    TabletScreen(Screen inventory) {
        super(text("title"));
        this.inventory = inventory;
    }

    @Override
    protected void init() {
        frameWidth = Math.min(FRAME_WIDTH, width - 12);
        frameHeight = Math.min(FRAME_HEIGHT, height - 12);
        left = (width - frameWidth) / 2;
        top = (height - frameHeight) / 2;

        int contentX = left + BEZEL + GAP;
        int contentWidth = frameWidth - 2 * (BEZEL + GAP);
        int backWidth = font.width(text("back")) + 18;
        int cardWidth = (contentWidth - GAP) / 2;
        int firstRow = top + BEZEL + 61;
        int cardHeight = (top + frameHeight - BEZEL - GAP - firstRow - GAP) / 2;
        int secondColumn = contentX + cardWidth + GAP;
        int secondRow = firstRow + cardHeight + GAP;

        addRenderableWidget(new TabletControl(contentX + contentWidth - backWidth, top + BEZEL + GAP,
                backWidth, 20, text("back"), Component.empty(), AppIcon.NONE, this::onClose));
        addNavigation(contentX, top + BEZEL + 34, contentWidth);
        switch (page) {
            case HOME -> {
                addApp(contentX, firstRow, cardWidth, cardHeight, "map", AppIcon.MAP, this::openMap);
                addApp(secondColumn, firstRow, cardWidth, cardHeight, "community", AppIcon.COMMUNITY,
                        () -> CommunityScreen.open(this));
                addApp(contentX, secondRow, cardWidth, cardHeight, "bank", AppIcon.BANK,
                        () -> BankScreen.open(this, null));
                addApp(secondColumn, secondRow, cardWidth, cardHeight, "guide", AppIcon.KNOWLEDGE,
                        () -> KnowledgeBaseScreen.open(this));
            }
            case QUESTS -> {
                addApp(contentX, firstRow, cardWidth, cardHeight, "journal", AppIcon.JOURNAL,
                        this::openJournal);
                addApp(secondColumn, firstRow, cardWidth, cardHeight, "workshop", AppIcon.WORKSHOP,
                        () -> minecraft.setScreen(new QuestWorkshopScreen(this)));
            }
            case CUTSCENES -> addCutscenes(contentX, firstRow, contentWidth);
        }
    }

    private void addNavigation(int x, int y, int width) {
        int available = width - 2 * GAP;
        Page[] pages = Page.values();
        for (int i = 0; i < pages.length; i++) {
            Page destination = pages[i];
            int start = i * available / pages.length;
            int buttonWidth = (i + 1) * available / pages.length - start;
            var button = new TabletControl(x + start + i * GAP, y, buttonWidth, 20,
                    text(destination.key), Component.empty(), AppIcon.NONE, () -> {
                        if (page != destination) {
                            if (page == Page.CUTSCENES) catalog.leave();
                            page = destination;
                            rebuildWidgets();
                        }
                    });
            button.selected = page == destination;
            addRenderableWidget(button);
        }
    }

    private void addApp(int x, int y, int width, int height, String key, AppIcon icon, Runnable action) {
        addRenderableWidget(new TabletControl(x, y, width, height, text(key), text(key + ".detail"), icon, action));
    }

    private void openJournal() {
        var connection = minecraft.getConnection();
        if (connection != null && connection.hasChannel(JourneyRequestPayload.TYPE)) {
            JourneyClient.request(JourneyRequestPayload.Action.STATE, "");
        }
        minecraft.setScreen(new JourneyScreen(this, null));
    }

    private void addCutscenes(int x, int y, int width) {
        int footer = top + frameHeight - BEZEL - GAP - 18;
        int rows = Math.max(1, (footer - 13 - y) / CATALOG_ROW);
        catalog.resize(rows);
        boolean enabled = CutsceneCatalogClient.supported() && !catalog.busy();
        for (var entry : catalog.entries().stream().limit(rows).toList()) {
            var label = CutsceneCatalogClient.text("play", entry.id());
            var button = new TabletControl(x, y, width, 20, label, Component.empty(), AppIcon.NONE,
                    () -> catalog.play(entry));
            button.setTooltip(Tooltip.create(label));
            button.active = enabled;
            addRenderableWidget(button);
            y += CATALOG_ROW;
        }
        catalogButton(x, footer, 23, Component.literal("‹"), enabled && catalog.page() > 0, () -> catalog.move(-1));
        catalogButton(x + 78, footer, 23, Component.literal("›"),
                enabled && catalog.page() + 1 < catalog.pages(), () -> catalog.move(1));
        catalogButton(x + width - 78, footer, 78, CutsceneCatalogClient.text("refresh"), enabled, catalog::refresh);
    }

    private void catalogButton(int x, int y, int width, Component label, boolean enabled, Runnable action) {
        var button = new TabletControl(x, y, width, 18, label, Component.empty(), AppIcon.NONE, action);
        button.active = enabled;
        addRenderableWidget(button);
    }

    @Override
    public CutsceneCatalogClient cutsceneCatalog() {
        return catalog;
    }

    @Override
    public void tick() {
        catalog.tick();
    }

    private void openMap() {
        CityPublicDirectory.open(null);
        var map = new PolishedWorldMapScreen(CityWorldMapSession.INSTANCE);
        map.returnToCommunity(this);
        minecraft.setScreen(map);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(inventory);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xb5110f0b);
        rounded(graphics, left, top + 4, frameWidth, frameHeight, 12, 0x80000000);
        rounded(graphics, left, top, frameWidth, frameHeight, 12, CASE_EDGE);
        rounded(graphics, left + 1, top + 1, frameWidth - 2, frameHeight - 2, 11, CASE);
        rounded(graphics, left + BEZEL - 1, top + BEZEL - 1,
                frameWidth - 2 * BEZEL + 2, frameHeight - 2 * BEZEL + 2, 7, EDGE);
        rounded(graphics, left + BEZEL, top + BEZEL,
                frameWidth - 2 * BEZEL, frameHeight - 2 * BEZEL, 6, DISPLAY);
        graphics.hLine(left + BEZEL + GAP, left + frameWidth - BEZEL - GAP - 1, top + BEZEL + 32, EDGE);

        for (int x : new int[]{left + 6, left + frameWidth - 9}) {
            graphics.fill(x, top + 7, x + 3, top + 10, CASE_EDGE);
            graphics.fill(x, top + frameHeight - 10, x + 3, top + frameHeight - 7, CASE_EDGE);
        }
        int center = left + frameWidth / 2;
        rounded(graphics, center - 13, top + frameHeight - 8, 26, 2, 1, CASE_EDGE);

        int titleX = left + BEZEL + GAP;
        int titleY = top + BEZEL + 13;
        drawTabletIcon(graphics, titleX, titleY - 1, ACCENT);
        int titleWidth = frameWidth - 2 * (BEZEL + GAP) - font.width(text("back")) - 42;
        graphics.drawString(font, fit(font, title, titleWidth), titleX + 18, titleY, TEXT, false);

        if (page == Page.CUTSCENES) {
            int footer = top + frameHeight - BEZEL - GAP - 18;
            graphics.drawString(font, fit(font, catalog.status(), frameWidth - 2 * (BEZEL + GAP)),
                    titleX, footer - 11, MUTED, false);
            if (catalog.pages() > 0) graphics.drawCenteredString(font,
                    (catalog.page() + 1) + " / " + catalog.pages(), titleX + 50, footer + 5, MUTED);
        }
    }

    static void drawControl(GuiGraphics graphics, int x, int y, int w, int h, boolean highlighted, boolean enabled) {
        rounded(graphics, x, y, w, h, 5, highlighted && enabled ? ACCENT : EDGE);
        rounded(graphics, x + 1, y + 1, w - 2, h - 2, 4, highlighted && enabled ? RAISED : INSET);
    }

    static void drawTabletIcon(GuiGraphics graphics, int x, int y, int color) {
        graphics.renderOutline(x, y, 12, 10, color);
        graphics.fill(x + 2, y + 2, x + 10, y + 7, color);
        graphics.fill(x + 3, y + 3, x + 9, y + 6, DISPLAY);
    }

    static Component text(String key) {
        return Component.translatable("gui.createcityexpansioncore.tablet." + key);
    }

    private final class TabletControl extends AbstractButton {
        private final Component detail;
        private final AppIcon icon;
        private final Runnable action;
        private boolean selected;

        TabletControl(int x, int y, int width, int height, Component label, Component detail, AppIcon icon, Runnable action) {
            super(x, y, width, height, label);
            this.detail = detail;
            this.icon = icon;
            this.action = action;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int x = getX();
            int y = getY();
            int centerY = y + getHeight() / 2;
            boolean highlighted = isHoveredOrFocused();
            drawControl(graphics, x, y, getWidth(), getHeight(), highlighted || selected, active);
            if (icon == AppIcon.NONE) {
                graphics.drawCenteredString(font, fit(font, getMessage(), getWidth() - 8),
                        x + getWidth() / 2, centerY - 4, selected ? ACCENT : TEXT);
                return;
            }

            rounded(graphics, x + 8, centerY - 13, 26, 26, 4, highlighted ? CASE : RAISED);
            icon.draw(graphics, x + 13, centerY - 8, highlighted);
            int textX = x + 42;
            int textWidth = getWidth() - 50;
            boolean showDetail = getHeight() >= 38 && textWidth >= 48;
            List<FormattedCharSequence> detailLines = showDetail ? font.split(detail, textWidth) : List.of();
            int detailCount = Math.min(2, detailLines.size());
            int titleY = centerY - 4 - detailCount * 5;
            graphics.drawString(font, fit(font, getMessage(), textWidth), textX, titleY, TEXT, false);
            for (int i = 0; i < detailCount; i++) {
                graphics.drawString(font, detailLines.get(i), textX, titleY + 12 + i * font.lineHeight, MUTED, false);
            }
        }
    }
}
