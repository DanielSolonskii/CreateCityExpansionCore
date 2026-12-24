package com.example.examplemod.electrical.bridge;

import java.util.WeakHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class WireReloadGuard {
    private static final WeakHashMap<ServerLevel, Long2LongOpenHashMap> loads = new WeakHashMap<>();
    private static final int SETTLE_TICKS = 20;

    @SubscribeEvent
    public static void load(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk)
            loads.computeIfAbsent(level, key -> new Long2LongOpenHashMap())
                    .put(chunk.getPos().toLong(), level.getGameTime() + SETTLE_TICKS);
    }

    @SubscribeEvent
    public static void expire(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.getGameTime() % SETTLE_TICKS == 0) {
            var recent = loads.get(level);
            if (recent != null) recent.values().removeIf((long end) -> end <= level.getGameTime());
        }
    }

    public static boolean settling(ServerLevel level, net.minecraft.core.BlockPos pos) {
        var recent = loads.get(level);
        return recent != null && recent.get(ChunkPos.asLong(pos)) > level.getGameTime();
    }
}
