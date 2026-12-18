package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Set;

public final class LandOfficeLayoutCheck {
    private static int checks;

    private static void require(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        var office = new CityPlot(Level.OVERWORLD.location(), -1, -2);
        {
            var old = Set.of(office);
            var extra = Set.of(office.offset(1, 0), office.offset(1, 1));
            var future = LandOfficeLayout.futureArea(old, extra, false);
            require(future.size() == 3 && old.size() == 1, "preview never changes live plots");
            require(LandOfficeLayout.futureArea(future, extra, true).equals(old), "release contour");
            var edge = LandOfficeLayout.frontier(future, Set.of(office.offset(-1, 0)));
            require(!edge.contains(office.offset(-1, 0)) && !edge.contains(office.offset(-1, 1))
                    && edge.contains(office.offset(2, 1)) && edge.stream().noneMatch(future::contains),
                    "dashed edges touch the future shape by side and exclude blocked plots");
        }
        for (int w : new int[]{320, 427, 539, 640, 854, 1920}) {
            for (int h : new int[]{180, 240, 296, 360, 480, 1080}) {
                var layout = LandOfficeLayout.calculate(w, h);
                var frame = layout.frame();
                require(frame.x() >= 0 && frame.y() >= 0 && frame.x() + CommunityV2Layout.WIDTH * frame.scale() <= w
                        && frame.y() + frame.height() * frame.scale() <= h, "community frame bounds");
                require(layout.sideWidth() >= 300 && layout.mapWidth() >= 270 && layout.bodyHeight() >= 218,
                        "minimum content space");
                require(layout.visibleRows() >= 4 && layout.visibleRows() * layout.rowHeight() + 28 <= layout.bodyHeight(),
                        "list and footer spacing");
                require(layout.deskRows() >= 4 && layout.bodyTop() + 34 + layout.deskRows() * 34
                        <= layout.bodyBottom() - 40, "office residents fit above the selected player");
                require(layout.sideX() + 308 <= layout.right() && layout.gridX(5) + layout.cellSize(5) * 5 < layout.sideX(),
                        "desk permissions and map have separate click targets");
                require(layout.footer() + 24 <= frame.height() - 8 && layout.statusY() + 26 < layout.footer(),
                        "footer controls and message remain separate");
                var details = layout.withTabs();
                require(layout.holdingRows() >= 3 && layout.holdingRows() * 60 + 32 <= layout.bodyHeight(),
                        "holding cards leave room for the pager");
                require(details.tabX(0) == details.left() && details.tabX(6) + details.tabWidth(6) == details.right()
                        && details.bodyTop() >= 96, "seven profile tabs fit above the interactive map");
                for (int page = 1; page < 7; page++)
                    require(details.tabX(page - 1) + details.tabWidth(page - 1) + 6 == details.tabX(page), "tab spacing");
                require(details.deskRows() >= 3 && details.panelRows() >= 4
                        && details.bodyTop() + 38 + details.panelRows() * 36 <= details.bodyBottom(), "profile rows");
                require(details.gridY(5) >= details.bodyTop() + 24 &&
                        details.gridY(5) + 5 * details.cellSize(5) <= details.bodyBottom() - 40,
                        "tabbed map fits between header and legend");
                for (int n : new int[]{5, 7, 11, 17, 25, layout.fitCells()}) {
                    int cell = layout.cellSize(n), x = layout.gridX(n), y = layout.gridY(n);
                    require(x > layout.left() && x + n * cell < layout.sideX() && y >= layout.bodyTop()
                            && y + n * cell <= layout.bodyBottom() - 40, "grid fits");
                    double sx = frame.x() + frame.scale() * (x + (n / 2 + 0.5) * cell);
                    double sy = frame.y() + frame.scale() * (y + (n / 2 + 0.5) * cell);
                    require(office.equals(layout.plotAt(office, n, frame.localX(sx), frame.localY(sy))), "scaled pointer");
                    // Negative world coordinates and the exact 50-block seams of the atlas overlay.
                    double scale = cell / (double) CityPlot.PLOT_SIZE;
                    for (int i = -n / 2; i <= n / 2; i++) {
                        CityPlot p = office.offset(i, -i);
                        for (double offset : new double[]{0.5, CityPlot.PLOT_SIZE - 0.5}) {
                            double px = x + n * cell * 0.5 + (p.minX() + offset - office.centerX()) * scale;
                            double py = y + n * cell * 0.5 + (p.minZ() + offset - office.centerZ()) * scale;
                            require(p.equals(layout.plotAt(office, n, px, py)), "terrain and click agree at parcel edges");
                        }
                    }
                    require(office.equals(layout.plotAt(office, n, x + n * cell / 2.0, y + n * cell / 2.0)), "centered anchor");
                    require(office.offset(-n / 2, -n / 2).equals(layout.plotAt(office, n, x, y)), "upper left");
                    require(office.offset(n / 2, n / 2).equals(layout.plotAt(office, n, x + cell * n - 0.1, y + cell * n - 0.1)),
                            "lower right");
                    require(layout.plotAt(office, n, x - 0.1, y) == null && layout.plotAt(office, n, x, y + cell * n) == null,
                            "outside grid");
                }
            }
        }
        var mid = office.offset(1, 0);
        var edge = office.offset(2, 0);
        var area = Set.of(office, mid, edge);
        var rectangle = LandOfficeLayout.selectRectangle(List.of(), edge.offset(0, 1), mid);
        require(rectangle.equals(List.of(mid, edge, mid.offset(0, 1), edge.offset(0, 1))), "reverse rectangle");
        require(!LandOfficeLayout.selectRectangle(rectangle, edge, edge).contains(edge), "deselect one cell");
        require(LandOfficeLayout.selectionProblem(office, Set.of(office), Set.of(), rectangle, false, 4).isEmpty(),
                "connected selection");
        require(!LandOfficeLayout.selectionProblem(office, Set.of(office), Set.of(edge), rectangle, false, 4).isEmpty(),
                "partially occupied rectangle");
        require(!LandOfficeLayout.selectionProblem(office, Set.of(office), Set.of(), rectangle, false, 3).isEmpty(),
                "capacity exceeded");
        require(!LandOfficeLayout.selectionProblem(office, Set.of(office), Set.of(), List.of(mid.offset(0, 1)), false, 4).isEmpty(),
                "diagonal only");
        require(!LandOfficeLayout.selectionProblem(office, area, Set.of(), List.of(office), true, 0).isEmpty(), "office");
        require(!LandOfficeLayout.selectionProblem(office, area, Set.of(), List.of(mid), true, 0).isEmpty(), "bridge");
        var square = LandOfficeLayout.selectRectangle(List.of(), office, office.offset(2, 2));
        require(!LandOfficeLayout.selectionProblem(office, square, Set.of(), List.of(office.offset(1, 1)), true, 0).isEmpty(),
                "interior plot");
        require(LandOfficeLayout.selectionProblem(office, area, Set.of(), List.of(edge), true, 0).isEmpty(), "edge");
        System.out.println("PASS: " + checks + " land office layout and selection checks");
    }
}
