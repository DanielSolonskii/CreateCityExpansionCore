package com.example.examplemod.livestock;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import com.simibubi.create.content.kinetics.belt.BeltBlock;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public class FarmGatewayTest {
    @GameTest(template="auger_empty")
    public static void farmPorts(GameTestHelper test) {
        var level = test.getLevel();
        var origin = test.absolutePos(BlockPos.ZERO).above(48);
        for (var farm : List.of(FishPlan.current(), FishPlan.poultry(), FishPlan.barn())) {
            for (var face : Direction.Plane.HORIZONTAL) {
                var layout = farm.plan;
                var occupied = layout.parts().stream().map(part -> part.position()).collect(java.util.stream.Collectors.toSet());
                for (var port : List.of(farm.input, farm.output)) {
                    test.assertTrue(port.getY() == 1, "Raised gateway");
                    for (int z = 0; z >= -2; z--) {
                        test.assertFalse(occupied.contains(new BlockPos(port.getX(), 0, z)), "Clear belt route");
                    }
                    test.assertFalse(occupied.contains(port.north()), "Funnel space");
                    var start = layout.worldPosition(port.below(), origin, face);
                    var end = start.relative(face, 2);
                    var shaft = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:shaft")).defaultBlockState().setValue(BlockStateProperties.AXIS, face.getClockWise().getAxis());
                    level.setBlockAndUpdate(start, shaft);
                    level.setBlockAndUpdate(end, shaft);
                    BeltConnectorItem.createBelts(level, start, end);
                    BeltBlock.initBelt(level, start);
                    test.assertTrue(level.getBlockEntity(start) instanceof BeltBlockEntity, "Belt below port");
                    for (int n=0; n<=2; n++) level.removeBlock(start.relative(face,n),false);
                }
                checkPorts(test, farm, origin, face);
                checkPorts(test, farm.withPortHeight(true), origin, face);
            }
        }
        test.succeed();
    }

    private static void checkPorts(GameTestHelper test, FishPlan farm, BlockPos center, Direction face) {
        var level=test.getLevel();
        var controller=farm.plan.parts().stream().filter(p->p.position().equals(BlockPos.ZERO)).findFirst().orElseThrow().state();
        level.setBlockAndUpdate(center, controller.setValue(Fishery.Station.FACING,face));
        var input=farm.plan.worldPosition(farm.input,center,face);
        var output=farm.plan.worldPosition(farm.output,center,face);
        for(var port:List.of(input,output)) level.setBlockAndUpdate(port,CreateCityExpansionCore.MINE_GATEWAY.get().defaultBlockState());
        var machine=(FishFarm)level.getBlockEntity(center);
        var feed=machine.barn?Items.WHEAT:machine.birds?Items.WHEAT_SEEDS:Fishery.FEED.get();
        var handler=level.getCapability(Capabilities.ItemHandler.BLOCK,input,face);
        test.assertTrue(handler!=null && handler.insertItem(0,new ItemStack(feed),false).isEmpty()
            && machine.feed.getStackInSlot(0).is(feed),"Belt input reaches feed inventory");
        test.assertTrue(machine.gatewayPosition(false).equals(output) && Fishery.inputAt(level,output)==null,"Separate output");
        test.assertTrue(machine.inputScreen(input.above()) && !machine.inputScreen(output.above()),"Display roles");
        for(var pos:List.of(input,output,center)) level.removeBlock(pos,false);
    }
}
