package com.example.examplemod.multiblock;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.climate.ClimateStation;
import com.example.examplemod.crystal.Crystallizer;
import com.example.examplemod.defense.DefenseBattery;
import com.example.examplemod.defense.DefensePlans;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.sawmill.DomeTree;
import com.example.examplemod.sawmill.MillMachine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.List;

/** Controllers with movable parts or alternative layouts use their own assembly checks. */
public interface StructureInspection {
    void findErrors(List<BlockPos> errors);

    static List<BlockPos> inspect(Level level, BlockPos origin) {
        var state = level.getBlockState(origin);
        if (!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return List.of();
        if (state.is(CreateCityExpansionCore.MINE_CONTROLLER.get()))
            return MineMultiblock.validate(level, origin).incorrectBlocks();

        var errors = new ArrayList<BlockPos>();
        var controller = level.getBlockEntity(origin);
        if (controller instanceof StructureInspection inspection) {
            inspection.findErrors(errors);
            return errors;
        }

        var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        Plan plan;
        if (controller instanceof MillMachine mill) plan = mill.detect(level, facing);
        else if (state.is(ClimateStation.CONTROLLER.get())) plan = BlueprintCatalog.plan(Structure.CLIMATE, Tier.I);
        else if (state.is(Crystallizer.CONTROLLER.get())) plan = BlueprintCatalog.plan(Structure.CRYSTALLIZER, Tier.I);
        else if (state.is(DefenseBattery.CONTROLLER.get()))
            plan = DefensePlans.forAssembly(Tier.I, level.getBlockState(origin.above(3)).is(Blocks.POLISHED_DEEPSLATE));
        else return List.of();

        boolean dome = plan.structure() == Structure.SAWMILL;
        boolean treeReady = dome && DomeTree.ready(level, plan, origin, facing);
        for (var part : plan.parts()) {
            var pos = plan.worldPosition(part.position(), origin, facing);
            if (!level.hasChunkAt(pos)) continue;
            var actual = level.getBlockState(pos);
            if (dome && DomeTree.examplePart(plan, part)) {
                if (!treeReady && actual.isAir()) errors.add(pos);
            } else if (!BlueprintMaterials.matches(part.state(), actual)) {
                errors.add(pos);
            }
        }
        return errors;
    }
}
