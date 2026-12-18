package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;

/** Tracks the painted position so a second click can redirect a transition mid-flight. */
final class CommunityUnderline {
    private int targetX, targetWidth;
    private float fromX, fromWidth;
    private long started = -1;

    void draw(GuiGraphics graphics, int x, int y, int width) {
        long now = Util.getMillis();
        if (started < 0 || CommunityFx.reduced) {
            fromX = targetX = x;
            fromWidth = targetWidth = width;
            started = now;
        }
        // The leading edge moves first. Both ends converge at the same time.
        double t = Math.clamp((now - started) / 265.0, 0, 1);
        float lead = CommunityFx.ease(t);
        float trail = CommunityFx.ease(t * t);
        boolean rightward = targetX >= fromX;
        float left = fromX + (targetX - fromX) * (rightward ? trail : lead);
        float right = fromX + fromWidth;
        right += (targetX + targetWidth - right) * (rightward ? lead : trail);
        float length = right - left;
        if (targetX != x || targetWidth != width) {
            fromX = left;
            fromWidth = length;
            targetX = x;
            targetWidth = width;
            started = now;
        }
        graphics.fill(Math.round(left), y, Math.round(left + length), y + 2, CommunityStyle.ACCENT);
    }
}
