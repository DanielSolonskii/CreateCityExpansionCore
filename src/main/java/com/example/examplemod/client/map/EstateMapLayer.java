package com.example.examplemod.client.map;

import com.example.examplemod.city.CityColors;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.EstatePublicProfile;
import com.example.examplemod.client.CityPublicDirectory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.UUID;

/** Public estates are an independent atlas layer. Their shapes never enter the city claim basket. */
public final class EstateMapLayer {
    private final StateLandLayer borders = new StateLandLayer();
    public StateLandLayer borders() { return borders; }

    private List<Shape> shapes = List.of();
    private UUID selected, hovered;
    private boolean outlineOnly;
    public void setOutlineOnly(boolean value) { outlineOnly = value; }
    private int mouseX, mouseY;

    /** The directory replaces immutable profiles when a page changes. Cache the outline across pans. */
    public void prepare(List<EstatePublicProfile> visibleHoldings, UUID selectedId, int mapMouseX, int mapMouseY) {
        boolean changed = visibleHoldings.size() != shapes.size();
        for (int i = 0; !changed && i < shapes.size(); i++)
            changed = shapes.get(i).estate != visibleHoldings.get(i);
        if (changed) shapes = visibleHoldings.stream().map(Shape::new).toList();
        selected = selectedId;
        mouseX = mapMouseX;
        mouseY = mapMouseY;
    }

    /** The same floor-aligned half-open pixel spans used to draw the 50×50 cells define their hit area. */
    public UUID pick(CityMapPanel map, double mx, double my) {
        if (shapes.isEmpty() || mx < map.viewportLeft() || mx >= map.viewportRight()
                || my < map.viewportTop() || my >= map.viewportBottom()) return null;
        return estateAt(estatePlotAt(map.dimensionId(), map.screenToWorldX(Math.floor(mx) + 1),
                map.screenToWorldZ(Math.floor(my) + 1)), mx, my);
    }

    static CityPlot estatePlotAt(ResourceLocation dim, double right, double bottom) {
        return CityPlot.at(dim, (int) Math.ceil(right) - 1, (int) Math.ceil(bottom) - 1);
    }

    UUID estateAt(CityPlot plot, double mx, double my) {
        UUID result = null;
        for (var shape : shapes) {
            if (!shape.estate.dimension().equals(plot.dimension())) continue;
            if (shape.markerAt(mx, my)) return shape.estate.id();
            if (shape.estate.plots().contains(plot)) result = shape.estate.id();
        }
        return result;
    }

    /** Reserve seals after the player and city markers have chosen their positions. */
    void paintTerritories(GuiGraphics g, CityMapPanel map) {
        borders.paint(g,map);
        if (shapes.isEmpty()) return;
        for (var shape : shapes) shape.gather(map, shape.estate.id().equals(selected));
        hovered = pick(map, mouseX, mouseY);
        for (var shape : shapes) {
            if (!shape.visible) continue;
            boolean chosen = shape.estate.id().equals(selected), hot = shape.estate.id().equals(hovered);
            int fill = CityColors.argb(shape.rgb, chosen ? 77 : hot ? 63 :
                    TerritoryPresentation.style(map.zoom(), 1, false, false).fillAlpha());
            if (!outlineOnly || chosen || hot) for (var plot : shape.estate.plots()) {
                int x = map.worldToScreenX(plot.minX()), z = map.worldToScreenY(plot.minZ());
                int right = map.worldToScreenX(plot.maxX() + 1), bottom = map.worldToScreenY(plot.maxZ() + 1);
                if (right > map.viewportLeft() && x < map.viewportRight() && bottom > map.viewportTop() && z < map.viewportBottom())
                    g.fill(x, z, right, bottom, fill);
            }
            int ink = chosen ? MapPalette.SELECTED : CityColors.argb(CityColors.lift(shape.rgb, hot ? 136 : 74), 255);
            int trim = chosen ? MapPalette.OWN : CityColors.argb(CityColors.darken(shape.rgb, 80), 230);
            for (var edge : shape.edges) edge.paintEstateEdge(g, map, ink, trim, chosen);
        }
    }

    /** A second pass keeps the office seal above tracks while using the shared label collision grid. */
    void paintEstates(GuiGraphics g, CityMapPanel map) {
        for (var shape : shapes) {
            if (shape.radius == 0) continue;
            boolean chosen = shape.estate.id().equals(selected), hot = shape.estate.id().equals(hovered);
            int ink = chosen ? MapPalette.SELECTED : CityColors.argb(CityColors.lift(shape.rgb, hot ? 135 : 75), 255);
            shape.paintSeal(g, ink, chosen || hot);
            if (!chosen && !hot && map.zoom() < .35) continue;
            var font = Minecraft.getInstance().font;
            String name = shape.estate.name();
            if (font.width(name) > 124) name = font.plainSubstrByWidth(name, 115) + "…";
            map.labels().offer(shape.label, name, chosen ? MapPalette.SELECTED : MapPalette.TEXT,
                    shape.x, shape.y, shape.radius + 3, font.width(name), chosen ? MapLabelLayout.Priority.SELECTED
                            : hot ? MapLabelLayout.Priority.HOVER : MapLabelLayout.Priority.NORMAL);
        }
    }

