package com.example.examplemod.personnel;

/** Local coordinates in model pixels, measured from the north-facing base. */
record TradeDisplay(double x, double trayY, double trayZ, double plateY, double plateZ, double plateWidth) {
    static final double SLOPE = Math.tan(Math.PI / 8);

    static TradeDisplay slot(boolean market, int slot) {
        if (market) return new TradeDisplay(7 + 9 * slot, 15.85, 6.5, 13.15, .40, 8.3);
        double shelf = 5.18 + 6.08 * slot;
        double lip = 1.45 + 2.52 * slot;
        return new TradeDisplay(8, shelf + 1.34, lip + 2.9, shelf + .06, lip - .51, 9.3);
    }
}
