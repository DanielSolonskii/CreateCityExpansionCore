package com.example.examplemod.client.journey;

import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import com.example.examplemod.journey.JourneyModel.Marker;
import com.example.examplemod.journey.JourneyRequestPayload.Action;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static com.example.examplemod.client.journey.JourneyAtlasStyle.*;
import static com.example.examplemod.client.journey.JourneyClient.tr;

/** The top card stays on the current instruction when the player browses places and walks. */
public final class JourneyScreen extends Screen {
    private static final int LIST_TOP = 107, ROW = 40;
    private final Screen parent;
    private final String marker;
    private int page;
    private int tab = 2;
    private String signature = "";
    private List<Entry> items = List.of();

    private record Entry(String id, String title, String detail, Marker place, boolean done, boolean current) {}

    public JourneyScreen(Screen parent,String marker){super(JourneyClient.tr("journal"));this.parent=parent;this.marker=marker;}
    private int left(){return Math.max(8,(width-440)/2);}
    private int panelWidth(){return Math.min(440,width-16);}
    private int rows() { return Math.max(1, (height - LIST_TOP - 35) / ROW); }

    private List<Entry> entries() {
        var result = new ArrayList<Entry>();
        if (tab == 1) {
            for (var chain : JourneyClient.chains) {
                int done = chain.getInt("Done"), total = chain.getInt("Total");
                String id = chain.getString("Id");
                result.add(new Entry(id, chain.getString("Title"), tr("guide.progress", done, total).getString(),
                        null, done >= total, id.equals(JourneyClient.chain)));
            }
        } else {
            for (var place : JourneyClient.markers.values()) {
                boolean visited = JourneyClient.visited.contains(place.id);
                boolean current = place.id.equals(JourneyClient.target) && !JourneyClient.hasAtlasGoal();
                String detail = current ? JourneyClient.navigationDetail(place).getString()
                        : visited ? tr("visited").getString() : place.description;
                result.add(new Entry(place.id, place.title, detail, place, visited, current));
            }
        }
        result.sort(Comparator.comparing(Entry::current).reversed().thenComparing(Entry::done));
        return result;
    }

    private void selectTab(int next) {
        tab = next;
        page = 0;
        rebuildWidgets();
    }

    private void choose(Action action, String id) {
        JourneyClient.request(action, id);
        onClose();
    }

    private void details(String id) {
        minecraft.setScreen(new JourneyDetailScreen(this, id, false));
    }

    @Override protected void init() {
        int x = left(), w = panelWidth(), right = x + w;
        items = entries();
        page = Math.clamp(page, 0, Math.max(0, (items.size() - 1) / rows()));
        int start = page * rows();
        for (int i = start; i < Math.min(items.size(), start + rows()); i++) {
            var entry = items.get(i);
            boolean route = entry.place() == null;
            boolean finished = route && entry.done();
            String label = finished ? "done" : route ? (entry.current() ? "guide.resume" : "start")
                    : entry.current() ? "place" : "track_place";
            addRenderableWidget(button(right - 106, LIST_TOP + (i - start) * ROW + 8, 98, label, () -> {
                if (route) choose(Action.START, entry.id());
                else if (entry.current()) details(entry.id());
                else choose(Action.TRACK_MARKER, entry.id());
            })).active = !finished;
        }
        int bx = right - 132;
        var quest = JourneyHud.currentQuest();
        if (marker != null && JourneyClient.markers.containsKey(marker)) {
            addRenderableWidget(button(bx, 43, 124, "track_place", () -> choose(Action.TRACK_MARKER, marker)));
            addRenderableWidget(button(bx, 68, 124, "guide.read", () -> details(marker)));
        } else if (JourneyClient.hasAtlasGoal()) {
            addRenderableWidget(button(bx, 55, 124, "navigation_cancel", () -> {
                JourneyClient.cancelNavigation();
                rebuildWidgets();
            }));
        } else if (JourneyClient.paused || JourneyClient.serverGuidanceHidden() || JourneyClient.showingGuidance()) {
            boolean resume = JourneyClient.paused || JourneyClient.detour || JourneyClient.serverGuidanceHidden();
            String label = JourneyClient.detour ? "return_to_route" : resume ? "resume" : "pause";
            addRenderableWidget(button(bx, 43, 124, label, () -> {
                if (resume) JourneyClient.request(Action.RESUME, "");
                else JourneyClient.cancelNavigation();
                onClose();
            }));
            if (quest != null || JourneyClient.markers.containsKey(JourneyClient.target)) {
                addRenderableWidget(button(bx, 68, 124, "guide.read", () -> {
                    if (quest != null) minecraft.setScreen(new JourneyDetailScreen(this, quest.getString("Id"), true));
                    else details(JourneyClient.target);
                }));
            }
        }
        addRenderableWidget(button(right - 140, 9, 68, "tab.2", () -> selectTab(2)));
        addRenderableWidget(button(right - 68, 9, 68, "tab.1", () -> selectTab(1)));
        int bottom = height - 29;
        if (items.isEmpty()) {
            addRenderableWidget(button(x, LIST_TOP + 6, w, "first_steps",
                    () -> minecraft.setScreen(new com.example.examplemod.client.screen.OnboardingHelpScreen(this))));
        }
        addRenderableWidget(builder(Component.literal("‹"), b -> { page--; rebuildWidgets(); })
                .bounds(x, bottom, 26, 20).build()).active = page > 0;
        addRenderableWidget(builder(Component.literal("›"), b -> { page++; rebuildWidgets(); })
                .bounds(x + 30, bottom, 26, 20).build()).active = start + rows() < items.size();
        addRenderableWidget(button(right - 86, bottom, 86, "close", this::onClose));
    }

