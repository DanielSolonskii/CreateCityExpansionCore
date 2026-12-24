package com.example.examplemod.client.hud;

import com.example.examplemod.client.map.MinimapLayout;

/** GUI coordinates shared by the independent minimap and injury render events. */
public record KnockdownLayout(int centerX, int top) {
    public static final int WIDTH = 230, HEIGHT = 68;

    public static KnockdownLayout at(int width, int height) {
        return new KnockdownLayout(width / 2, Math.max(4, height / 2 - 86));
    }

    public boolean overlaps(MinimapLayout.View map) {
        int left = centerX - WIDTH / 2;
        // Include the two-pixel shadow on the right and bottom of the plate.
        return map.frameX() < left + WIDTH + 2 && map.frameX() + map.frameWidth() > left
                && map.frameY() < top + HEIGHT + 2 && map.frameY() + map.frameHeight() > top;
    }
}
