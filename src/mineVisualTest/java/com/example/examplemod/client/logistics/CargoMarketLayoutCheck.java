package com.example.examplemod.client.logistics;

/** Standalone geometry checks. No Minecraft runtime required. */
public final class CargoMarketLayoutCheck {
    public static void main(String[] args) {
        // The store returns 24 products. At the reference GUI scale all must fit.
        var catalog = StoreGrid.fit(780, 380);
        require(catalog.columns() == 3 && catalog.step() * 8 <= 380);
        for (int width = 302; width <= 780; width++) {
            for (int height : new int[]{116, 180, 239, 240, 319, 320, 365, 380}) {
                var grid = StoreGrid.fit(width, height);
                require(grid.start(0, width) == 0 && grid.step() >= 34);
                int last = 0;
                for (int column = 0; column < grid.columns(); column++) {
                    int left = grid.start(column, width);
                    require(column == 0 || left - last == grid.gap());
                    last = grid.start(column + 1, width) - grid.gap();
                    require(last - left >= 145);
                }
                require(last == width);
                int visible = (height + 3) / grid.step();
                require(visible >= 1 && visible * grid.step() - 4 <= height);
            }
        }
        int variants = 0;
        for (var page : CargoMarketLayout.Page.values()) {
            for (int w : new int[]{320, 382, 427, 512, 640, 854, 1920}) {
                for (int h : new int[]{240, 256, 360, 480, 1080}) {
                    var layout = CargoMarketLayout.of(w, h, page);
                    require(layout.x() > 0 && layout.right() <= w && layout.cardWidth() >= 140);
                    require(layout.maxScroll(0) == 0);
                    for (int count : new int[]{1, 4, 17, 24, 256}) {
                        int scroll = 0;
                        for (int index = 0; index < count; index++) {
                            scroll = layout.reveal(index, scroll);
                            int x = layout.left(index), y = layout.y(index, scroll);
                            require(scroll >= 0 && scroll <= layout.maxScroll(count));
                            require(y >= layout.top() && y + layout.cardHeight() <= layout.bottom());
                            require(layout.hit(x, y, scroll, count) == index);
                            require(layout.hit(x + layout.cardWidth() - 0.1, y + layout.cardHeight() - 0.1, scroll, count) == index);
                            require(layout.hit(x + layout.cardWidth(), y, scroll, count) == -1);
                            require(layout.hit(x, y + layout.cardHeight(), scroll, count) == -1);
                        }
                        require(scroll == layout.maxScroll(count));
                        require(layout.hit(layout.x(), layout.bottom(), scroll, count) == -1);
                        require(layout.hit(layout.x(), layout.top() - 1, scroll, count) == -1);
                        variants++;
                    }
                }
            }
        }
        System.out.println("PASS: " + variants + " market layout, keyboard focus, scroll and hit-test scenarios");
    }

    private static void require(boolean valid) {
        if (!valid) throw new AssertionError("Unexpected market card geometry");
    }
}