    @Override public void tick() {
        String next = Long.toString(JourneyClient.journalRevision) + JourneyClient.hasAtlasGoal() + JourneyClient.serverGuidanceHidden();
        if (!signature.equals(next)) {
            signature = next;
            rebuildWidgets();
        }
    }

    private void summary(GuiGraphics g, int x, int w) {
        var place = JourneyClient.markers.get(marker != null ? marker : JourneyClient.target);
        var quest = marker == null ? JourneyHud.currentQuest() : null;
        String heading = tr(items.isEmpty() ? "empty" : "guide.ready").getString();
        String action = tr(items.isEmpty() ? "empty_hint" : tab == 1 ? "guide.walks" : "journal_hint").getString();
        int available = w - 24;
        if (JourneyClient.hasAtlasGoal() && marker == null) {
            heading = tr("guide.destination").getString();
            action = JourneyClient.navigationSummary().getString();
            available -= 130;
        } else if (quest != null || place != null || JourneyClient.paused || JourneyClient.serverGuidanceHidden()) {
            heading = quest != null ? quest.getString("Title") : place != null ? place.title : tr("guide.paused").getString();
            action = quest != null ? quest.getString("Description") : place != null ? place.description : "";
            if (JourneyClient.paused || JourneyClient.serverGuidanceHidden()) {
                action = tr("guide.paused").getString() + (action.isBlank() ? "" : " · " + action);
            } else if (action.isBlank() && place != null) action = JourneyClient.navigationDetail(place).getString();
            available -= 130;
        }
        panel(g, x, 35, w, 64);
        String context = "";
        if (quest != null) {
            for (var chain : JourneyClient.chains) {
                if (!JourneyClient.chain.equals(chain.getString("Id"))) continue;
                context = chain.getString("Title") + "   ·   " + tr("guide.step",
                        Math.min(chain.getInt("Done") + 1, chain.getInt("Total")), chain.getInt("Total")).getString();
                break;
            }
        }
        if (!context.isBlank()) g.drawString(font, font.plainSubstrByWidth(context, available), x + 12, 43, BRASS, false);
        int top = context.isBlank() ? 44 : 56;
        g.drawString(font, font.plainSubstrByWidth(heading, available), x + 12, top, TEXT, false);
        var lines = font.split(Component.literal(action), available);
        for (int i = 0; i < Math.min(context.isBlank() ? 3 : 2, lines.size()); i++)
            g.drawString(font, lines.get(i), x + 12, top + 13 + i * 11, MUTED, false);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xed141310);
        int x = left(), w = panelWidth();
        g.drawString(font, font.plainSubstrByWidth(title.getString(), w - 145), x, 15, TEXT, false);
        summary(g, x, w);
        long now = Util.getMillis();
        int start = page * rows();
        for (int i = start; i < Math.min(items.size(), start + rows()); i++) {
            Entry item = items.get(i);
            int y = LIST_TOP + (i - start) * ROW;
            boolean hover = item.place() != null && mx >= x && mx < x + w - 110 && my >= y && my < y + 36;
            LogisticsCommunityChrome.panel(g, x, y, w, 36, item.current() ? 0xff473b2b : hover ? RAISED : SURFACE);
            int tx = x + 11;
            if (item.place() != null) {
                mark(g, x + 21, y + 18, item.place(), item.current(), hover, now, JourneyClient.reduced(), item.done() && !item.current());
                tx += 32;
            }
            int space = x + w - 115 - tx;
            g.drawString(font, font.plainSubstrByWidth(item.title(), space), tx, y + 7, item.current() ? BRASS : TEXT, false);
            String detail = item.detail();
            if (font.width(detail) > space) detail = font.plainSubstrByWidth(detail, space - font.width("…")) + "…";
            g.drawString(font, detail, tx, y + 20, MUTED, false);
        }
        String counter = (page + 1) + " / " + Math.max(1, (items.size() + rows() - 1) / rows());
        if (tab == 2) counter += "   ·   " + tr("guide.visited", JourneyClient.visited.size(), items.size()).getString();
        g.drawString(font, font.plainSubstrByWidth(counter, w - 160), x + 64, height - 23, MUTED, false);
        super.render(g, mx, my, delta);
        int active = x + w - (tab == 2 ? 140 : 68);
        g.fill(active + 6, 27, active + 62, 29, BRASS);
    }

    @Override public boolean isPauseScreen(){return false;}
    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && tab == 2 && mx >= left() && mx < left() + panelWidth() - 110
                && my >= LIST_TOP && my < LIST_TOP + rows() * ROW && (my - LIST_TOP) % ROW < 36) {
            int index = page * rows() + ((int) my - LIST_TOP) / ROW;
            if (index < items.size()) {
                details(items.get(index).id());
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }
    @Override public void onClose(){minecraft.setScreen(parent);}
}