    /** The ink is inset on the occupied side, so touching estates keep both of their colours. */
    record Edge(boolean vertical, int fixed, int from, int to, boolean positive) {
        void paintEstateEdge(GuiGraphics g, CityMapPanel map, int ink, int trim, boolean chosen) {
            int p = vertical ? map.worldToScreenX(fixed) : map.worldToScreenY(fixed);
            int a = vertical ? map.worldToScreenY(from) : map.worldToScreenX(from);
            int b = vertical ? map.worldToScreenY(to) : map.worldToScreenX(to);
            int size = map.zoom() < .22 ? 1 : chosen ? 3 : 2;
            if (!positive) p -= size;
            if (vertical ? p + size <= map.viewportLeft() || p >= map.viewportRight()
                    : p + size <= map.viewportTop() || p >= map.viewportBottom()) return;
            int lo = Math.max(a, vertical ? map.viewportTop() : map.viewportLeft());
            int hi = Math.min(b, vertical ? map.viewportBottom() : map.viewportRight());
            if (hi <= lo) return;
            int base = size == 1 ? ink : trim;
            if (vertical) g.fill(p, lo, p + size, hi, base);
            else g.fill(lo, p, hi, p + size, base);
            if (size == 1) return;
            // A continuous rail with short bright stitches distinguishes an estate from open plots.
            int line = positive ? p + 1 : p;
            for (int s = a; s < hi; s += 10) {
                int left = Math.max(lo, s), right = Math.min(hi, s + 7);
                if (left >= right) continue;
                if (vertical) g.fill(line, left, line + size - 1, right, ink);
                else g.fill(left, line, right, line + size - 1, ink);
            }
        }
    }

    static final class Shape {
        private static final int[][] OFFSETS = {{0, 0}, {0, -22}, {22, 0}, {-22, 0}, {0, 22}};
        final EstatePublicProfile estate;
        final List<Edge> edges;
        final String label;
        int left, top, right, bottom;
        int x, y, anchorX, anchorY, radius, rgb;
        boolean visible;

        Shape(EstatePublicProfile estate) {
            this.estate = estate;
            label = "estate/" + estate.id();
            left = right = estate.office().getX();
            top = bottom = estate.office().getZ();
            for (var plot : estate.plots()) {
                left = Math.min(left, plot.minX());
                top = Math.min(top, plot.minZ());
                right = Math.max(right, plot.maxX() + 1);
                bottom = Math.max(bottom, plot.maxZ() + 1);
            }
            edges = TerritoryPresentation.boundary(estate.plots()).stream().map(e -> {
                boolean positive = estate.plots().contains(CityPlot.at(estate.dimension(), e.x1(), e.z1()));
                return e.x1() == e.x2() ? new Edge(true, e.x1(), e.z1(), e.z2(), positive)
                        : new Edge(false, e.z1(), e.x1(), e.x2(), positive);
            }).toList();
        }

        void gather(CityMapPanel map, boolean chosen) {
            radius = 0;
            visible = estate.dimension().equals(map.dimensionId()) && map.worldToScreenX(left) < map.viewportRight()
                    && map.worldToScreenX(right) > map.viewportLeft() && map.worldToScreenY(top) < map.viewportBottom()
                    && map.worldToScreenY(bottom) > map.viewportTop();
            if (!visible) return;
            var city = CityPublicDirectory.estateCity(estate.cityId());
            rgb = city == null ? CityColors.defaultColor(estate.cityId()) : city.colour();
            int ax = map.worldToScreenX(estate.office().getX() + .5);
            int ay = map.worldToScreenY(estate.office().getZ() + .5);
            if (ax >= map.viewportLeft() && ax < map.viewportRight() && ay >= map.viewportTop() && ay < map.viewportBottom())
                stamp(map.labels(), ax, ay, chosen || map.zoom() >= .35 ? 7 : 3);
        }

        void stamp(MapLabelLayout labels, int ax, int ay, int r) {
            anchorX = ax;
            anchorY = ay;
            radius = 0;
            int size = 2 * r + 1;
            for (var offset : OFFSETS) {
                if (r == 3 && offset[0] + offset[1] != 0) break;
                int cx = ax + offset[0], cy = ay + offset[1];
                if (!labels.fits(cx - r, cy - r, size, size)) continue;
                x = cx;
                y = cy;
                radius = r;
                labels.reserve(x - r, y - r, size, size);
                break;
            }
        }

        boolean markerAt(double mx, double my) {
            return radius > 0 && mx >= x - radius && mx < x + radius + 1 && my >= y - radius && my < y + radius + 1;
        }

        void paintSeal(GuiGraphics g, int ink, boolean active) {
            if (x != anchorX || y != anchorY)
                g.fill(Math.min(x, anchorX), Math.min(y, anchorY), Math.max(x, anchorX) + 1, Math.max(y, anchorY) + 1, ink);
            if (radius == 3) {
                g.fill(x - 3, y - 3, x + 4, y + 4, MapPalette.PAPER_SUNK);
                g.fill(x - 2, y - 2, x + 3, y + 2, ink);
                g.fill(x - 1, y + 2, x + 2, y + 3, ink);
                return;
            }
            // Small enamel shield with a pennant. Its silhouette remains distinct from the round city icon.
            for (int i = -7; i <= 7; i++) {
                int w = i <= 2 ? 7 : 9 - i;
                g.fill(x - w, y + i, x + w + 1, y + i + 1, MapPalette.PAPER_SUNK);
                if (i > -7 && i < 7) g.fill(x - w + 1, y + i, x + w, y + i + 1, ink);
                if (i > -6 && i < 6) g.fill(x - w + 2, y + i, x + w - 1, y + i + 1, MapPalette.PAPER_RAISED);
            }
            g.fill(x - 2, y - 4, x - 1, y + 4, active ? MapPalette.SELECTED : MapPalette.TEXT);
            g.fill(x - 1, y - 4, x + 2, y - 1, ink);
            g.fill(x + 2, y - 3, x + 4, y, ink);
        }
    }
}
