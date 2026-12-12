package com.example.examplemod.quarry;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.devtools.BlueprintEditorWorld;
import com.example.examplemod.electrical.MinePowerPortDevice;
import com.example.examplemod.mine.MineGatewayBlockEntity;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder(Quarry.ID)
@PrefixGameTestTemplate(false)
public final class QuarryGameTest {
    private static void press(net.minecraft.server.level.ServerPlayer player,BlockPos origin,Direction facing,double across){
        var right=facing.getCounterClockWise();
        var pos=across>=16?origin.relative(right):origin;
        var point=net.minecraft.world.phys.Vec3.atCenterOf(origin).relative(right,across/16-.5).relative(facing,.5);
        var world=player.serverLevel();
        var hit=new net.minecraft.world.phys.BlockHitResult(point,facing,pos,false);
        world.getBlockState(pos).useWithoutItem(world,player,hit);
    }

    @GameTest(template="auger_empty")
    public static void beltAndGateway(GameTestHelper h){
        var level=h.getLevel();
        var layout=QuarryPlan.current();
        var counts=layout.plan.materials(false);
        var connector=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(com.example.examplemod.belt.ShelfConnector.ID);
        h.assertTrue(counts.getOrDefault(connector,0)==1 && counts.getOrDefault(QuarryPlan.createBlock("shaft").asItem(),0)==2,"One belt and two end shafts");
        h.assertTrue(counts.getOrDefault(Quarry.CONTROLLER.get().asItem(),0)==1,"Both console halves use one item");
        var materials=QuarryFloor.materials(layout.plan,false);
        h.assertTrue(materials.entrySet().stream().anyMatch(e->e.getKey().contains(Items.GRANITE)
                && e.getKey().contains(Items.COBBLESTONE) && e.getValue()==35),"One interchangeable floor group");
        h.assertTrue(!QuarryFloor.accepts(Blocks.DIRT.defaultBlockState())
                && !QuarryFloor.accepts(Blocks.AIR.defaultBlockState()),"Reject soil and gaps");
        int offset=0;
        for(var facing:Direction.Plane.HORIZONTAL){
            var origin=h.absolutePos(new BlockPos(2,30+offset,2));
            offset+=16;
            BlueprintEditorWorld.place(level,layout.plan,origin,facing);
            var controller=(QuarryMachine)level.getBlockEntity(origin);
            var state=level.getBlockState(origin);
            var wing=QuarryController.other(state,origin);
            h.assertTrue(level.getBlockState(wing)==state.setValue(QuarryController.WING,true),"Console aligned facing "+facing);
            int stones=0;
            for(var part:layout.plan.parts()){
                if(!QuarryFloor.cell(layout.plan,part))continue;
                var floor=layout.plan.worldPosition(part.position(),origin,facing);
                level.setBlockAndUpdate(floor,(stones++%2==0?Blocks.GRANITE:Blocks.COBBLESTONE).defaultBlockState());
            }
            h.assertTrue(stones==35,"All floor positions and no walls");
            controller.work(level);
            h.assertTrue(controller.telemetry().assembled(),"Shelf belt assembled facing "+facing);
            var outlet=layout.plan.worldPosition(layout.gateway,origin,facing);
            var front=com.example.examplemod.multiblock.MineBlueprints.rotation(facing).rotate(layout.liftOutput);
            h.assertTrue(level.isEmptyBlock(outlet.relative(front)) && level.isEmptyBlock(outlet.below()),"Automation fits in front and under gateway");
            var buffer=((MineGatewayBlockEntity)level.getBlockEntity(outlet)).output();
            buffer.insertExact(new ItemStack(Items.STONE,2));
            for(var side:new Direction[]{front,Direction.DOWN}){
                var handler=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,outlet,side);
                h.assertTrue(handler!=null && handler.extractItem(0,1,false).is(Items.STONE),"Extract through "+side);
            }
            var segment=layout.plan.worldPosition(layout.lift.above(),origin,facing);
            var belt=(com.simibubi.create.content.kinetics.belt.BeltBlockEntity)level.getBlockEntity(segment);
            var tag=belt.saveWithFullMetadata(level.registryAccess());
            tag.remove("CcecShelf");belt.loadWithComponents(tag,level.registryAccess());
            h.assertTrue(!QuarryBelt.matches(level,segment,layout,layout.lift.above(),facing),"Plain belt rejected");
            var next=state.setValue(QuarryController.FACING,facing.getClockWise());
            h.assertTrue(Quarry.CONTROLLER.get().turn(level,origin,next),"Rotate both console halves");
            h.assertTrue(level.isEmptyBlock(wing) && level.getBlockEntity(origin)==controller
                    && level.getBlockState(QuarryController.other(next,origin))==next.setValue(QuarryController.WING,true),
                    "Turn keeps controller data and moves just the wing");
        }
        h.succeed();
    }
    @GameTest(template="auger_empty")
    public static void productionAndSamples(GameTestHelper h) throws Exception {
        var world=h.getLevel();var layout=QuarryPlan.current();var facing=Direction.WEST;
        var pos=h.absolutePos(new BlockPos(2,115,2));
        BlueprintEditorWorld.place(world,layout.plan,pos,facing);
        var machine=(QuarryMachine)world.getBlockEntity(pos);
        var manager=CityManager.get(world.getServer().overworld());
        var player=net.neoforged.neoforge.common.util.FakePlayerFactory.get(world,new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"QuarryTest"));
        var city=manager.createCity("Quarry test",player.getUUID(),pos.west(4096));
        var paint=com.example.examplemod.machine.MachinePanels.COLOR;
        var spray=com.example.examplemod.CreateCityExpansionCore.PANEL_PAINTER.get().getDefaultInstance();
        var wing=QuarryController.other(machine.getBlockState(),pos);
        for(var target:new BlockPos[]{wing,pos}){
            var color=target.equals(pos)?net.minecraft.world.item.DyeColor.BLUE:net.minecraft.world.item.DyeColor.WHITE;
            net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,spray,t->t.putString("PanelColor",color.getName()));
            var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(target),facing,target,false);
            var context=new net.minecraft.world.item.context.UseOnContext(world,player,net.minecraft.world.InteractionHand.MAIN_HAND,spray,hit);
            int before=spray.getDamageValue();
            spray.getItem().onItemUseFirst(spray,context);
            h.assertTrue(world.getBlockState(wing).getValue(paint)==color && machine.getBlockState().getValue(paint)==color,"Spraying either half paints both");
            h.assertTrue(spray.getDamageValue()==before+1,"One spray for two halves");
            spray.getItem().onItemUseFirst(spray,context);
            h.assertTrue(spray.getDamageValue()==before+1,"No wear for the same colour");
        }
        machine.bind(player);machine.work(world);
        h.assertTrue(machine.telemetry().state().equals("RESEARCH_REQUIRED"),"City starts with quarry locked: "+machine.telemetry());
        manager.unlockBlueprintTier(city.getId(),Structure.QUARRY,Tier.I);machine.work(world);
        h.assertTrue(machine.telemetry().state().equals("NO_POWER"),"Electricity required");
        var port=layout.plan.worldPosition(layout.port,pos,facing);
        var device=DevicesSavedData.load(world).getDevice(port,MinePowerPortDevice.class);
        var volts=MinePowerPortDevice.class.getDeclaredField("voltage");volts.setAccessible(true);volts.setDouble(device,550);
        var watts=MinePowerPortDevice.class.getDeclaredField("power");watts.setAccessible(true);watts.setDouble(device,10000);
        var buffer=((MineGatewayBlockEntity)world.getBlockEntity(layout.plan.worldPosition(layout.gateway,pos,facing))).output();
        h.assertTrue(QuarryRocks.rocks.size()==12,"Twelve rock types including stone and limestone");
        var limestone=QuarryRocks.find("create:limestone");
        h.assertTrue(limestone!=null && limestone.sample() && limestone.rate()==2,
                "Limestone needs a sample and yields two blocks per minute");
        press(player,pos,facing,20);
        h.assertTrue(machine.arrowDepth(1,3)==1 && machine.arrowDepth(-1,3)==0 && machine.arrowDepth(1,10)==0,"Right key depresses and returns independently");
        h.assertTrue(!machine.sampleId().equals("minecraft:stone"),"Right key on wing selects next sample");
        press(player,pos,facing,5);
        h.assertTrue(machine.sampleId().equals("minecraft:stone"),"Left key on main half restores previous sample");
        var head=layout.plan.worldPosition(layout.bridge.offset(4,-6,0),pos,facing);
        var headState=world.getBlockState(head);
        world.removeBlock(head,false);
        machine.work(world);
        h.assertTrue(!machine.telemetry().assembled() && machine.bridge.pieces.isEmpty(),"Missing cutting head prevents startup");
        world.setBlockAndUpdate(head,headState);
        machine.loadWithComponents(machine.saveWithFullMetadata(world.registryAccess()),world.registryAccess());
        for(int i=0;i<1200;i++)machine.work(world);
        h.assertTrue(buffer.itemCount()==64 && buffer.handler().getStackInSlot(0).is(Items.STONE),"One full stack of stone per minute");
        h.assertTrue(machine.bridge.pieces.size()==16 && world.isEmptyBlock(head),"Real bridge blocks leave their mountings");
        machine.loadWithComponents(machine.saveWithFullMetadata(world.registryAccess()),world.registryAccess());
        h.assertTrue(machine.bridge.pieces.size()==16,"Running bridge survives a save/load");
        for(int i=0;i<7;i++)machine.change(player,1);
        h.assertTrue(machine.sampleId().equals("minecraft:stone"),"Cycle skips undiscovered Create rocks");
        var rock=QuarryRocks.find("create:asurine");
        var sample=new ItemStack(rock.item());
        machine.sample(player,sample);
        h.assertTrue(sample.getCount()==1 && QuarrySamples.get(world).knows(city.getId(),rock.id()),"Non-consuming city-wide sample unlock");
        var second=new QuarryMachine(pos.above(20),machine.getBlockState());
        second.setLevel(world);second.bind(player);
        for(int i=0;i<7;i++)second.change(player,1);
        h.assertTrue(second.sampleId().equals(rock.id()),"Another controller in the same city sees the sample");
        for(int i=0;i<1200;i++)machine.work(world);
        h.assertTrue(buffer.handler().getStackInSlot(1).is(rock.item()) && buffer.handler().getStackInSlot(1).getCount()==16,"Sixteen Create rocks per minute");
        press(player,pos,facing,27.5);
        h.assertTrue(machine.pauseDepth(20)==1,"Pause remains latched");
        for(int i=0;i<100;i++)machine.work(world);
        h.assertTrue(buffer.itemCount()==80 && machine.telemetry().state().equals("PAUSED"),"Manual pause");
        for(var part:layout.moving.entrySet()){
            var dock=layout.plan.worldPosition(part.getKey(),pos,facing);
            h.assertTrue(machine.bridge.matches(com.example.examplemod.multiblock.MineBlueprints.rotate(part.getValue(),
                    com.example.examplemod.multiblock.MineBlueprints.rotation(facing)),world.getBlockState(dock)),"Parked block at "+dock);
        }
        press(player,pos,facing,27.5);
        h.assertTrue(machine.pauseDepth(20)==0,"Resume releases pause key");
        for(int i=0;i<buffer.handler().getSlots();i++)buffer.handler().setStackInSlot(i,new ItemStack(Items.DIRT,64));
        for(int i=0;i<100;i++)machine.work(world);
        h.assertTrue(machine.telemetry().state().equals("OUTPUT_BLOCKED"),"Full gateway holds one product");
        machine.sample(player,new ItemStack(Items.DEEPSLATE));
        var nbt=machine.saveWithFullMetadata(world.registryAccess());
        machine.loadWithComponents(nbt,world.registryAccess());
        buffer.handler().setStackInSlot(0,ItemStack.EMPTY);machine.work(world);
        h.assertTrue(buffer.handler().getStackInSlot(0).is(rock.item()) && buffer.handler().getStackInSlot(0).getCount()==1,"Old product delivered once after reload before switching");
        buffer.handler().setStackInSlot(1,ItemStack.EMPTY);
        for(int i=0;i<19;i++)machine.work(world);
        h.assertTrue(buffer.handler().getStackInSlot(1).is(Items.DEEPSLATE),"Produces intact deepslate");
        world.setBlockAndUpdate(layout.plan.worldPosition(layout.bridge.offset(3,-4,0),pos,facing),Blocks.DIRT.defaultBlockState());
        machine.loadWithComponents(machine.saveWithFullMetadata(world.registryAccess()),world.registryAccess());machine.work(world);
        h.assertTrue(!machine.telemetry().assembled(),"The excavated cutting volume must stay clear");
        world.removeBlock(layout.plan.worldPosition(layout.bridge.offset(3,-4,0),pos,facing),false);
        machine.loadWithComponents(machine.saveWithFullMetadata(world.registryAccess()),world.registryAccess());
        machine.work(world);
        h.assertTrue(world.isEmptyBlock(head),"Restarted before controller removal");
        var rod=head.above();
        world.setBlockAndUpdate(rod,Blocks.BRICKS.defaultBlockState());
        world.removeBlock(QuarryController.other(machine.getBlockState(),pos),false);
        h.assertTrue(world.isEmptyBlock(pos),"Removing the console wing dismantles the main half");
        h.assertTrue(world.getBlockState(rod).is(Blocks.BRICKS),"Parking preserves an occupied mounting");
        var drops=world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(pos).inflate(2),e->e.getItem().is(QuarryPlan.createBlock("piston_extension_pole").asItem()));
        h.assertTrue(drops.stream().mapToInt(e->e.getItem().getCount()).sum()==1,"Exactly one obstructed rod returned");
        h.assertTrue(world.getBlockState(head).is(headState.getBlock()),"Breaking controller returns the head");
        h.succeed();
    }
}
