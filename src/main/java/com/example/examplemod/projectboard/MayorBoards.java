package com.example.examplemod.projectboard;

import com.example.examplemod.city.City;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;

/** Public board pins inside the city's claims. Never loads a block entity or opens an inventory. */
public final class MayorBoards {
    private MayorBoards() {}

    public static List<BoardMapIndex.Pin> inCity(MinecraftServer server, City city, int limit) {
        var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, city.getPylonDimension()));
        if (level == null || limit <= 0) return List.of();
        var index = BoardMapIndex.get(level);
        var pins = new ArrayList<BoardMapIndex.Pin>();
        UUID key = city.getId();
        Long cursor = null;
        long revision = -1;
        do {
            var page = index.page(new BoardMapNetwork.Query(key, key, key, revision, cursor));
            for (var pin : page.rows()) {
                if (city.ownsBlock(city.getPylonDimension(), pin.pos().getX(), pin.pos().getZ())) {
                    pins.add(pin);
                    if (pins.size() >= limit) return pins;
                }
            }
            if (!page.more() || page.rows().isEmpty()) break;
            cursor = page.rows().getLast().pos().asLong();
            revision = page.revision();
        } while (true);
        return pins;
    }
}
