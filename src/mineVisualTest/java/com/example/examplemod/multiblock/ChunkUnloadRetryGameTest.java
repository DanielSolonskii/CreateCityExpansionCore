package com.example.examplemod.multiblock;

import java.util.Queue;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class ChunkUnloadRetryGameTest {
    @GameTest(template="auger_empty")
    public static void reclaimedChunkDoesNotReschedule(GameTestHelper helper) throws ReflectiveOperationException {
        var level = helper.getLevel();
        var map = level.getChunkSource().chunkMap;
        var pos = helper.absolutePos(BlockPos.ZERO);
        long key = new ChunkPos(pos).toLong();
        var lookup = ChunkMap.class.getDeclaredMethod("getVisibleChunkIfPresent", long.class);
        lookup.setAccessible(true);
        var holder = (ChunkHolder) lookup.invoke(map, key);
        helper.assertTrue(holder != null && holder.getSaveSyncFuture().isDone(), "Active test chunk");
        var field = ChunkMap.class.getDeclaredField("unloadQueue");
        field.setAccessible(true);
        var queue = (Queue<?>) field.get(map);
        var schedule = ChunkMap.class.getDeclaredMethod("scheduleUnload", long.class, ChunkHolder.class);
        schedule.setAccessible(true);
        // Model the stale retry after the ticket manager reclaimed this holder.
        // Never change a ticket, the pending map, the queue or any save future.
        int before = queue.size();
        schedule.invoke(map, key, holder);
        helper.assertTrue(queue.size() == before, "Stale retry enqueued another callback");
        helper.assertTrue(level.hasChunkAt(pos), "Active chunk remains available");
        helper.succeed();
    }
}
