package com.example.examplemod.compat;

import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.IdMapper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public final class BlockStateSyncCheck {
    private static IdMapper<BlockState> ids(Block... blocks) {
        var map = new IdMapper<BlockState>();
        for (var block : blocks) block.getStateDefinition().getPossibleStates().forEach(map::add);
        return map;
    }

    public static void main(String[] args) {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), java.util.Map.of());
        net.minecraft.server.Bootstrap.bootStrap();
        var server = ids(Blocks.AIR, Blocks.OAK_STAIRS, Blocks.STONE);
        var buffer = Unpooled.buffer();
        BlockStateSync.Table table;
        try {
            BlockStateSync.Table.CODEC.encode(buffer, BlockStateSync.snapshot(server));
            table = BlockStateSync.Table.CODEC.decode(buffer);
            if (buffer.isReadable()) throw new AssertionError();
        } finally {
            buffer.release();
        }
        if (BlockStateSync.reconcile(server, table)) throw new AssertionError();
        for (var client : List.of(ids(Blocks.STONE, Blocks.OAK_STAIRS, Blocks.AIR), ids(Blocks.AIR, Blocks.STONE))) {
            if (!BlockStateSync.reconcile(client, table)) throw new AssertionError();
            for (int i = 0; i < server.size(); i++)
                if (client.byId(i) != server.byId(i) || client.getId(server.byId(i)) != i) throw new AssertionError(i);
        }
        var client = ids(Blocks.STONE, Blocks.AIR);
        var before = BlockStateSync.snapshot(client);
        var bad = new BlockStateSync.Range(table.ranges().getFirst().block(), 999);
        for (var invalid : List.of(new BlockStateSync.Table(List.of(bad), table.digest()),
                new BlockStateSync.Table(table.ranges(), "invalid"))) {
            try {
                BlockStateSync.reconcile(client, invalid);
                throw new AssertionError();
            } catch (IllegalStateException expected) {
                if (!before.equals(BlockStateSync.snapshot(client))) throw new AssertionError();
            }
        }
        System.out.println("BlockStateSyncCheck passed");
    }
}
