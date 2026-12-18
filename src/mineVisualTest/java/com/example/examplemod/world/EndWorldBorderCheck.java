package com.example.examplemod.world;

import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.border.WorldBorder;

public final class EndWorldBorderCheck {
    public static void main(String[] args) {
        var overworld = new WorldBorder();
        var end = new WorldBorder();
        overworld.addListener(new BorderChangeListener.DelegateBorderChangeListener(end));
        overworld.setSize(5050);
        overworld.setCenter(-190.5, 2820.5);
        if (end.isWithinBounds(100.5, 0.5)) throw new AssertionError("Expected arrival outside inherited border");
        if (!EndWorldBorder.center(end) || EndWorldBorder.center(end)) throw new AssertionError("Repeated update");
        if (!end.isWithinBounds(100.5, 0.5) || !end.isWithinBounds(0, 0)
                || end.isWithinBounds(2526, 0) || end.getSize() != 5050
                || end.getDamagePerBlock() != overworld.getDamagePerBlock()
                || overworld.getCenterX() != -190.5 || overworld.getCenterZ() != 2820.5)
            throw new AssertionError("Wrong border after arrival");
        overworld.setCenter(5000, 5000);
        overworld.setSize(4000);
        if (!EndWorldBorder.center(end) || !end.isWithinBounds(100.5, 0.5) || end.getSize() != 4000)
            throw new AssertionError("Failed to handle live border change");
    }
}
