package com.example.examplemod.electrical;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemStackHandler;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class ElectrolyzerGameTest {
    @GameTest(template = "auger_empty")
    public static void reloadAndProduceOxygen(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 4, 2));
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_submarine:electrolyzer"));
        test.assertTrue(!block.defaultBlockState().isAir(), "Missing Create Deep Seas electrolyzer");
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        var machine = (KineticBlockEntity) level.getBlockEntity(pos);
        var registries = level.registryAccess();
        var saved = machine.saveWithoutMetadata(registries);
        test.assertTrue(level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, Direction.NORTH) == null,
                "The internal generator must not enable external FE");
        saved.putBoolean("Enabled", true);
        for (int energy : new int[]{5000, 1001, 1000, 10000, 0}) {
            saved.putInt("Energy", energy);
            machine.loadWithComponents(saved, registries);
            int restored = machine.saveWithoutMetadata(registries).getInt("Energy");
            test.assertTrue(restored == energy, "Reloaded " + restored + " FE instead of " + energy);
        }
        var module = new ItemStackHandler(1);
        module.setStackInSlot(0, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:shaft"))));
        saved.put("Module", module.serializeNBT(registries));
        machine.loadWithComponents(saved, registries);
        machine.tick(); // Apply the alternator block state before providing rotation.
        machine = (KineticBlockEntity) level.getBlockEntity(pos);
        var tanks = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.NORTH);
        test.assertTrue(tanks != null && tanks.fill(new FluidStack(Fluids.WATER, 20), IFluidHandler.FluidAction.EXECUTE) == 20,
                "Electrolyzer must accept water");
        machine.setSpeed(64);
        machine.tick();
        var oxygen = tanks.drain(10, IFluidHandler.FluidAction.SIMULATE);
        int remaining = machine.saveWithoutMetadata(registries).getInt("Energy");
        test.assertTrue(remaining == 6 && oxygen.getAmount() == 10
                && BuiltInRegistries.FLUID.getKey(oxygen.getFluid()).getPath().equals("oxygen"),
                "Expected 256 generated - 250 spent and 10 mB oxygen, got " + remaining + " FE and " + oxygen);
        machine.setSpeed(0);
        machine.tick();
        test.assertTrue(tanks.getFluidInTank(0).getAmount() == 10 && tanks.getFluidInTank(1).getAmount() == 10,
                "An unpowered electrolyzer must stop when the remaining charge is insufficient");
        test.succeed();
    }
}
