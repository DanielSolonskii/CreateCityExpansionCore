package com.example.examplemod.physics;

import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import java.util.Random;

/** Run with the main compile classpath (Sable Companion is compile-only). */
public final class SableGridCheck {
    private static BoundingBox3d box(double x, double z, double size) {
        return new BoundingBox3d(x, -100, z, x + size, 100, z + size);
    }

    public static void main(String[] args) {
        var grid = new SableGrid();
        var rng = new Random(4556);
        long total = 0, tested = 0, contacts = 0;
        for (int count : new int[]{8, 63, 64, 65, 145}) {
            var bodies = new BoundingBox3d[count];
            for (int frame = 0; frame < 100; frame++) {
                grid.invalidate();
                if (grid.ready(count)) throw new AssertionError("stale frame");
                grid.reset();
                for (int i = 0; i < count; i++) {
                    var bounds = switch (i) {
                        case 0 -> box(-32, -64, 32);
                        case 1 -> box(0, 0, 0);
                        case 2 -> box(-6000, -6000, 12000);
                        case 3 -> box(4096, 4096, 5);
                        default -> box(rng.nextInt(2048)-1024, rng.nextInt(2048)-1024, rng.nextInt(100));
                    };
                    grid.add(i, bounds);
                    bodies[i] = bounds;
                }
                grid.finish(count);
                if (!grid.ready(count) || grid.ready(count - 1)) throw new AssertionError("membership");
                for (int j = 0; j < 200; j++) {
                    var query = switch (j) {
                        case 0 -> box(0, -32, 0);
                        case 1 -> box(-10000, -10000, 20000);
                        case 2 -> box(-32.001, -64.001, 0.002);
                        case 3 -> box(4096, 4096, 1);
                        default -> box(rng.nextInt(2048)-1024, rng.nextInt(2048)-1024, rng.nextDouble()*20);
                    };
                    long bits = grid.candidates(query);
                    for (int i = 0; i < count; i++) {
                        total++;
                        boolean included = (bits & (1L << i)) != 0;
                        if (included) tested++;
                        if (bodies[i].intersects(query)) {
                            contacts++;
                            if (!included) throw new AssertionError("missed body " + i);
                        }
                    }
                }
            }
        }
        if (tested >= total / 2) throw new AssertionError("expected sparse search");
        var timing = new SableTiming();
        timing.record(73, 300_000);
        timing.record(73, 700_000);
        timing.candidate(73);
        if (timing.millis(172) != 1 || timing.hits(172) != 1 || timing.millis(173) != 0
                || timing.hits(300) != 0) throw new AssertionError("timing expiry");
        System.out.printf("PASS: %d pairs, %d candidates, %d intersections, no misses%n", total, tested, contacts);
    }
}
