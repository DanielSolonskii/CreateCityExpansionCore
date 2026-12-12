package com.example.examplemod.multiblock;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.devtools.BlueprintEditorWorld;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder(CreateCityExpansionCore.MODID)
@PrefixGameTestTemplate(false)
public class StructureInspectionTest {
    @GameTest(template = "auger_empty", timeoutTicks = 400)
    public static void inspectControllers(GameTestHelper helper) {
        var world = helper.getLevel();
        var facing = Direction.WEST;
        for (var type : Structure.values()) {
            if (type == Structure.VAULT || type == Structure.TANK) continue;
            var plan = BlueprintCatalog.plan(type, Tier.I);
            var target = helper.absolutePos(new BlockPos(0, 40 + type.ordinal() * 24, 0));
            for (var part : plan.parts()) world.getChunkAt(plan.worldPosition(part.position(), target, facing));
            BlueprintEditorWorld.place(world, plan, target, facing);
            var controller = type == Structure.MINE ? plan.worldPosition(MineBlueprints.CONTROLLER, target, facing) : target;
            var errors = StructureInspection.inspect(world, controller);
            helper.assertTrue(errors.isEmpty(), type + " complete " + errors.stream().limit(3).toList());
            var cells = plan.parts().stream().filter(part -> part.state().is(Blocks.SEA_LANTERN)
                    || part.state().is(CreateCityExpansionCore.MINE_FRAME.get())
                    || part.state().is(CreateCityExpansionCore.MINE_GATEWAY.get())
                    || part.state().is(CreateCityExpansionCore.TECHNICAL_SCREEN.get()))
                    .map(part -> plan.worldPosition(part.position(), target, facing)).limit(2).toList();
            helper.assertTrue(cells.size() == 2, type + " test positions");
            var first = world.getBlockState(cells.getFirst());
            var second = world.getBlockState(cells.getLast());
            world.setBlock(cells.getFirst(), Blocks.AIR.defaultBlockState(), 2);
            world.setBlock(cells.getLast(), Blocks.BEDROCK.defaultBlockState(), 2);
            errors = StructureInspection.inspect(world, controller);
            helper.assertTrue(errors.containsAll(cells), type + " expected " + cells + ", found " + errors.stream().limit(4).toList());
            world.setBlock(cells.getFirst(), first.rotate(Rotation.CLOCKWISE_90), 2);
            world.setBlock(cells.getLast(), second.rotate(Rotation.CLOCKWISE_90), 2);
            helper.assertTrue(StructureInspection.inspect(world, controller).isEmpty(), type + " repaired");
        }
        helper.succeed();
    }
}
