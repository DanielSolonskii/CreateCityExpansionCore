package com.example.examplemod.client.wardrobe;

import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import com.example.examplemod.wardrobe.WardrobeItem.Rarity;
import com.example.examplemod.wardrobe.WardrobeStyle;
import com.example.examplemod.wardrobe.WardrobeStyle.Entry;
import com.example.examplemod.wardrobe.WardrobeStyle.Slot;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import static com.example.examplemod.wardrobe.WardrobeItem.text;

/** State for the scrollable collection. Selection is local until the screen saves the draft. */
final class StylePicker {
    private static final int ROW = 24;
    private static final ResourceLocation ATLAS = ResourceLocation.fromNamespaceAndPath(
            "createcityexpansioncore", "textures/gui/wardrobe/styles.png");
    private Slot slot;
    private Rarity rarity;
    private int first;
    private List<Entry> entries = filter();
    private int x, y, width, rows;
    private boolean choosingSlot;

    private List<Entry> filter() {
        return WardrobeStyle.CATALOG.stream()
                .filter(e -> e.slot() == slot && (rarity == null || e.rarity() == rarity)).toList();
    }

    Component category() { return slot == null ? text("style.sets") : slot.label(); }
    Component tier() { return rarity == null ? text("style.rarity") : rarity.label(); }
    void categories() { choosingSlot = !choosingSlot; first = 0; }
    void nextRarity() {
        var tiers = Rarity.values();
        rarity = rarity == null ? tiers[0] : rarity.ordinal() + 1 == tiers.length ? null : tiers[rarity.ordinal() + 1];
        choosingSlot = false;
        first = 0;
        entries = filter();
    }

    private int count() { return choosingSlot ? WardrobeStyle.SLOTS.size() + 1 : entries.size(); }
    void scroll(int step) { first = Math.clamp(first + step, 0, Math.max(0, count() - rows)); }

    Entry click(double mx, double my) {
        if (mx < x || mx >= x + width || my < y || my >= y + rows * ROW) return null;
        int i = first + (int)(my-y) / ROW;
        if (i >= count()) return null;
        if (!choosingSlot) return entries.get(i);
        slot = i == 0 ? null : WardrobeStyle.SLOTS.get(i-1);
        choosingSlot = false;
        first = 0;
        entries = filter();
        return null;
    }

    void draw(GuiGraphics g, Font font, WardrobeStyle draft, int left, int top, int right, int bottom, int mx, int my) {
        x = left;
        y = top + 14;
        width = right - left;
        rows = Math.max(1, (bottom-y)/ROW);
        scroll(0);
        int end = Math.min(first + rows, count());
        var label = choosingSlot ? text("style.choose") : category();
        g.drawString(font, label, left, top+1, LogisticsCommunityChrome.ACCENT, false);
        String page = count() == 0 ? "0" : (first + 1) + "–" + end + " / " + count();
        g.drawString(font, page, right - font.width(page), top+1, LogisticsCommunityChrome.MUTED, false);
        if (count() == 0) {
            g.drawWordWrap(font, text("style.no_matches"), left, y+5, width, LogisticsCommunityChrome.MUTED);
            return;
        }
        for (int i = first; i < end; i++) {
            int cy = y + (i-first)*ROW;
            boolean hover = mx >= x && mx < right && my >= cy && my < cy+ROW;
            var entry = choosingSlot ? null : entries.get(i);
            boolean worn = entry != null && draft.has(entry);
            LogisticsCommunityChrome.badge(g, left, cy, width-4, ROW-1,
                    hover ? LogisticsCommunityChrome.RAISED : worn ? 0xff314438 : LogisticsCommunityChrome.SIDEBAR);
            if (choosingSlot) {
                var name = i == 0 ? text("style.sets") : WardrobeStyle.SLOTS.get(i-1).label();
                g.drawString(font, name, left+7, cy+8, LogisticsCommunityChrome.TEXT, false);
                continue;
            }
            int color = 0xFF000000 | entry.rarity().color;
            g.fill(left, cy+3, left+2, cy+ROW-4, color);
            int k = WardrobeStyle.CATALOG.indexOf(entry);
            g.blit(ATLAS, left+4, cy+1, 21, 21, k%16*64, k/16*64, 64, 64, 1024, 1024);
            var name = entry.label().getString();
            g.drawString(font, font.plainSubstrByWidth(name, width-46), left+28, cy+2, LogisticsCommunityChrome.TEXT, false);
            g.drawString(font, entry.rarity().label(), left+28, cy+13, color, false);
            if (worn) g.drawString(font, "✓", right-16, cy+7, 0xFFACEDBB, false);
            if (hover && font.width(name) > width-46) g.renderTooltip(font, entry.label(), mx, my);
        }
        if (rows < count()) {
            int track = rows*ROW, thumb = Math.max(8, track*rows/count());
            int start = y+(track-thumb)*first/(count()-rows);
            g.fill(right-2, start, right, start+thumb, LogisticsCommunityChrome.ACCENT);
        }
    }
}
