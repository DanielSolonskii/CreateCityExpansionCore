package com.example.examplemod.client.screen;

import com.example.examplemod.client.BankClient;
import com.example.examplemod.client.CommunityFx;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import static com.example.examplemod.client.screen.WorldMapChrome.*;

/** Only decoration moves. Account figures, focus and click targets always match the current snapshot. */
final class BankMotion {
    private long opened = Util.getMillis(), changed, confirmed;
    private long delta;
    private int currentSlot;
    private final CommunityUnderline indicator = new CommunityUnderline();
    final SocialHubIcons.HoverMotion tabHover = new SocialHubIcons.HoverMotion();

    void select(int slot) {
        currentSlot = slot;
        opened = Util.getMillis();
        delta = 0;
    }

    void balance(long before, long after) {
        if (after == before) return;
        changed = Util.getMillis();
        delta = after - before;
    }

    void confirm() { confirmed = Util.getMillis(); }

    void underline(GuiGraphics g, CommunityV2Layout layout, int count) {
        var to = layout.tab(currentSlot, count);
        indicator.draw(g, to.x() + 8, to.bottom() - 1, to.width() - 16);
    }

    void seal(GuiGraphics g, int x, int y) {
        long age = Util.getMillis() - confirmed;
        int length = (int) (90 * CommunityFx.ease(age / 270.0));
        g.fill(x - length, y, x + length, y + 1, ACCENT);
        coin(g, x - 8, y - 3);
    }

    void treasury(GuiGraphics g, Font font) {
        long now = Util.getMillis();
        long age = now - (delta == 0 ? opened : changed);
        boolean still = CommunityFx.reduced;
        rounded(g, 344, 58, 76, 5, 2, 0x60301b0a);
        for (int i = 0; i < 3; i++) {
            int height = i == 1 ? 7 : i == 0 ? 4 : 3;
            int x = 349 + i * 23;
            for (int j = 0; j < height; j++) {
                long time = age - i * 65L - j * 36L;
                if (!still && time < 0 && delta == 0) continue;
                int rise = 0;
                if (!still && (delta == 0 || j == height - 1)) {
                    double t = Math.clamp(time / 300.0, 0, 1);
                    rise = (int) Math.round(delta < 0 ? 10 * Math.sin(Math.PI * t)
                            : 12 * (1 - t * t) * (1 - t));
                }
                coin(g, x, 54 - j * 4 - rise);
            }
        }
        if (still) return;
        // A short glint travels across the rim, then rests.
        long phase = age % 4300;
        if (phase < 1250) {
            int x = 349 + (int) (phase * 68 / 1250);
            g.fill(x, 65, x + 5, 66, 0xffffce83);
            int size = (int) (4 * Math.sin(Math.PI * phase / 1250));
            if (size > 0) {
                g.fill(393 - size, 24, 394 + size, 25, 0xffffefb2);
                g.fill(393, 24 - size, 394, 25 + size, 0xffffefb2);
            }
        }
        if (delta != 0 && age < 2300) {
            String amount = (delta > 0 ? "+" : "") + BankClient.money(delta) + " CR";
            int alpha = Math.clamp((int) ((2300 - age) * 255 / 400), 5, 255);
            int color = delta > 0 ? 0xbadb92 : 0xffce83;
            g.drawString(font, fit(font, Component.literal(amount), 119), 220,
                    45 + (int) (8 * (1 - CommunityFx.ease(age / 400.0))), alpha << 24 | color, false);
        }
    }

    static void flow(GuiGraphics g, int y, boolean active) {
        SocialHubIcons.Icon.CHEVRON.draw(g, 302, y + 21, true, 0);
        if (!active || CommunityFx.reduced) return;
        double phase = (Util.getMillis() % 1600) / 1200.0;
        if (phase > 1) return;
        int x = 291 + (int) (23 * phase);
        int lift = (int) (10 * 4 * phase * (1 - phase));
        coin(g, x, y + 17 - lift);
    }

    private static void coin(GuiGraphics g, int x, int y) {
        rounded(g, x, y, 16, 7, 2, 0xff8c5124);
        g.fill(x + 1, y + 2, x + 15, y + 5, 0xffd48a39);
        g.fill(x + 3, y + 3, x + 5, y + 6, 0xffffd477);
        g.fill(x + 11, y + 3, x + 12, y + 6, 0xffaf682a);
        rounded(g, x, y, 16, 4, 2, 0xffffcc65);
        g.fill(x + 3, y, x + 10, y + 1, 0xffffefb2);
        g.fill(x + 5, y + 2, x + 12, y + 3, 0xffdc933c);
    }
}
