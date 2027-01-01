package com.example.examplemod.recipe;

import com.drmangotea.tfmg.content.machinery.vat.base.VatBlockEntity;
import com.example.examplemod.chunkloader.StorageChunks;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.territory.CreateAction;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import com.simibubi.create.content.contraptions.IControlContraption;
import com.simibubi.create.content.contraptions.bearing.BearingContraption;
import com.simibubi.create.content.logistics.vault.ItemVaultBlock;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class CompatibilityGameTest {
    @GameTest(template="auger_empty")
    public static void reportSyntax(GameTestHelper h) {
        var server = h.getLevel().getServer();
        for (String command : new String[]{"report", "report Не работает радиальный двигатель"}) {
            var parsed = server.getCommands().getDispatcher().parse(command, server.createCommandSourceStack());
            h.assertTrue(!parsed.getReader().canRead() && parsed.getContext().getCommand()!=null,
                    "Unrecognized command: " + command);
        }
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void radialFuelPort(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(pos, block("tfmg:radial_engine"));
        var port = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.UP);
        h.assertTrue(port!=null && port.getTanks()==2, "Expected fuel and exhaust");
        var air = BuiltInRegistries.FLUID.getOptional(ResourceLocation.parse("tfmg:air")).orElseThrow();
        var gasoline = BuiltInRegistries.FLUID.getOptional(ResourceLocation.parse("tfmg:gasoline")).orElseThrow();
        h.assertTrue(port.fill(new FluidStack(air,250), FluidAction.EXECUTE)==0
                && port.fill(new FluidStack(gasoline,250), FluidAction.EXECUTE)==250, "Radial fuel port");
        h.succeed();
    }

    private static BlockState block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow().defaultBlockState();
    }

    @GameTest(template="auger_empty")
    public static void transformerOil(GameTestHelper h) {
        var level = h.getLevel();
        var oil = BuiltInRegistries.FLUID.get(ResourceLocation.parse("electroenergetics:plant_oil"));
        for (String type : new String[]{"steel", "fireproof"}) {
            var pos = h.absolutePos(new BlockPos(type.equals("steel") ? 1 : 4, 3, 1));
            level.setBlockAndUpdate(pos.below(), block("create:blaze_burner")
                    .setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.KINDLED));
            level.setBlockAndUpdate(pos, block("tfmg:" + type + "_chemical_vat"));
            var vat = (VatBlockEntity) level.getBlockEntity(pos);
            vat.machineMap.put(pos.above(), "tfmg:mixing");
            var input = vat.inputTank.getCapability();
            input.fill(new FluidStack(Fluids.WATER,250), FluidAction.EXECUTE);
            input.fill(new FluidStack(oil,250), FluidAction.EXECUTE);
            vat.recipe = vat.getMatchingRecipe();
            h.assertTrue(vat.recipe != null && vat.recipe.heatLevel == 1, "Missing heated oil recipe in " + type);
            vat.updateTemperature();
            for (int tick=0; tick<=100; tick++) vat.handleRecipe();
            var output = vat.outputTank.getPrimaryHandler().getFluid();
            h.assertTrue(output.getAmount()==125 && output.getFluid() == BuiltInRegistries.FLUID.get(
                    ResourceLocation.parse("electroenergetics:transformer_oil")), "Oil batch failed in " + type);
            h.assertTrue(input.getFluidInTank(0).isEmpty() && input.getFluidInTank(1).isEmpty(), "Inputs not consumed");
        }
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void inventoryAcrossChunkEdge(GameTestHelper h) {
        var level = h.getLevel();
        var start = h.absolutePos(new BlockPos(0, 5, 0));
        for (boolean silo : new boolean[]{false,true}) {
            if (silo && !ModList.get().isLoaded("create_connected")) continue;
            var pos = new BlockPos(start.getX() | 15, start.getY() + (silo ? 3 : 0), start.getZ() & ~1);
            var state = silo ? block("create_connected:item_silo") :
                    block("create:item_vault").setValue(ItemVaultBlock.HORIZONTAL_AXIS, Direction.Axis.X);
            for (var p : BlockPos.betweenClosed(pos,pos.east().south(silo ? 1 : 0))) {
                level.setBlockAndUpdate(p, state);
                var part = (StorageChunks.Part) level.getBlockEntity(p);
                part.setController(pos);
                part.preventConnectivityUpdate();
            }
            var root = (StorageChunks.Part) level.getBlockEntity(pos);
            root.setWidth(silo ? 2 : 1);
            root.setHeight(silo ? 1 : 2);
            var cap = Capabilities.ItemHandler.BLOCK;
            var handler = level.getCapability(cap, pos, Direction.UP);
            int slot = handler.getSlots()-1;
            h.assertTrue(handler.insertItem(slot, new ItemStack(Items.DIAMOND), false).isEmpty(), "Insert at far end");
            StorageChunks.unload(new ChunkEvent.Unload(level.getChunkAt(pos.east())));
            var rebuilt = level.getCapability(cap, pos, Direction.UP);
            h.assertTrue(rebuilt != handler && rebuilt.getStackInSlot(slot).is(Items.DIAMOND), "Rebind " + state);
            for (var p : BlockPos.betweenClosed(pos,pos.east().south(silo ? 1 : 0))) level.removeBlock(p,false);
        }
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void returnAfterFounding(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = new BlockPos(685008, 90, 693008);
        var anchor = pos.above();
        level.setBlockAndUpdate(pos,block("create:mechanical_bearing"));
        level.setBlockAndUpdate(anchor,Blocks.GLASS.defaultBlockState());
        var body = new BearingContraption(false,Direction.UP);
        h.assertTrue(body.assemble(level,pos),"Bearing assembly");
        body.removeBlocksFromWorld(level,BlockPos.ZERO);
        var entity = ControlledContraptionEntity.create(level,(IControlContraption)level.getBlockEntity(pos),body);
        entity.setPos(anchor.getX(),anchor.getY(),anchor.getZ());
        entity.setRotationAxis(Direction.Axis.Y);
        level.addFreshEntity(entity);
        var cities = CityManager.get(level.getServer().overworld());
        var city = cities.createCity("Bearing",UUID.randomUUID(),pos.east());
        h.assertTrue(city!=null && CreateAction.domain(level,pos)!=null && CreateAction.origin(level,body)==null,
                "Founding must not grant actor access");
        level.setBlockAndUpdate(anchor,Blocks.STONE.defaultBlockState());
        entity.disassemble();
        h.assertTrue(entity.isAlive() && level.getBlockState(anchor).is(Blocks.STONE),"Overwrote new construction");
        level.removeBlock(anchor,false);
        entity.disassemble();
        h.assertTrue(!entity.isAlive() && level.getBlockState(anchor).is(Blocks.GLASS),"Lost pre-city contraption");
        h.succeed();
    }
}
