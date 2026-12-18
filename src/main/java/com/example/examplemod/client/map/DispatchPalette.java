package com.example.examplemod.client.map;

import com.example.examplemod.client.screen.CommunityPalette;

/** Dispatcher chrome is separate from city ownership and warning colours. */
public final class DispatchPalette {
    public static final int SURFACE = CommunityPalette.SURFACE, RAISED = CommunityPalette.RAISED, INSET = CommunityPalette.INSET;
    public static final int EDGE = CommunityPalette.EDGE, ACCENT = 0xFF79DED8, TEXT = CommunityPalette.TEXT, MUTED = CommunityPalette.MUTED;
    public static final int SELECTED = 0xFF96F0E9;
    private DispatchPalette() {}
}
