package com.example.examplemod.client.screen;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.presentation.CitySlides;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Drawn once per resource reload, shared by the projector and the editor. */
final class TitleSlide {
    static final int SIZE = 1024;
    private static final ResourceLocation LOGO = ResourceLocation.fromNamespaceAndPath(
            CreateCityExpansionCore.MODID, "textures/gui/launcher-logo.png");
    private static final int BRASS = 0xFFB77C45;
    private static final int GOLD = 0xFFFFB568;

    private TitleSlide() {}

    static void draw(GuiGraphics g, Font font) {
        g.fill(0, 0, SIZE, SIZE, 0xFF171615);
        g.fillGradient(32, 212, 992, 812, 0xFF171615, 0xFF533625);
        skyline(g);
        g.renderOutline(24, 24, 976, 976, BRASS);
        for (int x : new int[]{24, 1000}) {
            for (int y : new int[]{24, 1000}) {
                int dx = x < 512 ? 1 : -1;
                int dy = y < 512 ? 1 : -1;
                g.fill(x, y, x + dx * 92, y + dy * 6, GOLD);
                g.fill(x, y, x + dx * 6, y + dy * 92, GOLD);
                g.fill(x + dx * 18, y + dy * 18, x + dx * 32, y + dy * 32, BRASS);
            }
        }
        for (int y : new int[]{208, 816}) {
            g.fill(64, y - 2, 478, y + 2, BRASS);
            g.fill(546, y - 2, 960, y + 2, BRASS);
            for (int i = -3; i <= 3; i++) {
                int width = 16 - 4 * Math.abs(i);
                g.fill(512 - width, y + i * 4 - 2, 512 + width, y + i * 4 + 2, GOLD);
            }
        }
        headline(g, font, 120);
        headline(g, font, 904);
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        // The visible mark is centred at (154.5, 143.5) inside the original 300 px launcher artwork.
        g.blit(LOGO, 164, 189, 0, 0, 676, 676, 676, 676);
        RenderSystem.disableBlend();
    }

    private static void headline(GuiGraphics g, Font font, int y) {
        String title = CitySlides.COVER.title().getString();
        int tracking = 2;
        int width = font.width(title) + (title.length() - 1) * tracking;
        float scale = Math.min(10f, 786f / width);
        g.pose().pushPose();
        g.pose().translate((SIZE - width * scale) / 2, y - 3.5f * scale, 0);
        g.pose().scale(scale, scale, 1);
        int x = 0;
        for (int i = 0; i < title.length(); i++) {
            String glyph = title.substring(i, i + 1);
            g.drawString(font, glyph, x, 1, 0xFF643D25, false);
            g.drawString(font, glyph, x, 0, i >= 4 && i < 8 ? GOLD : 0xFFFFE9C9, false);
            x += font.width(glyph) + tracking;
        }
        g.pose().popPose();
    }

    private static void skyline(GuiGraphics g) {
        // Stepped roofs and sparse, warm windows along the two sides of the mark.
        int[] heights = {198, 300, 240, 145, 210, 105, 78, 124, 92, 176, 286, 204, 336, 184, 238};
        for (int i = 0; i < heights.length; i++) {
            int x = 32 + 64 * i;
            int top = 812 - heights[i];
            int wall = (i & 1) == 0 ? 0xFF211F1D : 0xFF292320;
            g.fill(x, top, x + 64, 812, wall);
            g.fill(x + 10, top - 14, x + 54, top, wall);
            if (heights[i] >= 280) {
                g.fill(x + 20, top - 28, x + 44, top - 14, wall);
                g.fill(x + 30, top - 72, x + 34, top - 28, wall);
                g.fill(x + 29, top - 78, x + 35, top - 72, BRASS);
            }
            for (int row = 0; top + 28 + row * 22 < 812; row++) {
                for (int col = 0; col < 3; col++) {
                    int wx = x + 12 + col * 16;
                    int wy = top + 16 + row * 22;
                    int light = (i * 13 + row * 7 + col * 3 + row * col) % 11;
                    g.fill(wx, wy, wx + 8, wy + 11, light < 2 ? 0xFF946239 : 0xFF3E3026);
                }
            }
        }
    }
}
