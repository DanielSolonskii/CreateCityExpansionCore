package com.example.examplemod.climate;

import com.example.examplemod.devtools.BlueprintEditorFiles;
import com.example.examplemod.devtools.BlueprintEditorWorld;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import com.example.examplemod.multiblock.MineBlueprints;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

import java.nio.file.Files;
import java.nio.file.Path;

@net.neoforged.neoforge.gametest.GameTestHolder("createcityexpansioncore")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class ClimateEditorGameTest {
    @GameTest(template="auger_empty")
    public static void rotatedEditorRoundTrip(GameTestHelper h) throws Exception {
        Path root=Files.createTempDirectory("ccec-climate-editor");
        Files.createFile(root.resolve("build.gradle"));
        for(var tier:Tier.values())copyResource(root,MineBlueprints.RESOURCE_DIRECTORY+"/"+MineBlueprints.fileName(tier));
        for(var tier:ClimateBlueprints.TIERS)copyResource(root,ClimateBlueprints.file(tier));
        var project=BlueprintEditorFiles.open(root);
        var world=h.getLevel();
        // Large rotated builds extend beyond the template. Keep them above neighbouring workstation fixtures.
        var anchor=h.absolutePos(BlockPos.ZERO).above(130);
        try{
            for(var tier:ClimateBlueprints.TIERS){
                var plan=ClimateStation.plan(tier);
                Direction facing=Direction.Plane.HORIZONTAL.stream().toList().get(tier.ordinal()+1);
                var target=anchor.east(tier.level()*32);
                var positions=plan.parts().stream().map(p->plan.worldPosition(p.position(),target,facing)).toList();
                var bounds=net.minecraft.world.level.levelgen.structure.BoundingBox.encapsulatingPositions(positions).orElseThrow();
                var min=new BlockPos(bounds.minX(),bounds.minY(),bounds.minZ());
                var max=new BlockPos(bounds.maxX(),bounds.maxY()+1,bounds.maxZ());
                for(int cx=min.getX()>>4;cx<=(max.getX()>>4);cx++)
                    for(int cz=min.getZ()>>4;cz<=(max.getZ()>>4);cz++)world.getChunk(cx,cz);
                BlueprintEditorWorld.place(world,plan,target,facing);
                // The added block persists into subsequent tiers after saving the base.
                if(tier==Tier.I)world.setBlockAndUpdate(new BlockPos(target.getX(),max.getY(),target.getZ()),Blocks.GOLD_BLOCK.defaultBlockState());
                var capture=BlueprintEditorWorld.capture(world,min,max);
                h.assertTrue(capture.preview(tier).structure()==Structure.CLIMATE,"Selection must resolve to climate");
                project=BlueprintEditorFiles.replace(project,tier,capture);
                var restored=BlueprintEditorFiles.open(root).climatePlans().get(tier);
                h.assertTrue(restored.parts().equals(ClimateStation.plan(tier).parts()),"File and live plan agree");
                h.assertTrue(restored.parts().stream().anyMatch(p->p.state().is(Blocks.GOLD_BLOCK)),"Edited base persists");
            }
        }finally{
            ClimateBlueprints.override(null);
            try(var paths=Files.walk(root)){
                for(var path:paths.sorted(java.util.Comparator.reverseOrder()).toList())Files.delete(path);
            }
        }
        h.succeed();
    }
    private static void copyResource(Path root,String path) throws Exception {
        var file=root.resolve("src/main/resources").resolve(path);
        Files.createDirectories(file.getParent());
        try(var in=ClimateEditorGameTest.class.getClassLoader().getResourceAsStream(path)){Files.copy(in,file);}
    }
}
