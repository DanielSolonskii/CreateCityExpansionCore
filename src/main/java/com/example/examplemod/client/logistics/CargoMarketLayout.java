package com.example.examplemod.client.logistics;

/** The visible card, pointer target and keyboard scroll target share the same bounds. */
record CargoMarketLayout(int x, int width, int top, int bottom, int columns, int cardHeight) {
    enum Page { SHOPS, PRODUCTS, OFFERS, ADDRESSES }
    private static final int GAP = 7;

    static CargoMarketLayout of(int width, int height, Page page) {
        int panel = Math.min(704, width - 24);
        int columns = switch (page) {
            case PRODUCTS -> Math.clamp((panel + GAP) / 170, 2, 4);
            case OFFERS -> panel >= 495 ? 2 : 1;
            default -> Math.clamp((panel + GAP) / 204, 1, 3);
        };
        int card = switch (page) {
            case OFFERS -> 78;
            case ADDRESSES -> 61;
            case SHOPS -> 68;
            case PRODUCTS -> 74;
        };
        return new CargoMarketLayout((width - panel) / 2, panel, 88, height - 39, columns, card);
    }

    int right() { return x + width; }
    int step() { return cardHeight + GAP; }
    int cardWidth() { return (width + GAP) / columns - GAP; }
    int left(int index) { return x + index % columns * (cardWidth() + GAP); }
    int y(int index, int scroll) { return top + index / columns * step() - scroll; }
    int maxScroll(int count) {
        return Math.max(0, Math.ceilDiv(count,columns) * step() - GAP - (bottom - top));
    }
    int reveal(int index, int scroll) {
        int start = y(index, 0);
        return Math.clamp(scroll, start + cardHeight - bottom, start - top);
    }
    int hit(double mx, double my, int scroll, int count) {
        if (mx < x || mx >= right() || my < top || my >= bottom) return -1;
        int localX = (int) mx - x, localY = (int) my - top + scroll;
        int col = localX / (cardWidth() + GAP);
        if (col >= columns || localX % (cardWidth() + GAP) >= cardWidth() || localY % step() >= cardHeight)
            return -1;
        int index = localY / step() * columns + col;
        return index < count ? index : -1;
    }
}
