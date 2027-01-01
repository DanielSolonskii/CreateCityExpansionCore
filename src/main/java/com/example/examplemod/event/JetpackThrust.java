package com.example.examplemod.event;

import net.minecraft.world.entity.player.Player;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

public final class JetpackThrust {
    private static final Map<Player, Integer> LAST_BOOST = Collections.synchronizedMap(new WeakHashMap<>());

    public static void record(Player player) {
        LAST_BOOST.put(player, player.tickCount);
    }

    public static boolean recent(Player player) {
        var tick = LAST_BOOST.get(player);
        // Cover either equipment tick order and prevent releasing the flight key just before impact.
        return tick != null && player.tickCount - tick < 10;
    }
}
