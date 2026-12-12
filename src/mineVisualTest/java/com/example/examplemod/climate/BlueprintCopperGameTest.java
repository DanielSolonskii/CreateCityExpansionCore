package com.example.examplemod.climate;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import com.example.examplemod.multiblock.BlueprintMaterials;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;

@net.neoforged.neoforge.gametest.GameTestHolder("createcityexpansioncore")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class BlueprintCopperGameTest {
    @GameTest(template="auger_empty")
    public static void copperFamiliesAndFacade(GameTestHelper h) {
        for (var base : java.util.List.of(Blocks.COPPER_BLOCK, Blocks.CUT_COPPER, Blocks.CUT_COPPER_STAIRS,
                Blocks.CUT_COPPER_SLAB, Blocks.COPPER_GRATE, Blocks.CHISELED_COPPER)) {
            var variants = BlueprintMaterials.alternatives(Map.of(base.asItem(), 1)).keySet().iterator().next();
            h.assertTrue(variants.size() == 8, "Missing wax or oxidation variant for " + base);
            for (var item : variants) {
                var block = net.minecraft.world.level.block.Block.byItem(item);
                h.assertTrue(BlueprintMaterials.matchesState(base.defaultBlockState(), block.defaultBlockState()), "Variant rejected");
            }
        }
        var counts = BlueprintMaterials.alternatives(Map.of(Blocks.COPPER_GRATE.asItem(), 2,
                Blocks.WAXED_WEATHERED_COPPER_GRATE.asItem(), 3));
        h.assertTrue(counts.size()==1 && counts.containsValue(5), "Grate quantities must share a single row");
        h.assertTrue(!BlueprintMaterials.matches(Blocks.COPPER_GRATE.defaultBlockState(),
                Blocks.WAXED_CUT_COPPER_SLAB.defaultBlockState()), "Shapes must stay distinct");
        for (var tier : ClimateBlueprints.TIERS) {
            var plan = ClimateStation.plan(tier);
            for (int y=0; y<=1; y++) {
                var cell = new BlockPos(-1,y,0);
                h.assertTrue(plan.parts().stream().anyMatch(part -> part.position().equals(cell)
                        && part.state().is(CreateCityExpansionCore.MINE_FRAME.get())), "Missing facade frame at " + cell);
            }
        }
        h.succeed();
    }
}
