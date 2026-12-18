package com.example.examplemod.electrical.bridge;

import com.drmangotea.tfmg.content.electricity.base.IElectric;
import com.drmangotea.tfmg.content.electricity.generators.GeneratorBlockEntity;
import com.drmangotea.tfmg.content.electricity.storage.AccumulatorBlockEntity;
import com.drmangotea.tfmg.content.electricity.utilities.resistor.ResistorBlockEntity;
import com.george_vi.electroenergetics.events.AddToElectricGraphEvent;
import com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.ACSource;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.simulation.electrical_properties.ElectricalProperties;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.function.Consumer;

@GameTestHolder(PowerBridge.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DcBridgeGameTest {
    @GameTest(template = "power_bridge_empty", timeoutTicks = 90)
    public static void createVoltageSettingsAndAdminCommand(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(4, 2, 4));
        level.setBlockAndUpdate(pos, PowerBridge.BLOCK.get().defaultBlockState());
        var bridge = (DcBridgeEntity) level.getBlockEntity(pos);
        var legacy = new net.minecraft.nbt.CompoundTag();
        legacy.putInt("ScrollValue", 1234);
        bridge.read(legacy, level.registryAccess(), false);
        helper.assertTrue(bridge.selectedVoltage() == 1234, "Legacy voltage is preserved");

        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() - 1.5);
        var behaviour = (DcBridgeVoltage) bridge.getBehaviour(ScrollValueBehaviour.TYPE);
        helper.assertTrue(!behaviour.acceptsValueSettings(), "Voltage uses the dedicated editor");
        var settings = new net.minecraft.nbt.CompoundTag();
        var registries = level.registryAccess();
        behaviour.writeToClipboard(registries, settings, Direction.NORTH);
        helper.assertTrue(settings.getInt("Voltage") == 1234, "Clipboard preserves the selected voltage");
        settings.putInt("Voltage", 2437);
        helper.assertTrue(behaviour.readFromClipboard(registries, settings, player, Direction.NORTH, true)
                && bridge.selectedVoltage() == 1234, "Preview leaves voltage unchanged");
        helper.assertTrue(behaviour.readFromClipboard(registries, settings, player, Direction.NORTH, false)
                && bridge.selectedVoltage() == 2437 && bridge.volts() == PowerBridge.outputVoltage(2437),
                "A nearby player can configure the bridge");
        for (int invalid : new int[]{-1, 20001}) {
            settings.putInt("Voltage", invalid);
            helper.assertTrue(!behaviour.readFromClipboard(registries, settings, player, Direction.NORTH, false)
                    && bridge.selectedVoltage() == 2437, "Invalid voltage rejected");
        }
        settings.putInt("Voltage", 10_999);
        behaviour.readFromClipboard(registries, settings, player, Direction.NORTH, false);
        helper.assertTrue(bridge.selectedVoltage() == 10_999 && bridge.volts() == PowerBridge.outputVoltage(10_999),
                "Server caps the output at the configured voltage limit");
        player.setPos(pos.getX() + 20, pos.getY(), pos.getZ());
        settings.putInt("Voltage", 0);
        helper.assertTrue(!behaviour.readFromClipboard(registries, settings, player, Direction.NORTH, false)
                && bridge.selectedVoltage() == 10_999, "A player out of reach cannot change the voltage");
        var commandRoot = level.getServer().getCommands().getDispatcher().getRoot();
        var command = commandRoot.getChild("ccec").getChild("powerbridge");
        var admin = level.getServer().createCommandSourceStack();
        helper.assertTrue(command.getChild("efficiency") != null && command.canUse(admin)
                && !command.canUse(admin.withPermission(0)), "CCEC command retains its administrator permission");
        helper.assertTrue(commandRoot.getChild("powerbridge") == null, "Only the CCEC command is registered");
        helper.succeed();
    }

    @GameTest(template = "power_bridge_empty", timeoutTicks = 90)
    public static void nativeFeIsolation(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(4, 2, 4));
        level.setBlockAndUpdate(pos, PowerBridge.BLOCK.get().defaultBlockState());
        var bridge = (DcBridgeEntity) level.getBlockEntity(pos);
        helper.assertTrue((bridge instanceof DcBridgeEntity.ActivePort) == PowerBridge.tfmgSupported(),
                "Only the supported TFMG installation loads the native adapter");
        BlockPos feConverter = pos.west(2);
        level.setBlockAndUpdate(feConverter, BuiltInRegistries.BLOCK
                .get(ResourceLocation.parse("electroenergetics:converter")).defaultBlockState());
        helper.assertTrue(level.getCapability(Capabilities.EnergyStorage.BLOCK, feConverter, Direction.EAST) == null,
                "EE Forge Energy capability must be blocked on the server");
        var storage = new net.neoforged.neoforge.energy.EnergyStorage(100);
        helper.assertTrue(storage.receiveEnergy(50, false) == 0 && !storage.canReceive(),
                "Direct use of NeoForge's built-in FE storage is blocked");
        if (PowerBridge.tfmgSupported()) {
            BlockPos accumulator = pos.south(2);
            level.setBlockAndUpdate(accumulator, tfmg("accumulator"));
            helper.assertTrue(level.getCapability(Capabilities.EnergyStorage.BLOCK, accumulator, Direction.NORTH) == null,
                    "TFMG Forge Energy capability must be blocked on the server");
            var stored = (AccumulatorBlockEntity) level.getBlockEntity(accumulator);
            stored.energy.setEnergy(10_000);
            helper.assertTrue(stored.powerGeneration() == 0 && stored.voltageGeneration() == 0
                            && stored.energy.extractEnergy(100, false) == 0 && stored.energy.receiveEnergy(100, false) == 0,
                    "Previously stored FE cannot supply a native TFMG network");
        }
        helper.succeed();
    }

    @GameTest(template = "power_bridge_empty", timeoutTicks = 145)
    public static void nativeGeneratorSharesBusAndRedstoneDisablesBridge(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos hub = helper.absolutePos(new BlockPos(4, 3, 4));
        BlockPos bridgePos = hub.below().west();
        BlockPos generatorPos = hub.south();
        BlockPos motorPos = generatorPos.south();
        BlockPos loadPos = hub.east();
        level.setBlockAndUpdate(hub, tfmg("heavy_cable_hub"));
        var terminal = placeBridge(helper, bridgePos);
        level.setBlockAndUpdate(generatorPos, tfmg("generator").setValue(BlockStateProperties.FACING, Direction.SOUTH));
        var motorBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:creative_motor"));
        level.setBlockAndUpdate(motorPos, motorBlock.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH));
        level.setBlockAndUpdate(loadPos, tfmg("resistor").setValue(BlockStateProperties.FACING, Direction.EAST));
        var bridge = terminal.controller();
        var generator = (GeneratorBlockEntity) level.getBlockEntity(generatorPos);
        var load = (ResistorBlockEntity) level.getBlockEntity(loadPos);
        load.resistance = 5;
        Consumer<AddToElectricGraphEvent> circuit = event -> {
            if (event.level == level) connectEeSource(event, bridgePos);
        };
        NeoForge.EVENT_BUS.addListener(circuit);
        helper.runAfterDelay(10, () -> {
            var motor = (CreativeMotorBlockEntity) level.getBlockEntity(motorPos);
            motor.generatedSpeed.setValue(128);
            motor.updateGeneratedRotation();
        });
        helper.runAfterDelay(65, () -> {
            helper.assertTrue(generator.powerGeneration() > 0, "Native generator is running");
            helper.assertTrue(terminal.getOrCreateElectricNetwork() == generator.getOrCreateElectricNetwork(), "Shared native bus");
            helper.assertTrue(bridge.outputWatts() > 1_000 && load.getData().getVoltage() >= 200,
                    "Bridge supplements the native generator: " + bridge.readings(false));
            bridge.cycleRedstone();
            helper.startSequence().thenExecuteAfter(10, () -> {
                helper.assertTrue(terminal.powerGeneration() == 0 && !bridge.enabled(), "No redstone signal disables the bridge");
                level.setBlockAndUpdate(bridgePos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                helper.startSequence().thenExecuteAfter(25, () -> {
                    NeoForge.EVENT_BUS.unregister(circuit);
                    helper.assertTrue(bridge.enabled() && bridge.outputWatts() > 1_000, "Redstone restores the bridge");
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = "power_bridge_empty", timeoutTicks = 120)
    public static void parallelEeToTfmgAndSourceLoss(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos hub = helper.absolutePos(new BlockPos(4, 3, 4));
        BlockPos first = hub.below().west();
        BlockPos second = first.north();
        level.setBlockAndUpdate(hub, tfmg("heavy_cable_hub"));
        level.setBlockAndUpdate(hub.north(), tfmg("heavy_cable_hub"));
        var a = placeBridge(helper, first);
        var b = placeBridge(helper, second);
        BlockPos load = hub.east();
        level.setBlockAndUpdate(load, tfmg("resistor").setValue(BlockStateProperties.FACING, Direction.EAST));
        boolean[] supply = {true, true};
        Consumer<AddToElectricGraphEvent> circuit = event -> {
            if (event.level != level) return;
            connectEeSource(event, first, supply[0] ? ElectricalProperties.fromThevenin(.05, 230)
                    : new ACSource(230, 0, .05));
            if (supply[1]) connectEeSource(event, second);
        };
        NeoForge.EVENT_BUS.addListener(circuit);
        helper.runAfterDelay(50, () -> {
            helper.assertTrue(a.getOrCreateElectricNetwork() == b.getOrCreateElectricNetwork(), "Shared TFMG bus");
            helper.assertTrue(a.powerGeneration() > 0 && b.powerGeneration() > 0, "Both bridges supply the bus");
            helper.assertTrue(((IElectric) level.getBlockEntity(load)).getData().getVoltage() >= 200, "TFMG load receives voltage");
            supply[0] = false;
            helper.startSequence().thenExecuteAfter(12, () -> {
                helper.assertTrue(a.powerGeneration() == 0 && b.powerGeneration() > 0, "Live bridge takes over");
                helper.assertTrue(a.acDetected(), "EE AC is rejected even with one simulation sample per tick");
                helper.assertTrue(((IElectric) level.getBlockEntity(load)).getData().getVoltage() >= 200, "Remaining bridge supports the load");
                supply[1] = false;
                NeoForge.EVENT_BUS.unregister(circuit);
                helper.startSequence().thenExecuteAfter(12, () -> {
                    helper.assertTrue(((IElectric) level.getBlockEntity(load)).getData().getVoltage() == 0, "No output after source loss");
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = "power_bridge_empty", timeoutTicks = 120)
    public static void tfmgToEeUnderLoad(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(4, 2, 4));
        var terminal = placeBridge(helper, pos);
        var generatorPos = terminal.getBlockPos().above();
        level.setBlockAndUpdate(generatorPos, tfmg("creative_generator"));
        var bridge = terminal.controller();
        bridge.reverse();
        Consumer<AddToElectricGraphEvent> circuit = event -> {
            if (event.level != level) return;
            var returnNode = new InWorldNode(24, pos);
            var negative = new InWorldNode(0, pos);
            var positive = new InWorldNode(1, pos);
            event.builder.defaultZeroPotential(negative, 100);
            event.builder.connect(negative, returnNode, ElectricalProperties.resistor(.01));
            event.builder.connect(returnNode, positive, ElectricalProperties.resistor(500));
        };
        NeoForge.EVENT_BUS.addListener(circuit);
        helper.runAfterDelay(55, () -> {
            helper.assertTrue(bridge.outputWatts() > 40, "EE load receives real DC power: " + bridge.readings(false));
            // Below the output limit, availableWatts is exactly the stored joules divided by one tick.
            double available = bridge.availableWatts();
            helper.assertTrue(available < bridge.outputLimitWatts(bridge.volts()), "The test load is below the output limit");
            double storedJoules = available / 20;
            level.setBlockAndUpdate(generatorPos, Blocks.AIR.defaultBlockState());
            double[] deliveredJoules = {0};
            int dischargeTicks = 40;
            for (int tick = 1; tick <= dischargeTicks; tick++) {
                helper.startSequence().thenExecuteAfter(tick, () -> {
                    helper.assertTrue(bridge.readingWatts(true) == 0, "The removed generator supplies no input");
                    deliveredJoules[0] += bridge.outputWatts() / 20;
                });
            }
            helper.startSequence().thenExecuteAfter(dischargeTicks + 1, () -> {
                NeoForge.EVENT_BUS.unregister(circuit);
                double roundingJoules = 2 * dischargeTicks * Math.ulp(storedJoules);
                helper.assertTrue(deliveredJoules[0] <= storedJoules + roundingJoules,
                        "Load received " + deliveredJoules[0] + " J from an initial reserve of " + storedJoules + " J");
                helper.assertTrue(bridge.outputWatts() <= .01, "Output falls below the running threshold: " + bridge.outputWatts() + " W");
                helper.succeed();
            });
        });
    }

    private static TfmgBridgePort placeBridge(GameTestHelper helper, BlockPos controllerPos) {
        var level = helper.getLevel();
        var block = PowerBridge.BLOCK.get();
        var state = block.defaultBlockState().setValue(DcBridgeBlock.FACING, Direction.NORTH);
        level.setBlockAndUpdate(controllerPos, state);
        block.setPlacedBy(level, controllerPos, state, null, new ItemStack(PowerBridge.ITEM.get()));
        var terminal = level.getBlockEntity(DcBridgeBlock.partner(controllerPos, state));
        helper.assertTrue(terminal instanceof TfmgBridgePort port && port.isTfmgSection() && port.assembled(),
                "Both bridge sections and the native TFMG terminal are installed");
        return (TfmgBridgePort) terminal;
    }

    private static void connectEeSource(AddToElectricGraphEvent event, BlockPos pos) {
        connectEeSource(event, pos, ElectricalProperties.fromThevenin(.05, 230));
    }

    private static void connectEeSource(AddToElectricGraphEvent event, BlockPos pos, ElectricalProperties source) {
        var supply = new InWorldNode(23, pos);
        var negative = new InWorldNode(0, pos);
        var positive = new InWorldNode(1, pos);
        event.builder.connect(negative, supply, source);
        event.builder.connect(supply, positive, ElectricalProperties.resistor(.01));
        event.builder.defaultZeroPotential(negative, 100);
    }

    private static net.minecraft.world.level.block.state.BlockState tfmg(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("tfmg", id)).defaultBlockState();
    }
}
