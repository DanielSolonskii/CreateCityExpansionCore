package com.example.examplemod.sawmill;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.devtools.BlueprintEditorWorld;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.MineBlueprints;
import com.example.examplemod.electrical.MinePowerPortDevice;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.Container;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;

@GameTestHolder(Sawmill.ID)
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class SawmillGameTest {
    @GameTest(template="auger_empty",timeoutTicks=90)
    public static void joinedGrowthChambers(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(1, 50, 1));
        var casing = Sawmill.TRESTLE.get().defaultBlockState();
        var east = net.minecraft.world.level.block.PipeBlock.PROPERTY_BY_DIRECTION.get(Direction.EAST);
        var west = net.minecraft.world.level.block.PipeBlock.PROPERTY_BY_DIRECTION.get(Direction.WEST);
        var down = net.minecraft.world.level.block.PipeBlock.PROPERTY_BY_DIRECTION.get(Direction.DOWN);
        var up = net.minecraft.world.level.block.PipeBlock.PROPERTY_BY_DIRECTION.get(Direction.UP);
        // Top-down placement with blueprint flags also covers existing isolated block states.
        for (int y = 19; y >= 0; y--) level.setBlock(pos.above(y), casing, 2 | 16);
        level.setBlockAndUpdate(pos.above(5).east(), casing.setValue(com.example.examplemod.machine.MachinePanels.COLOR, net.minecraft.world.item.DyeColor.RED));
        helper.runAtTickTime(12, () -> {
            int planting = level.getBlockState(pos).getValue(BiotechBlock.PLANTING);
            for (int y = 0; y < 20; y++) {
                var state = level.getBlockState(pos.above(y));
                helper.assertTrue(state.getValue(BiotechBlock.PLANTING) == planting, "Every storey keeps the same planting");
                helper.assertTrue(state.getValue(BiotechBlock.GROWTH) == y % 3, "Pattern is relative to the base: " + y);
                helper.assertTrue(state.getValue(down) == (y > 0) && state.getValue(up) == (y < 19), "Only the bottom has soil and only the top has a lid");
            }
            helper.assertTrue(level.getBlockState(pos.above(5)).getValue(east) && level.getBlockState(pos.above(5).east()).getValue(west), "Different colours share an open wall");
            helper.assertTrue(level.getBlockState(pos.above(5).east()).getValue(BiotechBlock.PLANTING) != planting,
                    "Face-adjacent columns use different plantings");
            level.removeBlock(pos.above(5).east(), false);
            level.removeBlock(pos.above(3), false);
        });
        helper.runAtTickTime(24, () -> {
            helper.assertTrue(!level.getBlockState(pos.above(5)).getValue(east), "Exterior pane restored");
            helper.assertTrue(!level.getBlockState(pos.above(2)).getValue(up) && !level.getBlockState(pos.above(4)).getValue(down), "Split column gets a lid and a soil bed");
            helper.assertTrue(level.getBlockState(pos.above(19)).getValue(BiotechBlock.GROWTH) == 15 % 3, "Upper growth restarts at its new base");
            level.setBlockAndUpdate(pos.above(3), casing);
        });
        helper.runAtTickTime(36, () -> {
            helper.assertTrue(level.getBlockState(pos.above(19)).getValue(BiotechBlock.GROWTH) == 19 % 3, "Rejoined column grows through section boundaries");
            helper.assertTrue(level.getBlockState(pos.above(4)).getValue(down), "Extra soil removed");
            helper.succeed();
        });
    }
    @GameTest(template="auger_empty", timeoutTicks=60)
    public static void manualTerrariumPlanting(GameTestHelper helper) {
        var level = helper.getLevel();
        var base = helper.absolutePos(new BlockPos(1, 70, 1));
        var casing = Sawmill.TRESTLE.get().defaultBlockState();
        for (int y = 0; y < 5; y++) level.setBlockAndUpdate(base.above(y), casing);
        level.setBlockAndUpdate(base.east(), casing);
        int automatic = Math.floorMod(base.getX() - base.getZ(), 3);
        int chosen = (automatic + 1) % 3;
        helper.runAtTickTime(6, () -> {
            var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
            var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
            var tool = Sawmill.TOOL.get();
            player.setItemInHand(hand, tool.getDefaultInstance());
            player.setShiftKeyDown(true);
            tool.use(level, player, hand);
            player.setShiftKeyDown(false);
            var middle = base.above(2);
            var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(middle), Direction.NORTH, middle, false);
            var use = new net.minecraft.world.item.context.UseOnContext(player, hand, hit);
            for (int click = 1; click <= 4; click++) {
                tool.useOn(use);
                for (int y = 0; y < 5; y++)
                    helper.assertTrue(level.getBlockState(base.above(y)).getValue(BiotechBlock.PLANTING) == (automatic + click) % 3,
                            "Clicking the middle immediately cycles every section");
            }
            helper.assertTrue(((VineNode)level.getBlockEntity(base.east())).planting() < 0, "Neighbour stays automatic");
            var node = (VineNode)level.getBlockEntity(base);
            var restored = new VineNode(base, level.getBlockState(base));
            restored.loadWithComponents(node.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
            helper.assertTrue(restored.planting() == chosen, "Manual planting survives save and load");
            level.setBlockAndUpdate(base.below(), casing);
            level.setBlockAndUpdate(base.above(5), casing);
            level.removeBlock(middle, false);
        });
        helper.runAtTickTime(24, () -> {
            for (int y = -1; y <= 5; y++) if (y != 2)
                helper.assertTrue(level.getBlockState(base.above(y)).getValue(BiotechBlock.PLANTING) == chosen,
                        "Split and extended columns retain the selected planting");
            helper.succeed();
        });
    }
    @GameTest(template="auger_empty")
    public static void bladeMounts(GameTestHelper helper){
        var world=helper.getLevel();
        var root=helper.absolutePos(new BlockPos(1,52,1));
        for(var facing:Direction.Plane.HORIZONTAL){
            for(var mount:CircularSaw.Mount.values()){
                var saw=Sawmill.SAW.get();
                var foot=saw.defaultBlockState().setValue(CircularSaw.FACING,facing).setValue(CircularSaw.MOUNT,mount);
                world.setBlockAndUpdate(root,foot);
                saw.setPlacedBy(world,root,foot,null,net.minecraft.world.item.ItemStack.EMPTY);
                for(int i=0;i<9;i++)helper.assertTrue(world.getBlockState(root.offset(CircularSaw.offset(foot,i)))==foot.setValue(CircularSaw.CELL,i),"Complete saw: "+mount+"/"+facing);
                world.removeBlock(root.offset(CircularSaw.offset(foot,8)),false);
                for(int i=0;i<9;i++)helper.assertTrue(world.isEmptyBlock(root.offset(CircularSaw.offset(foot,i))),"Removal leaves no blade fragments");
            }
        }
        helper.succeed();
    }
    @GameTest(template="auger_empty")
    public static void wrenchAndPaint(GameTestHelper helper){
        var world=helper.getLevel();
        var root=helper.absolutePos(new BlockPos(1,52,1));
        var player=net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(world);
        var tool=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("create:wrench")).getDefaultInstance();
        var foot=Sawmill.SAW.get().defaultBlockState();
        world.setBlockAndUpdate(root,foot);
        Sawmill.SAW.get().setPlacedBy(world,root,foot,null,tool);
        var tip=root.offset(CircularSaw.offset(foot,8));
        var clicked=world.getBlockState(tip);
        helper.assertTrue(WorkshopWrench.paintSaw(player,tip,clicked,net.minecraft.world.item.DyeColor.BLUE,Direction.UP,tool),"Paint from a peripheral cell");
        var rotated=foot.setValue(CircularSaw.FACING,Direction.EAST);
        var obstacle=root.offset(CircularSaw.offset(rotated,8));
        world.setBlockAndUpdate(obstacle,Blocks.STONE.defaultBlockState());
        helper.assertTrue(!WorkshopWrench.rotate(player,tip,clicked,CircularSaw.FACING,Direction.EAST,Direction.UP,tool),"Occupied volume rejects rotation");
        for(int i=0;i<9;i++)helper.assertTrue(world.getBlockState(root.offset(CircularSaw.offset(foot,i))).getValue(CircularSaw.PAINT)==net.minecraft.world.item.DyeColor.BLUE,"Original saw stays fully painted");
        world.removeBlock(obstacle,false);
        helper.assertTrue(WorkshopWrench.rotate(player,tip,world.getBlockState(tip),CircularSaw.FACING,Direction.EAST,Direction.UP,tool),"Wrench turns all nine cells");
        for(int i=0;i<9;i++){
            var cell=world.getBlockState(root.offset(CircularSaw.offset(rotated,i)));
            helper.assertTrue(CircularSaw.matches(cell,rotated.setValue(CircularSaw.CELL,i)) && cell.getValue(CircularSaw.PAINT)==net.minecraft.world.item.DyeColor.BLUE,"Orientation and paint survive rotation");
        }
        helper.succeed();
    }
    @GameTest(template="auger_empty")
    public static void grafting(GameTestHelper helper){
        var level=helper.getLevel();
        var source=helper.absolutePos(new BlockPos(1,40,1));var target=source.offset(1,0,1);
        level.setBlockAndUpdate(source,Sawmill.TRESTLE.get().defaultBlockState());
        level.setBlockAndUpdate(target,Blocks.GLASS.defaultBlockState());
        var second=target.east();level.setBlockAndUpdate(second,Sawmill.TRESTLE.get().defaultBlockState());
        var player=net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        var tool=Sawmill.TOOL.get();var stack=tool.getDefaultInstance();var hand=net.minecraft.world.InteractionHand.MAIN_HAND;
        player.setItemInHand(hand,stack);player.setShiftKeyDown(false);
        java.util.function.BiConsumer<BlockPos,net.minecraft.world.phys.Vec3> click=(pos,local)->tool.useOn(new net.minecraft.world.item.context.UseOnContext(player,hand,
            new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atLowerCornerOf(pos).add(local),Direction.UP,pos,false)));
        var top=new net.minecraft.world.phys.Vec3(.5,1,.5);
        var garden=VineGarden.get(level);
        click.accept(source,top);click.accept(target,top);
        click.accept(second,top);click.accept(target,top);
        helper.assertTrue(garden.sources(target).size()==2,"Two casings attach to a glass face, including a diagonal source");
        var loaded=VineGarden.load(garden.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),level.registryAccess());
        helper.assertTrue(loaded.sources(target).size()==2,"World storage restores incoming and outgoing connections");
        int port=garden.links(source).iterator().next().socket();
        player.setShiftKeyDown(true);click.accept(source,VineLink.port(port).add(0,.108,0));
        helper.assertTrue(garden.sources(target).equals(java.util.Set.of(second)),"Removing one fitting preserves its neighbor");
        click.accept(target,top);helper.assertTrue(garden.sources(target).isEmpty(),"Sneak-use clears incoming links");
        player.setShiftKeyDown(false);click.accept(source,top);click.accept(target,top);level.removeBlock(target,false);
        helper.assertTrue(garden.links(source).isEmpty(),"Breaking the target releases its socket");
        var wall = source.east();
        level.setBlockAndUpdate(wall,Blocks.GLASS.defaultBlockState());
        for (int i=0;i<4;i++) {
            click.accept(source,top);
            int expected = Grafter.selected(stack,level,player.getUUID()).pattern();
            click.accept(wall,top);
            helper.assertTrue(garden.links(source).size()==i+1,"Four sockets can feed one target face");
            helper.assertTrue(garden.links(source).stream().anyMatch(v->v.pattern()==expected),"Preview pattern is installed");
        }
        var original=java.util.List.copyOf(garden.links(source));
        var chosen=original.get(0);
        player.setShiftKeyDown(true);
        tool.use(level,player,hand);
        player.setShiftKeyDown(false);
        click.accept(source,VineLink.port(chosen.socket()).add(0,.108,0));
        var restored=VineGarden.load(garden.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),level.registryAccess());
        for (var v:original) {
            int expected=(v.pattern()+(v.socket()==chosen.socket()?1:0))%VineLink.PATTERNS;
            helper.assertTrue(restored.links(source).stream().anyMatch(l->l.socket()==v.socket() && l.pattern()==expected),
                    "Composition changes one vine and persists across reload");
        }
        player.setItemInHand(hand,net.minecraft.world.item.ItemStack.EMPTY);helper.succeed();
    }
    @GameTest(template="auger_empty")
    public static void allSocketsAndNeighbors(GameTestHelper helper){
        var level=helper.getLevel();var root=helper.absolutePos(new BlockPos(1,40,1));
        level.setBlockAndUpdate(root,Sawmill.TRESTLE.get().defaultBlockState());
        var used=new java.util.HashSet<Integer>();
        for(var delta:BlockPos.betweenClosed(-1,-1,-1,1,1,1)){
            if(delta.equals(BlockPos.ZERO))continue;
            var target=root.offset(delta);level.setBlockAndUpdate(target,Blocks.STONE.defaultBlockState());
            boolean reachable=false;
            for(var side:Direction.values()){
                for(var face:Direction.values()){
                    var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(target).add(VineLink.normal(face).scale(.5)),face,target,false);
                    var link=VineLink.propose(level,root,side,hit);
                    if(link!=null){used.add(link.socket());reachable=true;}
                }
            }
            // A straight strip can bridge a diagonal on one plane. A corner-only contact
            // in all three axes would require a bend around the casing.
            if (delta.getX()==0 || delta.getY()==0 || delta.getZ()==0)
                helper.assertTrue(reachable,"No exposed surface for "+delta);
            level.removeBlock(target,false);
        }
        helper.assertTrue(used.size()==24,"All four fittings on all six faces can be reached");
        int socket=Direction.NORTH.get3DDataValue()*4;
        var eye=net.minecraft.world.phys.Vec3.atLowerCornerOf(root).add(VineLink.port(socket)).add(0,-1,-2);
        var garden=VineGarden.get(level);
        for(int steps=1;steps<=3;steps++) {
            var vine=VineLink.airborne(level,root,socket,eye,new net.minecraft.world.phys.Vec3(0,0,1),steps);
            helper.assertTrue(vine!=null && vine.direction().y == -1 && vine.steps()==steps,"Free-hanging vine uses chosen length");
            helper.assertTrue(garden.attach(level,root,vine),"Fitting accepts an air vine");
            var copy=VineGarden.load(garden.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),level.registryAccess());
            helper.assertTrue(copy.links(root).contains(vine) && copy.sources(root).isEmpty(),"Air vine survives reload with no target dependency");
            garden.remove(level,root,socket);
        }
        helper.succeed();
    }
    @GameTest(template="auger_empty",timeoutTicks=110)
    public static void rotorCoastsToRest(GameTestHelper helper){
        var level=helper.getLevel();
        var root=helper.absolutePos(new BlockPos(1,48,1));
        var saw=Sawmill.SAW.get();
        var state=saw.defaultBlockState().setValue(CircularSaw.MOUNT,CircularSaw.Mount.FLAT);
        level.setBlockAndUpdate(root,state);
        saw.setPlacedBy(level,root,state,null,net.minecraft.world.item.ItemStack.EMPTY);
        var rotor=(SawRotor)level.getBlockEntity(root);
        helper.onEachTick(()->{
            if(helper.getTick()<30)rotor.drive();
        });
        helper.runAtTickTime(33,()->{
            helper.assertTrue(level.getBlockState(root).getValue(CircularSaw.MOVING),"Blade coasts after drive stops");
            helper.assertTrue(rotor.feed(0)>0 && rotor.feed(1)<rotor.feed(0),"Saddle retracts during coast");
            helper.assertTrue(rotor.angle(1)>rotor.angle(0),"Coasting is still rotating");
        });
        helper.runAtTickTime(75,()->{
            for(int i=0;i<9;i++)helper.assertTrue(!level.getBlockState(root.offset(CircularSaw.offset(state,i))).getValue(CircularSaw.MOVING),"All cells return to their resting mesh");
            helper.assertTrue(rotor.feed(0)==0,"Saddle parks before switching to static geometry");
            helper.assertTrue(rotor.angle(1)==rotor.angle(0),"No more motion");
            helper.succeed();
        });
    }
    @GameTest(template="auger_empty")
    public static void productionAndBlueprint(GameTestHelper helper)throws Exception{
        var world=helper.getLevel();
        var controller=helper.absolutePos(new BlockPos(1,32,1));
        var plan=SawmillPlan.current();
        BlueprintEditorWorld.place(world,plan,controller,Direction.EAST);
        helper.assertTrue(plan.materials(false).get(Sawmill.SAW.get().asItem())==1,"Nine cells cost one saw");
        var positions=plan.parts().stream().map(part->plan.worldPosition(part.position(),controller,Direction.EAST)).toList();
        var lo=controller;var hi=controller;
        for(var pos:positions){lo=new BlockPos(Math.min(lo.getX(),pos.getX()),Math.min(lo.getY(),pos.getY()),Math.min(lo.getZ(),pos.getZ()));
            hi=new BlockPos(Math.max(hi.getX(),pos.getX()),Math.max(hi.getY(),pos.getY()),Math.max(hi.getZ(),pos.getZ()));}
        for (var part : plan.parts()) {
            if (!part.state().is(Sawmill.TRESTLE.get())) continue;
            var posInWorld = plan.worldPosition(part.position(),controller,Direction.EAST);
            var placed = world.getBlockState(posInWorld);
            for (var direction : Direction.values()) {
                boolean hasCasing = world.getBlockState(posInWorld.relative(direction)).is(Sawmill.TRESTLE.get());
                helper.assertTrue(placed.getValue(net.minecraft.world.level.block.PipeBlock.PROPERTY_BY_DIRECTION.get(direction)) == hasCasing,
                        "Rotated blueprint has the same chamber walls as the finished structure");
            }
        }
        var capture=BlueprintEditorWorld.capture(world,lo,hi);
        var captured=capture.preview(Tier.I);
        helper.assertTrue(captured.structure()==Structure.SAWMILL && captured.materials(false).equals(plan.materials(false)),"Rotated sawmill capture can be saved from the editor");
        var machine=(MillMachine)world.getBlockEntity(controller);
        var manager=CityManager.get(world.getServer().overworld());
        // GameTests share a world and nearby fixtures can fall within the same city plot.
        var city=manager.createCity("Sawmill test",java.util.UUID.randomUUID(),controller.east(1024));
        helper.assertTrue(city != null, "The isolated test city has a free plot");
        machine.city=city.getId();
        machine.work(world);
        helper.assertTrue(machine.status.contains("исследование"),"Research gates production");
        manager.unlockBlueprintTier(city.getId(),Structure.SAWMILL,Tier.I);
        var low=controller.offset(-8,-8,-8).toShortString().replace(",","");
        var high=controller.offset(8,8,8).toShortString().replace(",","");
        world.getServer().getCommands().performPrefixedCommand(world.getServer().createCommandSourceStack().withLevel(world),"fillbiome "+low+" "+high+" minecraft:taiga");
        helper.assertTrue(Timber.at(world.getBiome(controller))==Timber.SPRUCE,"Controller selects spruce");
        machine.work(world);
        helper.assertTrue(machine.status.contains("питание"),"No electricity stops production: "+machine.status);
        var trunkBase = plan.parts().stream()
                .filter(part -> DomeTree.examplePart(plan,part) && part.state().is(net.minecraft.tags.BlockTags.LOGS))
                .min(java.util.Comparator.comparingInt(part -> part.position().getY())).orElseThrow();
        var root=plan.worldPosition(trunkBase.position(),controller,Direction.EAST);
        for(var part:plan.parts())if(DomeTree.example(part.state()))world.removeBlock(plan.worldPosition(part.position(),controller,Direction.EAST),false);
        machine.work(world);helper.assertTrue(machine.status.contains("дерево"),"An empty dome cannot cut logs");
        for(int y=0;y<3;y++)world.setBlockAndUpdate(root.above(y),Blocks.STRIPPED_BIRCH_WOOD.defaultBlockState());
        var crown=root.above(3);
        for(var pos:java.util.List.of(crown,crown.north(),crown.south(),crown.east(),crown.west()))world.setBlockAndUpdate(pos,Blocks.CHERRY_LEAVES.defaultBlockState());
        helper.assertTrue(DomeTree.ready(world,plan,controller,Direction.EAST),"Mixed species and a different crown work");
        var port=plan.parts().stream().filter(p->p.state().is(com.example.examplemod.CreateCityExpansionCore.MINE_POWER_PORT.get())).findFirst().orElseThrow();
        var device=DevicesSavedData.load(world).getDevice(plan.worldPosition(port.position(),controller,Direction.EAST),MinePowerPortDevice.class);
        // Supply a known solver result to the real registered EE device for this rate check.
        var volts=MinePowerPortDevice.class.getDeclaredField("voltage");volts.setAccessible(true);volts.setDouble(device,500);
        var watts=MinePowerPortDevice.class.getDeclaredField("power");watts.setAccessible(true);watts.setDouble(device,10000);
        var gateway=plan.parts().stream().filter(p->p.state().is(com.example.examplemod.CreateCityExpansionCore.MINE_GATEWAY.get())).findFirst().orElseThrow();
        var output=((com.example.examplemod.mine.MineGatewayBlockEntity)world.getBlockEntity(plan.worldPosition(gateway.position(),controller,Direction.EAST))).output();
        for(int tick=0;tick<1200;tick++)machine.work(world);
        helper.assertTrue(output.itemCount()==256 && output.handler().getStackInSlot(0).is(Items.SPRUCE_LOG),"Precisely four stacks per minute");
        for(int i=0;i<output.handler().getSlots();i++)output.handler().setStackInSlot(i,new net.minecraft.world.item.ItemStack(Items.STONE,64));
        machine.work(world);helper.assertTrue(machine.status.contains("заполнен"),"Full output pauses the mill");
        var screens = plan.parts().stream().filter(p -> p.block() instanceof com.example.examplemod.machine.MachineDisplayBlock)
                .map(p -> (com.example.examplemod.machine.MachineDisplayBlockEntity)world.getBlockEntity(plan.worldPosition(p.position(),controller,Direction.EAST))).toList();
        helper.assertTrue(screens.size() == 2 && screens.stream().allMatch(screen -> screen.telemetry().production().continuous()
                && screen.telemetry().production().stored() == 640 && screen.telemetry().production().fullness() == 1
                && screen.telemetry().power().voltage() == 500), "Rotated displays report the full gateway and real port voltage");
        var reading = machine.telemetry();
        helper.assertTrue(com.example.examplemod.machine.MachineTelemetry.read(reading.save()).equals(reading)
                && !com.example.examplemod.machine.MachineTelemetry.EMPTY.production().continuous(), "Continuous readings round-trip; legacy instruments keep the cycle");
        var unwired = new com.george_vi.electroenergetics.simulation.SimulationResults(new double[0], 1, null, null, null) {
            @Override public double getVoltageAt(BlockPos pos, int a, int b) { return 0; }
        };
        var bulbs = plan.parts().stream().filter(p -> p.block() instanceof com.george_vi.electroenergetics.content.bulb.BulbBlock)
                .map(p -> plan.worldPosition(p.position(),controller,Direction.EAST)).toList();
        helper.assertTrue(!bulbs.isEmpty(), "The dome has interior bulbs");
        for (var pos : bulbs) {
            DevicesSavedData.load(world).getDevice(pos, com.george_vi.electroenergetics.content.bulb.BulbDevice.class).postTick(unwired);
            helper.assertTrue(world.getBlockState(pos).getValue(com.george_vi.electroenergetics.content.bulb.BulbBlock.LIGHT) == 15,
                    "The powered dome lights unwired bulbs even with full output");
        }
        volts.setDouble(device, 0);
        var saw=plan.parts().stream().filter(p->p.state().is(Sawmill.SAW.get()) && CircularSaw.isFoot(p.state())).findFirst().orElseThrow();
        var footPos=plan.worldPosition(saw.position(),controller,Direction.EAST);
        var rotor=(SawRotor)world.getBlockEntity(footPos);
        helper.assertTrue(rotor!=null && world.getBlockState(footPos).getValue(CircularSaw.MOVING),"Productive ticks engage the saw");
        var stoppedCapture=BlueprintEditorWorld.capture(world,lo,hi);
        helper.assertTrue(stoppedCapture.blocks().values().stream().noneMatch(s->s.is(Sawmill.SAW.get()) && s.getValue(CircularSaw.MOVING)),
                "Editor excludes transient motion from blueprints");
        world.removeBlock(footPos,false);
        machine.work(world);
        helper.assertTrue(machine.status.contains("Не собрана"),"Breaking blade stops production");
        helper.runAfterDelay(4, () -> {
            for (var pos : bulbs) {
                DevicesSavedData.load(world).getDevice(pos, com.george_vi.electroenergetics.content.bulb.BulbDevice.class).postTick(unwired);
                helper.assertTrue(world.getBlockState(pos).getValue(com.george_vi.electroenergetics.content.bulb.BulbBlock.LIGHT) == 0,
                        "Releasing the dome supply returns bulbs to their own circuit");
            }
            helper.succeed();
        });
    }
}
