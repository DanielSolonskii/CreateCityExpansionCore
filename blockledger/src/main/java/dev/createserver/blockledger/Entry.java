package dev.createserver.blockledger;

import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Immutable snapshot. The database worker never reads live Minecraft objects. */
record Entry(long id, long time, String dimension, int x, int y, int z, String actor, String uuid,
             Action action, String before, String after, String detail, String batch) {

    static Entry at(ServerLevel level, BlockPos pos, String actor, String uuid, Action action,
                    BlockState before, BlockState after, String detail, String batch) {
        return new Entry(0, System.currentTimeMillis(), level.dimension().location().toString(),
                pos.getX(), pos.getY(), pos.getZ(), actor, uuid, action,
                BlockStateParser.serialize(before), BlockStateParser.serialize(after), detail, batch);
    }

    static String blockId(String state) {
        int properties = state.indexOf('[');
        return properties < 0 ? state : state.substring(0, properties);
    }
}
