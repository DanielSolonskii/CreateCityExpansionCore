package com.example.examplemod.client.map;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.network.StateMapBoundariesPayload;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;

/** Reuse the atlas outline, merging contiguous sides once per server snapshot. */
public final class MinimapStateBorders {
    record Stroke(StateLandGeometry.Side side, int ink, int trim) {}
    private final List<Stroke> strokes = new ArrayList<>();

    public MinimapStateBorders(CityPlot centre, List<StateMapBoundariesPayload.Region> regions) {
        int radius = StateMapBoundariesPayload.RADIUS;
        var first = centre.offset(-radius, -radius);
        var last = centre.offset(radius, radius);
        for (var country : regions) {
            int rgb = country.colour();
            int light = (rgb >> 16 & 255)*3 + (rgb >> 8 & 255)*6 + (rgb & 255);
            int trim = light < 850 ? 0xb0f2e7ca : 0xc0181816;
            for (var side : StateLandGeometry.shape(country.cells()).sides()) {
                // The next plot beyond the sampling window is unknown, not necessarily neutral.
                if (side.vertical() ? side.fixed()==first.minX() || side.fixed()==last.maxX()+1
                        : side.fixed()==first.minZ() || side.fixed()==last.maxZ()+1) continue;
                strokes.add(new Stroke(side, 0xff000000 | rgb, trim));
            }
        }
    }

    int size() { return strokes.size(); }

    // Both neighbours keep their own stripe. The actual boundary remains free for city/estate lines.
    static int inset(boolean positive, int width) { return positive ? 1 : -1-width; }

    public void draw(GuiGraphics g, CityMapPanel map) {
        int width = map.zoom() < .32 ? 1 : 2;
        int left = map.viewportLeft(), top = map.viewportTop();
        int right = map.viewportRight(), bottom = map.viewportBottom();
        for (int pad = 1; pad >= 0; pad--) {
            for (var stroke : strokes) {
                var s = stroke.side();
                int ink = pad == 0 ? stroke.ink() : stroke.trim();
                int shift = inset(s.positive(), width);
                if (s.vertical()) {
                    int x = map.worldToScreenX(s.fixed()) + shift;
                    if (x + width + pad <= left || x - pad >= right) continue;
                    int a = Math.max(top, map.worldToScreenY(s.from()));
                    int b = Math.min(bottom, map.worldToScreenY(s.to()));
                    if (a < b) g.fill(x-pad,a,x+width+pad,b,ink);
                } else {
                    int y = map.worldToScreenY(s.fixed()) + shift;
                    if (y + width + pad <= top || y - pad >= bottom) continue;
                    int a = Math.max(left, map.worldToScreenX(s.from()));
                    int b = Math.min(right, map.worldToScreenX(s.to()));
                    if (a < b) g.fill(a,y-pad,b,y+width+pad,ink);
                }
            }
        }
    }
}
