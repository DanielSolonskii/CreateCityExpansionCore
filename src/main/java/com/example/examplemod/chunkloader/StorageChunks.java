package com.example.examplemod.chunkloader;

import com.simibubi.create.foundation.blockEntity.IMultiBlockEntityContainer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;

import java.util.HashSet;

/** Rebuild combined handlers across chunk boundaries without extending any loader ticket. */
@EventBusSubscriber(modid = "createcityexpansioncore")
public final class StorageChunks {
    public interface Part extends IMultiBlockEntityContainer {
        void ccec$forgetInventory();
    }

    private static BlockPos end(Part root) {
        var axis = root.getMainConnectionAxis();
        int width = root.getWidth() - 1, length = root.getHeight() - 1;
        return root.getController().offset(axis == Direction.Axis.X ? length : width,
                axis == Direction.Axis.Y ? length : width, axis == Direction.Axis.Z ? length : width);
    }

    public static boolean available(ServerLevel level, Part part) {
        var origin = part.getController();
        if (!level.hasChunkAt(origin)) return false;
        if (!part.isController()) return true; // initCapability delegates to the controller
        var last = end(part);
        if (ChunkPos.asLong(origin) == ChunkPos.asLong(last)) return true;
        return level.hasChunkAt(last) && level.hasChunkAt(new BlockPos(origin.getX(), origin.getY(), last.getZ()))
                && level.hasChunkAt(new BlockPos(last.getX(), origin.getY(), origin.getZ()));
    }

    @SubscribeEvent public static void load(ChunkEvent.Load event) { refresh(event); }
    @SubscribeEvent public static void unload(ChunkEvent.Unload event) { refresh(event); }

    private static void refresh(ChunkEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        var visited = new HashSet<BlockPos>();
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            if (!(be instanceof Part part)) continue;
            var origin = part.getController();
            if (!visited.add(origin)) continue;
            var owner = ChunkPos.asLong(origin) == chunk.getPos().toLong() ? chunk
                    : level.getChunkSource().getChunkNow(origin.getX() >> 4, origin.getZ() >> 4);
            if (owner == null || !(owner.getBlockEntities().get(origin) instanceof Part root) || !root.isController()) continue;
            var last = end(root);
            if (ChunkPos.asLong(origin) == ChunkPos.asLong(last)) continue;
            for (var pos : BlockPos.betweenClosed(origin, last)) {
                var loaded = ChunkPos.asLong(pos) == chunk.getPos().toLong() ? chunk
                        : level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (loaded != null && loaded.getBlockEntities().get(pos) instanceof Part member
                        && origin.equals(member.getController())) member.ccec$forgetInventory();
            }
        }
    }
}
