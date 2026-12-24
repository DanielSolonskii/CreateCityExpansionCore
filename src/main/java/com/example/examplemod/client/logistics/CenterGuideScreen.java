package com.example.examplemod.client.logistics;

import com.example.examplemod.client.CommunityFx;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

import static com.example.examplemod.client.logistics.LogisticsSkin.*;

/** Field guide. The six chapters are directly addressable from the workbench and the selected object. */
public final class CenterGuideScreen extends Screen implements CenterResponseScreen {
    private static final int[] SYMBOL = {6, 7, 4, 5, 2, 23};
    private static final String[][] PARTS = {
            {"minecraft:gold_ingot","minecraft:map","createcityexpansioncore:cargo_pickup"},
            {"create:packager","createcityexpansioncore:cargo_router","createcityexpansioncore:cargo_pickup"},
            {"createcityexpansioncore:cargo_router","create:brown_postbox","create:track_station"},
            {"minecraft:barrel","create:packager","createcityexpansioncore:cargo_router"},
            {"create:track_station","create:controls","create:brown_postbox"},
            {"createcityexpansioncore:cargo_ticker","create:track","minecraft:emerald"}
    };
    private final Map<String, ItemStack> items = new HashMap<>();
    private final LogisticsCenterScreen parent;
    private final Screen origin;
    private final boolean replay;
    private int step, left, top, panelWidth, panelHeight, textScroll, textHeight, textViewport;
    private long changed = net.minecraft.Util.getMillis();

    public CenterGuideScreen(LogisticsCenterScreen parent) {
        this(parent, !LogisticsTutorial.shouldOpen());
    }

    public CenterGuideScreen(LogisticsCenterScreen parent, boolean replay) {
        this(parent, parent, replay ? 0 : LogisticsTutorial.step(), replay);
    }

    private CenterGuideScreen(LogisticsCenterScreen parent, Screen origin, int chapter, boolean replay) {
        super(tr("guide.title"));
        this.parent = parent;
        this.origin = origin;
        this.step = chapter;
        this.replay = replay;
    }

    static CenterGuideScreen forSection(LogisticsCenterScreen parent, int section, String intent) {
        return new CenterGuideScreen(parent, parent, CargoJourney.section(section, intent), true);
    }

    static CenterGuideScreen forDetails(LogisticsCenterScreen parent, Screen origin, String kind) {
        return new CenterGuideScreen(parent, origin, CargoJourney.details(kind), true);
    }

    private static Component chapter(int i, String key) {
        return tr("guide.page." + i + "." + key);
    }

    @Override protected void init() {
        panelWidth = Math.min(670, width - 18);
        panelHeight = Math.min(375, height - 14);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        int footer = top + panelHeight - 33;
        int tab = (panelWidth - 16) / LogisticsTutorial.STEPS;
        for (int i = 0; i < LogisticsTutorial.STEPS; i++) {
            int chapter = i;
            var caption = tr("journey.tab." + i);
            addRenderableWidget(new ActionButton(left + 10 + i * tab, top + 32, tab - 4, 23,
                    tab < 93 ? Component.empty() : caption, () -> move(chapter - step), SYMBOL[i])
                    .tab().selected(i == step).hint(chapter(i, "title")).narration(caption));
        }
        var motion = addRenderableWidget(new ActionButton(left + panelWidth - 36, top + 7, 26, 18,
                Component.literal(reducedMotion() ? "=" : "≈"), () -> {
                    boolean reduced = !reducedMotion();
                    CommunityFx.reduced = reduced;
                    CommunityFx.save();
                    LogisticsTutorial.setReducedMotion(reduced);
                    rebuildWidgets();
                }));
        motion.hint(tr(reducedMotion() ? "guide.motion_reduced" : "guide.motion_full")).narration(tr("guide.motion"));
        int close = Math.min(108, (panelWidth - 32) / 3);
        addRenderableWidget(new ActionButton(left + 10, footer, close, 23, tr(replay ? "back" : "guide.skip"), this::onClose, 18));
        int next = Math.min(127, (panelWidth - 32) / 3);
        if (step == 2 || step == 3)
            addRenderableWidget(CargoPonder.button(left + close + 16, footer, Math.min(145,panelWidth - close - next - 32), 23, step == 3));
        var proceed = addRenderableWidget(new ActionButton(left + panelWidth - next - 10, footer, next, 23,
                tr(step == LogisticsTutorial.STEPS - 1 ? "guide.done" : "guide.next"), this::advance, 19).primary());
        setInitialFocus(proceed);
    }

    private void advance() {
        if (step == LogisticsTutorial.STEPS - 1) {
            if (!replay) LogisticsTutorial.complete();
            minecraft.setScreen(origin);
        } else move(1);
    }

    private void move(int direction) {
        int value = Math.clamp(step + direction, 0, LogisticsTutorial.STEPS - 1);
        if (step == value) return;
        step = value;
        textScroll = 0;
        changed = net.minecraft.Util.getMillis();
        if (!replay) LogisticsTutorial.progress(step);
        rebuildWidgets();
    }

    @Override public void tick() { super.tick(); parent.tick(); }
    @Override public void accept(CompoundTag data) { parent.accept(data); }

