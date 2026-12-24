package com.example.examplemod.client.screen;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import static com.example.examplemod.client.screen.CommunityPalette.*;

final class ReleaseNewsScreen extends Screen {
    private static final int HEADER = 56, FOOTER = 38, PADDING = 16;
    private static final WarMotion.Mark[] SIGNS={WarMotion.Mark.SWORDS,WarMotion.Mark.SHIELD,
            WarMotion.Mark.FLAG,WarMotion.Mark.TARGET,WarMotion.Mark.LOCK,WarMotion.Mark.MEDAL,
            WarMotion.Mark.RESTORE,WarMotion.Mark.LINK};
    private final ReleaseNews issue;
    private final Runnable acknowledge;
    private final List<Row> rows = new ArrayList<>();
    private int x, y, w, viewport, content, scroll;

    private record Row(List<FormattedCharSequence> heading,
                       List<FormattedCharSequence> body, int height) {}

    private static boolean russian() {
        return Minecraft.getInstance().getLanguageManager().getSelected().equals("ru_ru");
    }

    ReleaseNewsScreen(ReleaseNews issue, Runnable acknowledge) {
        super(Component.literal(issue.title().forLanguage(russian())));
        this.issue = issue;
        this.acknowledge = acknowledge;
    }

    @Override protected void init() {
        w = Math.min(406, width - 16);
        x = (width - w) / 2;
        rows.clear();
        content = 0;
        for (var section : issue.sections()) {
            var heading = font.split(Component.literal(section.heading().forLanguage(russian())), w - 2 * PADDING-25);
            var body = font.split(Component.literal(section.body().forLanguage(russian())), w - 2 * PADDING);
            int height = 18 + (heading.size() + body.size()) * (font.lineHeight + 3);
            rows.add(new Row(heading, body, height));
            content += height;
        }
        viewport = Math.max(1, Math.min(content, height - HEADER - FOOTER - 16));
        y = (height - HEADER - viewport - FOOTER) / 2;
        scroll = Math.min(scroll, content - viewport);
        var close = Component.translatable("gui.createcityexpansioncore.onboarding.close");
        addRenderableWidget(new GuideButton(x + w - 28, y + 8, 20, 20, close, GuideButton.Symbol.CLOSE, this::onClose));
        int span=(w-30)/2;
        addRenderableWidget(new GuideButton(x+12,y+HEADER+viewport+8,span,22,WarScreen.tr("title"),
                GuideButton.Symbol.MAP,()->{
                    acknowledge.run();
                    minecraft.setScreen(new WarScreen(null));
                }));
        addRenderableWidget(new GuideButton(x+w-12-span,y+HEADER+viewport+8,span,22,close,GuideButton.Symbol.PLAY,this::onClose));
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        int top = y + HEADER, bottom = top + viewport;
        g.fill(0, 0, width, height, SCRIM);
        int right = x + w;
        WorldMapChrome.dispatchPanel(g, x, y, w, HEADER + viewport + FOOTER);
        WorldMapChrome.rounded(g, x + 1, y + 1, w - 2, HEADER - 1, 5, SELECTED);
        g.fillGradient(x + 1, y + 6, right - 1, top, 0x00191815, 0xB0191815);
        g.fill(x + 1, top - 1, right - 1, top, PRIMARY_EDGE);
        g.drawString(font, russian() ? "НОВОСТИ СЕРВЕРА" : "SERVER NEWS", x + PADDING, y + 11, ACCENT, false);
        WarMotion.banner(g,right-60,y+16,WarFeedback.MINT,true);
        int titleWidth = w - PADDING - 69;
        float scale = Mth.clamp((float) titleWidth / Math.max(1, font.width(title)), 1f, 2f);
        g.pose().pushPose();
        g.pose().translate(x + PADDING, y + 36 - font.lineHeight * scale / 2, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, WorldMapChrome.fit(font, title, (int) (titleWidth / scale)), 0, 0, TEXT, false);
        g.pose().popPose();

        g.enableScissor(x + 1, top, x + w - 1, bottom);
        int rowY = top - scroll;
        int section=0;
        for (var row : rows) {
            var mark=SIGNS[section++ % SIGNS.length];
            if (rowY < bottom && rowY + row.height > top) {
                if (rowY > top) g.fill(x + PADDING, rowY, right - PADDING, rowY + 1, EDGE);
                int lineY = rowY + 10;
                WarMotion.draw(g,mark,x+PADDING+8,lineY+4);
                for (var line : row.heading) {
                    g.drawString(font, line, x + PADDING + 23, lineY, ACCENT, false);
                    lineY += font.lineHeight + 3;
                }
                for (var line : row.body) {
                    g.drawString(font, line, x + PADDING, lineY + 3, TEXT, false);
                    lineY += font.lineHeight + 3;
                }
            }
            rowY += row.height;
        }
        g.disableScissor();
        if (viewport < content) {
            int thumb = Math.max(8, viewport * viewport / content);
            int start = top + (viewport - thumb) * scroll / (content - viewport);
            g.fill(right - 6, top, right - 3, bottom, INSET);
            g.fill(right - 6, start, right - 3, start + thumb, ACCENT);
        }
        g.fill(x + 1, bottom, right - 1, bottom + 1, EDGE);
        for (var widget : renderables) widget.render(g, mx, my, partial);
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        scroll = Mth.clamp(scroll - (int) Math.round(dy * 24), 0, content - viewport);
        return true;
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        switch (key) {
            case GLFW.GLFW_KEY_PAGE_UP -> scroll = Math.max(0, scroll - viewport);
            case GLFW.GLFW_KEY_PAGE_DOWN -> scroll = Math.min(content - viewport, scroll + viewport);
            default -> { return super.keyPressed(key, scanCode, modifiers); }
        }
        return true;
    }

    @Override public void tick() {
        // An interruption must not mark the issue as read.
        if (ReleaseNewsClient.unsafe(minecraft)) minecraft.setScreen(null);
    }

    @Override public void onClose() {
        acknowledge.run();
        super.onClose();
    }

    @Override public boolean isPauseScreen() { return false; }
}
