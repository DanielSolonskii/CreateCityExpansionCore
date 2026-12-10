package com.example.examplemod.climate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;

/** One-shot snapshots of snow and ice in biome cells changed by the station. */
final class ClimateSnow {
    private final Map<Long, ArrayDeque<Integer>> pending = new HashMap<>();
    private final LinkedHashSet<Long> loaded = new LinkedHashSet<>();

    // Local X/Z, expected snow thickness (zero for ice), then signed world Y.
    private static int pack(BlockPos pos, int layers) {
        return (pos.getY() << 12) | (layers << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15);
    }

    void capture(LevelChunk chunk, int qx, int qy, int qz, Biome before, Biome after) {
        int x = QuartPos.toBlock(qx), y = QuartPos.toBlock(qy), z = QuartPos.toBlock(qz);
        for (var pos : BlockPos.betweenClosed(x, y, z, x + 3, y + 3, z + 3)) {
            var state = chunk.getBlockState(pos);
            if (!state.is(Blocks.SNOW) && !state.is(Blocks.ICE)) continue;
            if (!before.coldEnoughToSnow(pos) || after.coldEnoughToSnow(pos)) continue;
            var queue = pending.computeIfAbsent(chunk.getPos().toLong(), key -> new ArrayDeque<>());
            int entry = pack(pos, state.is(Blocks.ICE) ? 0 : state.getValue(SnowLayerBlock.LAYERS));
            if (chunk.getLevel().random.nextBoolean()) queue.addFirst(entry);
            else queue.addLast(entry);
        }
    }

    boolean resume(long key) {
        if (!pending.containsKey(key)) return false;
        loaded.add(key);
        return true;
    }

    void tick(ServerLevel level, ClimateLedger ledger) {
        int chunks = Math.min(4, loaded.size());
        for (int i = 0; i < chunks; i++) {
            long key = loaded.removeFirst();
            var origin = new ChunkPos(key);
            var chunk = level.getChunkSource().getChunkNow(origin.x, origin.z);
            if (chunk == null) continue;
            var queue = pending.get(key);
            int count = Math.min(32, queue.size());
            for (int j = 0; j < count; j++) {
                int entry = queue.removeFirst();
                var pos = origin.getBlockAt(entry & 15, entry >> 12, (entry >> 4) & 15);
                int layers = (entry >> 8) & 15;
                var state = chunk.getBlockState(pos);
                if (layers == 0 ? !state.is(Blocks.ICE)
                        : !state.is(Blocks.SNOW) || state.getValue(SnowLayerBlock.LAYERS) != layers) continue;
                var biome = chunk.getNoiseBiome(QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(pos.getY()),
                        QuartPos.fromBlock(pos.getZ()));
                if (biome.is(ClimateLedger.EXCLUDED) || biome.value().coldEnoughToSnow(pos)) continue;
                if (layers == 0) {
                    level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
                    continue;
                }
                var next = layers == 1 ? Blocks.AIR.defaultBlockState() : state.setValue(SnowLayerBlock.LAYERS, layers - 1);
                if (level.setBlockAndUpdate(pos, next) && layers > 1) queue.addLast(pack(pos, layers - 1));
            }
            if (queue.isEmpty()) pending.remove(key);
            else loaded.add(key);
            ledger.setDirty();
        }
    }

    void save(CompoundTag root) {
        var list = new ListTag();
        pending.forEach((key, queue) -> {
            var entry = new CompoundTag();
            entry.putLong("chunk", key);
            entry.putIntArray("blocks", queue.stream().mapToInt(Integer::intValue).toArray());
            list.add(entry);
        });
        if (!list.isEmpty()) root.put("melting", list);
    }

    void read(CompoundTag root) {
        for (var tag : root.getList("melting", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) tag;
            var queue = new ArrayDeque<Integer>();
            for (int packed : entry.getIntArray("blocks")) queue.addLast(packed);
            // Older saves stored three bits of snow thickness minus one.
            for (int old : entry.getIntArray("snow")) {
                int layers = ((old >> 8) & 7) + 1;
                queue.addLast(((old >> 11) << 12) | (layers << 8) | (old & 255));
            }
            if (!queue.isEmpty()) pending.put(entry.getLong("chunk"), queue);
        }
    }
}
