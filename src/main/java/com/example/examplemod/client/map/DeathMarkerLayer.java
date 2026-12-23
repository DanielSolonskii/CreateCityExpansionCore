package com.example.examplemod.client.map;

import com.example.examplemod.compat.DeathMarkers;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.GlobalPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.util.List;

@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class DeathMarkerLayer {
    private static List<GlobalPos> markers = List.of();
    static final int WIDTH = 16, HEIGHT = 20;
    private static final String[] PIN = {
            "....########....",
            "..##++++++++##..",
            ".#++rrrrrrrrrr#.",
            ".#+rddddddddrr#.",
            "#+rddwwwwwwddrr#",
            "#+rdwwwwwwwwdrr#",
            "#+rdw##ww##wdrr#",
            "#+rdw##ww##wdrr#",
            "#+rdwwwwwwwwdrr#",
            "#rrdwww##wwwdrr#",
            "#rrddwwwwwwddrr#",
            "#rrddwdwwdwddrr#",
            ".#rrddddddddrr#.",
            "..##rrrrrrrr##..",
            "....##rrrr##....",
            ".....#rrrr#.....",
            "......#rr#......",
            "......#rr#......",
            ".......##.......",
            ".......##......."
    };

    public static void update(DeathMarkers.Snapshot snapshot) { markers = snapshot.positions(); }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { markers = List.of(); }
    static List<GlobalPos> markers() { return markers; }

    static void draw(GuiGraphics graphics, int left, int top) {
        for (int y = 0; y < HEIGHT; y++) {
            String row = PIN[y];
            for (int x = 0; x < WIDTH;) {
                int start = x;
                char pixel = row.charAt(x++);
                while (x < WIDTH && row.charAt(x) == pixel) x++;
                if (pixel == '.') continue;
                int color = switch (pixel) {
                    case '+' -> 0xffff7262;
                    case 'r' -> 0xffb02e35;
                    case 'd' -> 0xff6e1925;
                    case 'w' -> 0xfffff1d2;
                    default -> 0xff0b1014;
                };
                graphics.fill(left + start, top + y, left + x, top + y + 1, color);
            }
        }
    }
}
