package com.example.examplemod.client.screen;

import com.example.examplemod.client.map.DispatchPalette;
import com.example.examplemod.client.map.MapPalette;

/** Covers the surfaces and text pairs shared by native buttons, the atlas and the pylon. */
public final class CommunityPaletteCheck {
    public static void main(String[] args) {
        same(CommunityPalette.SURFACE, CommunityStyle.SURFACE, WorldMapChrome.SURFACE, CityPylonTheme.PANEL,
                ProjectChrome.PANEL, LogisticsCommunityChrome.PANEL, DispatchPalette.SURFACE, MapPalette.PAPER);
        same(CommunityPalette.RAISED, CommunityStyle.RAISED, WorldMapChrome.RAISED, CityPylonTheme.METAL,
                LogisticsCommunityChrome.RAISED, DispatchPalette.RAISED, MapPalette.PAPER_RAISED);
        same(CommunityPalette.INSET, CommunityStyle.INSET, WorldMapChrome.INSET, CityPylonTheme.DEEP,
                ProjectChrome.DARK, LogisticsCommunityChrome.SIDEBAR, DispatchPalette.INSET, MapPalette.PAPER_SUNK);
        same(CommunityPalette.EDGE, WorldMapChrome.EDGE, CityPylonTheme.LINE, ProjectChrome.LINE, DispatchPalette.EDGE);
        same(CommunityPalette.ACCENT, WorldMapChrome.ACCENT, CityPylonTheme.BRASS_TEXT, ProjectChrome.GOLD);
        if (DispatchPalette.ACCENT == CommunityPalette.ACCENT || MapPalette.ALERT == MapPalette.GOOD)
            throw new AssertionError("Route and status colours must remain distinct");
        for (int background : new int[]{CommunityPalette.INSET, CommunityPalette.CONTROL, CommunityPalette.SURFACE,
                CommunityPalette.RAISED, CommunityPalette.SELECTED}) {
            if ((background >>> 24) != 255 || (background >> 16 & 255) <= (background & 255))
                throw new AssertionError("Expected warm, opaque UI surface");
            contrast(CommunityPalette.TEXT, background);
            contrast(CommunityPalette.MUTED, background);
            contrast(CommunityPalette.ACCENT, background);
        }
        contrast(CommunityPalette.DISABLED_TEXT, CommunityPalette.INSET);
        contrast(CommunityPalette.PRIMARY_TEXT, CommunityPalette.PRIMARY);
        contrast(CommunityPalette.PRIMARY_TEXT, CommunityPalette.PRIMARY_HOVER);
        contrast(CommunityPalette.TEXT, CommunityPalette.PRIMARY_HOVER);
        System.out.println("PASS: Community UI palette, distinct map colours and 19 text contrast checks");
    }

    private static void same(int expected, int... colours) {
        for (int actual : colours) if (expected != actual)
            throw new AssertionError("Palette mismatch: " + Integer.toHexString(actual));
    }

    private static double channel(int value) {
        double c = (value & 255) / 255.0;
        return c <= .04045 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4);
    }

    private static double luminance(int rgb) {
        return .2126 * channel(rgb >> 16) + .7152 * channel(rgb >> 8) + .0722 * channel(rgb);
    }

    private static void contrast(int text, int background) {
        double ratio = (luminance(text) + .05) / (luminance(background) + .05);
        if (ratio < 4.5) throw new AssertionError("Insufficient text contrast: " + ratio);
    }
}
