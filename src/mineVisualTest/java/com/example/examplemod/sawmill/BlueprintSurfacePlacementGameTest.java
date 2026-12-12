package com.example.examplemod.sawmill;

import com.example.examplemod.devtools.BlueprintEditorWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Sawmill.ID)
@PrefixGameTestTemplate(false)
public final class BlueprintSurfacePlacementGameTest {
    @GameTest(template = "auger_empty", timeoutTicks = 200)
    public static void placeRaisedControllerOnTopFace(GameTestHelper helper) {
        var world = helper.getLevel();
        var plan = SawmillPlan.current();
        var placement = new BlueprintEditorWorld.Placement(plan);
        BlockPos support = helper.absolutePos(new BlockPos(2, 32, 2));
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(support.above()), Direction.UP, support, false);
        var target = placement.target(hit);
        for (var orientation : Direction.Plane.HORIZONTAL) {
            int lowest = plan.parts().stream().filter(p -> !p.state().isAir())
                    .mapToInt(p -> plan.worldPosition(p.position(), target, orientation).getY()).min().orElseThrow();
            helper.assertTrue(lowest == support.getY() + 1, "Base rests on the selected surface in every rotation");
        }
        for (var face : Direction.values()) {
            if (face != Direction.UP)
                helper.assertTrue(placement.target(hit.withDirection(face)).equals(support.relative(face)), "Other faces retain adjacent anchoring");
        }
        for (var part : plan.parts()) {
            var pos = plan.worldPosition(part.position(), target, Direction.WEST);
            world.getChunkAt(pos);
            world.setBlockAndUpdate(new BlockPos(pos.getX(), support.getY(), pos.getZ()), Blocks.STONE.defaultBlockState());
        }
        BlueprintEditorWorld.place(world, plan, target, Direction.WEST);
        for (var part : plan.parts()) {
            var pos = plan.worldPosition(part.position(), target, Direction.WEST);
            if (pos.getY() == support.getY() + 1 && !part.state().isAir())
                helper.assertTrue(world.getBlockState(pos).is(part.block()) && world.getBlockState(pos.below()).is(Blocks.STONE),
                        "Foundation was placed on top of the stone floor");
        }
        helper.succeed();
    }
}
