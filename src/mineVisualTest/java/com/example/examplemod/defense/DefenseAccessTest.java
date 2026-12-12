package com.example.examplemod.defense;

import com.example.examplemod.devtools.BlueprintEditorWorld;
import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class DefenseAccessTest {
    @GameTest(template="auger_empty")
    public static void roofAccess(GameTestHelper h){
        var level=h.getLevel();
        var plan=DefenseBattery.plan(Tier.IV);
        var anchor=h.absolutePos(BlockPos.ZERO).above(100);
        var facing=Direction.WEST;
        for(var part:plan.parts()) level.getChunkAt(plan.worldPosition(part.position(),anchor,facing));
        BlueprintEditorWorld.place(level,plan,anchor,facing);
        var entrance=plan.worldPosition(new BlockPos(10,0,10),anchor,facing);
        var closed=level.getBlockState(entrance);
        var door=(DoorBlock)closed.getBlock();
        h.assertTrue(closed.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER
                && level.getBlockState(entrance.above()).getValue(DoorBlock.HALF)==DoubleBlockHalf.UPPER,"incomplete door");
        h.assertTrue(plan.materials(false).get(door.asItem())==1,"door listed twice");
        door.setOpen(null,level,closed,entrance,true);
        h.assertTrue(level.getBlockState(entrance).getValue(DoorBlock.OPEN),"door did not open");
        for(int x:new int[]{12,11,9}){
            var floor=plan.worldPosition(new BlockPos(x,-1,10),anchor,facing);
            h.assertTrue(level.getBlockState(floor).isFaceSturdy(level,floor,Direction.UP)
                    && level.isEmptyBlock(floor.above()) && level.isEmptyBlock(floor.above(2)),"blocked doorway approach");
        }
        var shaft=plan.worldPosition(new BlockPos(8,0,10),anchor,facing);
        for(int i=0;i<4;i++){
            var rung=shaft.above(i);
            var state=level.getBlockState(rung);
            h.assertTrue(state.is(Blocks.LADDER) && state.canSurvive(level,rung),"missing ladder support");
        }
        h.assertTrue(level.isEmptyBlock(shaft.above(4)) && level.isEmptyBlock(shaft.above(5)),"blocked hatchway");
        var landing=plan.worldPosition(new BlockPos(9,2,10),anchor,facing);
        h.assertTrue(level.getBlockState(landing).isFaceSturdy(level,landing,Direction.UP)
                && level.isEmptyBlock(landing.above()) && level.isEmptyBlock(landing.above(2)),"blocked roof landing");
        var hatch=plan.worldPosition(new BlockPos(7,8,14),anchor,facing);
        var lid=level.getBlockState(hatch);
        var open=net.minecraft.world.level.block.TrapDoorBlock.OPEN;
        h.assertTrue(lid.is(Blocks.WAXED_WEATHERED_COPPER_TRAPDOOR) && !lid.getValue(open),"missing closed balcony hatch");
        for(int i=1;i<=5;i++){
            var rung=hatch.below(i);
            var ladder=level.getBlockState(rung);
            h.assertTrue(ladder.is(Blocks.LADDER) && ladder.canSurvive(level,rung)
                    && ladder.getValue(net.minecraft.world.level.block.LadderBlock.FACING)==lid.getValue(net.minecraft.world.level.block.TrapDoorBlock.FACING),"broken balcony climb");
        }
        h.assertTrue(level.getBlockState(hatch.below(6)).isFaceSturdy(level,hatch.below(6),Direction.UP),"missing roof approach");
        level.setBlockAndUpdate(hatch,lid.setValue(open,true));
        var climber=net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
        climber.setPos(hatch.getX()+0.5,hatch.getY(),hatch.getZ()+0.5);
        h.assertTrue(climber.onClimbable(),"open hatch cannot continue ladder");
        var balcony=plan.worldPosition(new BlockPos(6,8,14),anchor,facing);
        h.assertTrue(level.getBlockState(balcony).isFaceSturdy(level,balcony,Direction.UP)
                && level.isEmptyBlock(balcony.above()) && level.isEmptyBlock(balcony.above(2))
                && level.isEmptyBlock(hatch.above()) && level.isEmptyBlock(hatch.above(2)),"blocked balcony exit");
        h.succeed();
    }
}