    @Override public Component getNarrationMessage() {
        return title.copy().append(". ").append(chapter(step,"title")).append(". ")
                .append(chapter(step,"body")).append(". ").append(chapter(step,"tip"));
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partialTick) {
        boolean reduced = reducedMotion();
        long now = net.minecraft.Util.getMillis();
        background(g, width, height);
        surface(g, left, top, panelWidth, panelHeight, 0xff25231f);
        icon(g, left + 12, top + 9, 15, ACCENT);
        g.drawString(font, fit(title.getString(), panelWidth - 141), left + 34, top + 12, BRASS, false);
        var count = Component.translatable("ccec.center.guide.step", step + 1, LogisticsTutorial.STEPS);
        g.drawString(font, count, left + panelWidth - 45 - font.width(count), top + 12, MUTED, false);
        int start = top + 64, bottom = top + panelHeight - 41;
        boolean wide = panelWidth >= 525 && panelHeight >= 280;
        int diagramWidth = wide ? 164 : panelWidth - 24;
        int diagramHeight = wide ? bottom - start : panelHeight >= 295 ? 48 : 0;
        int x = left + 14, w = panelWidth - 32 - (wide ? diagramWidth + 12 : 0);
        if (diagramHeight > 0) diagram(g, wide ? left + panelWidth - diagramWidth - 12 : left + 12,
                start, diagramWidth, diagramHeight, now, reduced);
        if (!wide && diagramHeight > 0) start += diagramHeight + 8;
        textViewport = bottom - start;
        int y = start - textScroll;
        g.enableScissor(x, start, x + w, bottom);
        Component heading = chapter(step, "title");
        g.drawWordWrap(font, heading, x, y, w, TEXT);
        y += font.wordWrapHeight(heading,w) + 10;
        String[] parts = chapter(step, "body").getString().split("\\n");
        for (int i = 0; i < parts.length; i++) {
            var line = Component.literal(parts[i]);
            if (parts.length > 1) {
                g.drawString(font, Integer.toString(i + 1), x + 3, y, BRASS, false);
                g.drawWordWrap(font, line, x + 19, y, w - 19, MUTED);
                y += font.wordWrapHeight(line, w - 19) + 8;
            } else {
                g.drawWordWrap(font, line, x, y, w, MUTED);
                y += font.wordWrapHeight(line,w) + 8;
            }
        }
        var tip = chapter(step, "tip");
        int h = font.wordWrapHeight(tip,w - 14);
        g.fill(x, y, x + 2, y + h, TEAL);
        g.drawWordWrap(font, tip, x + 9, y, w - 14, TEAL);
        textHeight = y + h + 4 + textScroll - start;
        g.disableScissor();
        textScroll = Math.min(textScroll, CenterPresentation.scrollLimit(textHeight, textViewport));
        if (textHeight > textViewport) {
            int thumb = Math.max(8, textViewport * textViewport / textHeight);
            int thumbY = start + (textViewport - thumb) * textScroll / (textHeight - textViewport);
            g.fill(x + w + 4, thumbY, x + w + 6, thumbY + thumb, TEAL);
        }
        super.render(g, mx, my, partialTick);
    }

    private void diagram(GuiGraphics g, int x, int y, int w, int h, long now, boolean reduced) {
        surface(g,x,y,w,h,0xff1d1b18);
        boolean vertical = h >= 110;
        int offset = vertical ? h / 6 : w / 6;
        int length = (vertical ? h : w) / 3;
        float phase = reduced ? 0 : (now - changed) % 3200 / 1600f;
        for (int i = 0; i < 2; i++) {
            int from = offset + length * i;
            if (vertical) g.vLine(x + 24, y + from + 15, y + from + length - 15, EDGE);
            else g.hLine(x + from + 16, x + from + length - 16, y + h / 2, EDGE);
            if (!reduced && phase >= i && phase < i + 1) {
                int pos = from + 16 + Math.round((length - 32) * (phase - i));
                int px = x + (vertical ? 24 : pos), py = y + (vertical ? pos : h / 2);
                g.fill(px-2,py-2,px+2,py+2,BRASS);
            }
        }
        for (int i = 0; i < 3; i++) {
            int cx = x + (vertical ? 24 : offset + i*length), cy = y + (vertical ? offset + i*length : h/2);
            var stack = items.computeIfAbsent(PARTS[step][i], key -> new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(key))));
            if (stack.isEmpty()) icon(g, cx - 7, cy - 7, SYMBOL[step], BRASS);
            else {
                g.pose().pushPose();
                g.pose().translate(cx - 12, cy - 12, 0);
                g.pose().scale(1.5f,1.5f,1);
                g.renderItem(stack,0,0);
                g.pose().popPose();
            }
            if (vertical) {
                var label = tr("journey.node." + step + "." + i);
                int labelWidth = w - 54;
                g.drawWordWrap(font,label,cx + 21,cy - font.wordWrapHeight(label,labelWidth)/2,labelWidth,TEXT);
            }
        }
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        textScroll = Math.clamp(textScroll - (int)(vertical * 20), 0, CenterPresentation.scrollLimit(textHeight, textViewport));
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key >= 266 && key <= 269) {
            int limit = CenterPresentation.scrollLimit(textHeight, textViewport);
            textScroll = key == 268 ? 0 : key == 269 ? limit
                    : Math.clamp(textScroll + (key == 267 ? 1 : -1) * Math.max(20, textViewport - 12), 0, limit);
            return true;
        }
        if (key == 262) { move(1); return true; }
        if (key == 263) { move(-1); return true; }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void onClose() {
        if (!replay) LogisticsTutorial.dismiss();
        minecraft.setScreen(origin);
    }
    @Override public boolean isPauseScreen() { return false; }
}
