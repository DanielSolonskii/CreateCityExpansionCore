package com.example.examplemod.client.logistics;

/** Leave room for longer item names when eight rows fit on screen. */
record StoreGrid(int columns, int step, int gap) {
    static StoreGrid fit(int width, int height) {
        int maxColumns = height >= 8 * 40 ? 3 : 4;
        int columns = Math.clamp((width + 6) / 154, 2, maxColumns);
        int pageRows = Math.ceilDiv(24, columns);
        int step = Math.clamp(height / pageRows, height < 240 ? 34 : 40, 48);
        return new StoreGrid(columns, step, width < 410 ? 4 : 7);
    }

    int start(int column, int width) {
        return column * (width + gap) / columns;
    }
}
