package com.example.examplemod.multiblock;

import com.example.examplemod.machine.MachineTelemetry;
import com.example.examplemod.machine.ProgressSync;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class StructureWatchGameTest {
    @GameTest(template="auger_empty")
    public static void revisionAndRotation(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(1, 1, 1));
        var state = Blocks.FURNACE.defaultBlockState();
        level.setBlock(pos, state, 2);
        var watch = new StructureWatch();
        var key = new Object();
        watch.remember(level, key, pos, Direction.NORTH, add -> add.accept(pos));
        helper.assertTrue(watch.fresh(level, key, pos, Direction.NORTH), "First snapshot");
        helper.assertFalse(watch.fresh(level, key, pos, Direction.WEST), "Controller rotated");
        helper.assertFalse(watch.fresh(level, new Object(), pos, Direction.NORTH), "Blueprint replaced");
        level.setBlock(pos, state.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST), 2);
        helper.assertFalse(watch.fresh(level, key, pos, Direction.NORTH), "Rotation in same tick");
        watch.remember(level, key, pos, Direction.NORTH, add -> add.accept(pos));
        level.removeBlock(pos, false);
        helper.assertFalse(watch.fresh(level, key, pos, Direction.NORTH), "Removal in same tick");
        helper.succeed();
    }

    private static MachineTelemetry reading(String state, double progress) {
        return new MachineTelemetry(true, 1, null, state, "", MachineTelemetry.Status.READY,
                MachineTelemetry.EMPTY.power(), new MachineTelemetry.Production(progress, 10, 6, 0, 640));
    }

    @GameTest(template="auger_empty")
    public static void progressOnly(GameTestHelper helper) {
        var sync = new ProgressSync();
        var a = reading("RUNNING", .1);
        var b = reading("RUNNING", .2);
        helper.assertTrue(sync.send(100, MachineTelemetry.EMPTY, a, false), "Start");
        helper.assertFalse(sync.send(105, a, b, false), "Progress only");
        helper.assertTrue(sync.send(110, b, reading("RUNNING", .3), false), "Periodic update");
        helper.assertTrue(sync.send(111, b, b, true), "Inventory");
        helper.assertTrue(sync.send(112, b, a, false), "Cycle completed");
        helper.assertTrue(sync.send(113, a, reading("NO_POWER", .1), false), "Power lost");
        helper.succeed();
    }
}
