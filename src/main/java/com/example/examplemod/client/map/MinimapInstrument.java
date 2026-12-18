package com.example.examplemod.client.map;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;

/** North-up HUD. All distances use the same GUI pixels per block as the terrain projection. */
final class MinimapInstrument {
    private static final int INK = 0xFF141719, BRASS = 0xFFE7B96D, LIGHT = 0xFFFFE6A7;
    private static final int TEXT = 0xFFFAF4E4, EDGE = 0xFF70604A;
    private static final int[] METRES = {5, 10, 20, 25, 50, 100, 200, 250, 500};

    private MinimapInstrument() {}

    static void frame(GuiGraphics g, MinimapLayout.View v) {
        int x = v.frameX(), y = v.frameY(), r = x + v.frameWidth(), b = y + v.frameHeight();
        g.drawManaged(() -> {
            g.fill(x + 2, y + 3, r + 2, b + 2, 0x55000000);
            g.fill(x, y + 2, r, b - 2, 0xF422211E);
            g.fill(x + 2, y, r - 2, y + 2, INK);
            g.fill(x + 2, b - 2, r - 2, b, INK);
            g.renderOutline(x + 1, y + 1, r - x - 2, b - y - 2, EDGE);
            g.fill(x + 3, v.footerY() - 3, r - 3, v.footerY() - 2, EDGE);
            for (int sign : new int[]{-1, 1}) {
                int side = sign < 0 ? x + 1 : r - 2;
                int end = side - 8 * sign;
                g.fill(side, y + 1, end, y + 2, BRASS);
                g.fill(side, y + 2, side + 1, y + 9, BRASS);
                g.fill(side, b - 2, end, b - 1, BRASS);
                g.fill(side, b - 8, side + 1, b - 2, BRASS);
            }
        });
    }

    static void pointer(GuiGraphics g, MinimapLayout.View v, float yaw) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(v.x() + v.size() * .5f, v.y() + v.size() * .5f, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(yaw + 180));
        var matrix = pose.last().pose();
        var vertices = g.bufferSource().getBuffer(RenderType.gui());
        // A translucent view sector behind the two faces of the compass needle.
        vertices.addVertex(matrix, -12, -20, 0).setColor(0x00FFDB8B);
        vertices.addVertex(matrix, -1, 0, 0).setColor(0x95FFDB8B);
        vertices.addVertex(matrix, 1, 0, 0).setColor(0x95FFDB8B);
        vertices.addVertex(matrix, 12, -20, 0).setColor(0x00FFDB8B);
        face(vertices, matrix, -7, -10, 7, 4, INK);
        face(vertices, matrix, 7, -10, 7, 4, INK);
        face(vertices, matrix, -4.8f, -6.5f, 4.7f, 2.2f, TEXT);
        face(vertices, matrix, 4.8f, -6.5f, 4.7f, 2.2f, BRASS);
        pose.popPose();
    }

    private static void face(VertexConsumer out, Matrix4f m, float x, float tip, float tail, float notch, int color) {
        out.addVertex(m, 0, tip, 0).setColor(color);
        out.addVertex(m, Math.min(0,x), x < 0 ? tail : notch, 0).setColor(color);
        out.addVertex(m, Math.max(0,x), x > 0 ? tail : notch, 0).setColor(color);
        out.addVertex(m, 0, tip, 0).setColor(color);
    }

    static int scaleMetres(double zoom, int available) {
        int best = METRES[0];
        for (int metres : METRES) {
            if (metres * zoom > available) break;
            best = metres;
        }
        return best;
    }

    static void readout(GuiGraphics g, MinimapLayout.View v, Font font, BlockPos pos, double zoom) {
        int x = v.x(), right = x + v.size(), mid = x + v.size() / 2, y = v.footerY();
        int top = v.y(), cy = top + v.size() / 2;
        g.drawManaged(() -> {
            // The north tab sits above the terrain so it cannot hide a route at the edge.
            g.fill(mid - 10, top - 8, mid + 10, top, INK);
            g.fill(mid - 9, top - 9, mid + 9, top - 8, BRASS);
            g.fill(x - 2, cy - 3, x, cy + 3, BRASS);
            g.fill(right, cy - 3, right + 2, cy + 3, BRASS);
            g.fill(mid - 3, y - 4, mid + 3, y - 2, BRASS);
            g.fill(mid, y, mid + 1, y + 19, 0x806D6555);
        });
        g.drawCenteredString(font, "N", mid, top - 8, LIGHT);
        int width = v.size() / 2 - 7;
        coordinate(g, font, "X", pos.getX(), x + 3, y, width);
        coordinate(g, font, "Z", pos.getZ(), x + 3, y + 11, width);
        coordinate(g, font, "Y", pos.getY(), mid + 4, y, width);
        int metres = scaleMetres(zoom, Math.max(10, width - 27));
        String label = Component.translatable("gui.createcityexpansioncore.journey.guide.meters", metres).getString();
        int start = mid + 4, end = start + (int)Math.round(metres * zoom);
        if (end + 4 + font.width(label) <= right) {
            g.fill(start, y + 16, end + 1, y + 17, LIGHT);
            g.fill(start, y + 13, start + 1, y + 17, LIGHT);
            g.fill(end, y + 13, end + 1, y + 17, LIGHT);
            g.fill((start + end)/2, y + 15, (start + end)/2 + 1, y + 17, LIGHT);
            g.drawString(font, label, end + 4, y + 11, TEXT, false);
        }
    }

    private static void coordinate(GuiGraphics g, Font font, String axis, int value, int x, int y, int width) {
        String number = Integer.toString(value);
        float scale = Math.min(1f, (width - 10f) / font.width(number));
        g.drawString(font, axis, x, y, BRASS, false);
        g.pose().pushPose();
        g.pose().translate(x + 10, y + 4 * (1 - scale), 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, number, 0, 0, TEXT, false);
        g.pose().popPose();
    }
}
