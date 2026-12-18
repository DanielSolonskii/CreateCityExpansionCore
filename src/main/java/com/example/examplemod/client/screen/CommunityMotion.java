package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;

final class CommunityMotion {
    private CommunityMotion() {}

    static void animate(GuiGraphics g, SocialHubIcons.Icon icon, int x, int y, float amount) {
        if (CommunityFx.reduced || amount < .001f) return;
        float lift = (float) Math.sin(Math.PI * amount);
        float angle = 0, dx = 0, dy = 0;
        switch (icon) {
            case SETTINGS, REFRESH -> angle = 60 * amount;
            case NOTIFICATIONS -> angle = 20 * (float) Math.sin(2 * Math.PI * amount);
            case CHAT_SEND -> { dx = 2 * amount; dy = -2 * amount; }
            case NEXT, CHEVRON, TRANSFER -> dx = 2 * amount;
            case CHAT_BACK -> dx = -2 * amount;
            case EXPAND -> dy = 2 * amount;
            case COLLAPSE -> dy = -2 * amount;
            case FRIENDS, GIFT, HOME, CITY -> dy = -2 * lift;
            case BANK -> dy = -lift;
            default -> { angle = -12 * lift; dy = -lift; }
        }
        var pose = g.pose();
        float cx = x + 8, cy = y + (icon == SocialHubIcons.Icon.NOTIFICATIONS ? 4 : 8);
        pose.translate(cx + dx, cy + dy, 0);
        if (angle != 0) pose.mulPose(Axis.ZP.rotationDegrees(angle));
        float scale = 1 + .12f * amount;
        pose.scale(scale, scale, 1);
        pose.translate(-cx, -cy, 0);
    }

    // One half-turn between identical stamped faces, then a short sweep of reflected light.
    static void coin(GuiGraphics g, int x, int y) {
        long phase = CommunityFx.reduced ? 0 : Util.getMillis() % 4200;
        double turn = Math.PI * Math.min(1, phase / 850.0);
        int radius = (int) Math.round(7 * Math.abs(Math.cos(turn)));
        int edge = (int) Math.round(3 * Math.sin(turn));
        int side = phase < 425 ? 1 : -1;
        int center = x + 8 - side * (edge / 2);
        int shine = phase >= 900 && phase < 1350 ? (int) ((phase - 900) / 20) - 11 : -20;
        for (int row = 0; row < 14; row++) {
            int inset = switch (Math.min(row, 13 - row)) {
                case 0 -> 4;
                case 1 -> 2;
                case 2, 3 -> 1;
                default -> 0;
            };
            int half = Math.round(radius * (7 - inset) / 7f);
            int l = center - half, r = center + half, top = y + row + 1;
            if (edge > 0) {
                int start = side > 0 ? r : l - edge;
                g.fill(start, top, start + edge, top + 1, row % 3 == 1 ? 0xfff8b745 : 0xffad5c1e);
            }
            if (half == 0) continue;
            g.fill(l, top, r, top + 1, row < 7 ? 0xffffe796 : 0xffc97a24);
            if (row > 0 && row < 13 && half > 1) {
                g.fill(l + 1, top, r - 1, top + 1, row < 7 ? 0xffdc8824 : 0xffffcf50);
                if (row >= 2 && row < 12 && half > 2)
                    g.fill(l + 2, top, r - 2, top + 1, row < 6 ? 0xffffdf69 : 0xffffb933);
            }
            int glint = center + shine + (6 - row) / 2;
            if (glint >= l && glint < r) g.fill(glint, top, Math.min(glint + 2, r), top + 1, 0xfffff7c7);
        }
        if (radius >= 4) {
            int w = radius - 4 + 1;
            int ink = 0xff884415;
            g.fill(center - w + 1, y + 5, center + w - 1, y + 6, ink);
            g.fill(center - w, y + 6, center - w + 2, y + 10, ink);
            g.fill(center - w + 1, y + 10, center + w - 1, y + 11, ink);
        }
    }
}
