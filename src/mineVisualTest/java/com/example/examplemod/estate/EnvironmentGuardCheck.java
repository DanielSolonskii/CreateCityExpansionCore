package com.example.examplemod.estate;

import com.example.examplemod.territory.LandInventory;
import com.simibubi.create.content.fluids.FlowSource;
import com.simibubi.create.content.fluids.OpenEndedPipe;
import com.simibubi.create.content.fluids.transfer.FluidDrainingBehaviour;
import com.simibubi.create.content.fluids.transfer.FluidFillingBehaviour;
import com.simibubi.create.content.logistics.funnel.AbstractDirectionalFunnelBlock;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour;
import com.simibubi.create.foundation.item.ItemHelper;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.PistonType;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

/** Exercise real block ticks on both sides of a west estate border in the isolated land test world. */
final class EnvironmentGuardCheck {
    static void verify(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        var area = BlockPos.betweenClosed(outside.offset(-1, 0, -1), inside.offset(3, 14, 2));
        for (var pos : area) h.assertTrue(world.isEmptyBlock(pos), "Expected an empty guard test area");
        try {
            verifySnowTrail(h, world, inside.east(2).above(), outside.above());
            verifyBoundaryPistons(h, world, inside.above(), outside.above());
            verifyBoundaryFluids(h, world, inside.above(4), outside.above(4));
            verifyBoundaryStorage(h, world, inside.above(7), outside.above(7));
            verifyBoundaryFall(h, world, inside.above(9), outside.above(9));
            verifyBoundaryFire(h, world, inside.above(12), outside.above(12));
            verifyBoundaryPipes(h, world, inside.south(2).above(6), outside.south(2).above(6));
            verifyBoundaryFunnels(h, world, inside.south(2).above(9), outside.south(2).above(9));
        } finally {
            for (var pos : area) {
                if (world.isEmptyBlock(pos)) continue;
                if (world.getBlockEntity(pos) instanceof Container storage) storage.clearContent();
                world.setBlock(pos.immutable(), Blocks.AIR.defaultBlockState(), 18);
            }
        }
    }

    private static void verifySnowTrail(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        var griefing = world.getGameRules().getRule(GameRules.RULE_MOBGRIEFING);
        boolean previous = griefing.get();
        world.setBlock(inside.below(), Blocks.STONE.defaultBlockState(), 2);
        try {
            for (var origin : new BlockPos[]{outside, inside}) {
                var golem = new SnowGolem(EntityType.SNOW_GOLEM, world);
                golem.setNoAi(true);
                golem.setNoGravity(true);
                golem.setPos(origin.getBottomCenter());
                try {
                    h.assertTrue(world.addFreshEntity(golem), "Could not spawn snow golem");
                    golem.setPos(inside.getBottomCenter());
                    griefing.set(false, world.getServer());
                    golem.aiStep();
                    h.assertTrue(world.isEmptyBlock(inside), "Snow ignored mobGriefing=false");
                    griefing.set(true, world.getServer());
                    golem.aiStep();
                    h.assertTrue(world.getBlockState(inside).is(Blocks.SNOW) == origin.equals(inside),
                            "Only a local snow golem should lay snow in a claim");
                } finally {
                    golem.discard();
                }
            }
        } finally {
            griefing.set(previous, world.getServer());
            world.setBlock(inside, Blocks.AIR.defaultBlockState(), 18);
            world.setBlock(inside.below(), Blocks.AIR.defaultBlockState(), 18);
        }
    }

    private static void verifyBoundaryPipes(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        var foreign = new OpenEndedPipe(new BlockFace(outside, Direction.EAST));
        foreign.manageSource(world, null);
        var pipe = foreign.provideHandler().getCapability();
        h.assertTrue(pipe.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE) == 0
                && world.isEmptyBlock(inside), "Create pipe placed water across the border");
        world.setBlock(inside, Blocks.WATER.defaultBlockState(), 2);
        h.assertTrue(pipe.drain(1000, FluidAction.EXECUTE).isEmpty()
                && world.getFluidState(inside).isSource(), "Create pipe pumped protected water");
        var local = new OpenEndedPipe(new BlockFace(inside.east(), Direction.WEST));
        local.manageSource(world, null);
        h.assertTrue(local.provideHandler().getCapability().drain(1000, FluidAction.EXECUTE).getAmount() == 1000,
                "Local Create pipe could not pump water");

        var hose = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:hose_pulley"));
        world.setBlock(outside.above(), hose.defaultBlockState(), 2);
        world.setBlock(inside, Blocks.WATER.defaultBlockState(), 2);
        world.setBlock(outside, Blocks.WATER.defaultBlockState(), 2);
        var drain = BlockEntityBehaviour.get(world, outside.above(), FluidDrainingBehaviour.TYPE);
        drain.rebuildContext(outside);
        drain.tick();
        drain.rebuildContext(outside);
        drain.tick();
        h.assertTrue(drain.pullNext(outside, false) && world.getFluidState(inside).isSource()
                && !world.getFluidState(outside).isSource(), "Hose pulley crossed a protected pool");
        var fill = BlockEntityBehaviour.get(world, outside.above(), FluidFillingBehaviour.TYPE);
        world.setBlock(inside, Blocks.AIR.defaultBlockState(), 2);
        fill.tryDeposit(Fluids.WATER, inside, false);
        fill.tryDeposit(Fluids.WATER, inside, false);
        h.assertTrue(world.isEmptyBlock(inside), "Hose pulley flooded another parcel");

        var tank = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:fluid_tank"));
        world.setBlock(inside, tank.defaultBlockState(), 2);
        for (var pos : new BlockPos[]{outside, inside.east()}) {
            var endpoint = new FlowSource.FluidHandler(new BlockFace(pos, pos.equals(outside) ? Direction.EAST : Direction.WEST));
            endpoint.manageSource(world, world.getBlockEntity(outside.above()));
            h.assertTrue((endpoint.provideHandler().getCapability() == null) == pos.equals(outside),
                    "Create pipe connected to an unauthorized tank or refused a local tank");
        }
    }

    private static void verifyBoundaryFunnels(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        var funnel = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:andesite_funnel"));
        world.setBlock(inside, Blocks.CHEST.defaultBlockState(), 2);
        var inventory = (Container) world.getBlockEntity(inside);
        inventory.setItem(0, new ItemStack(Items.EMERALD));
        for (var pos : new BlockPos[]{outside, inside.east()}) {
            var facing = pos.equals(outside) ? Direction.WEST : Direction.EAST;
            world.setBlock(pos, funnel.defaultBlockState().setValue(AbstractDirectionalFunnelBlock.FACING, facing), 2);
            var transfer = BlockEntityBehaviour.get(world, pos, InvManipulationBehaviour.TYPE);
            transfer.findNewCapability();
            String side = pos.equals(outside) ? "Outside" : "Local";
            h.assertTrue(inside.equals(transfer.getTarget().getConnectedPos()), side + " funnel faces away from the test chest");
            h.assertTrue(transfer.hasInventory() != pos.equals(outside) && (transfer.getInventory() == null) == pos.equals(outside),
                    side + " funnel exposed the wrong inventory to direct handler access");
            var taken = transfer.extract(ItemHelper.ExtractionCountMode.UPTO, 1);
            if (pos.equals(outside)) {
                h.assertTrue(taken.isEmpty() && inventory.getItem(0).is(Items.EMERALD),
                        "Outside funnel took " + taken + " from protected chest, remaining " + inventory.getItem(0));
            } else {
                h.assertTrue(taken.is(Items.EMERALD) && inventory.isEmpty(),
                        "Local funnel took " + taken + " from its own chest, remaining " + inventory.getItem(0));
            }
        }

        var chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
        world.setBlock(outside, chest.setValue(ChestBlock.TYPE, ChestType.LEFT), 18);
        world.setBlock(inside, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT), 18);
        var cached = new InvWrapper(new CompoundContainer((Container) world.getBlockEntity(outside), inventory));
        var transfer = BlockEntityBehaviour.get(world, inside.east(), InvManipulationBehaviour.TYPE);
        h.assertTrue(LandInventory.guardLinkedInventory(transfer, cached) instanceof InvWrapper safe
                && safe.getInv() == inventory, "A cached double-chest handler still exposed the opposite half");
    }

    private static void verifyBoundaryPistons(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        var east = Direction.EAST;
        var piston = Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, east);
        for (var base : new BlockPos[]{outside.west(), inside.east()}) {
            world.setBlock(base, piston, 2);
            world.setBlock(base.east(), Blocks.STONE.defaultBlockState(), 2);
            world.setBlock(base.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
            boolean moved = piston.triggerEvent(world, base, PistonBaseBlock.TRIGGER_EXTEND, east.get3DDataValue());
            h.assertTrue(moved == base.equals(inside.east()), "Piston must stay within its territory");
        }
        h.assertTrue(world.isEmptyBlock(inside) && world.getBlockState(outside).is(Blocks.STONE)
                && world.getBlockState(inside.east(3)).is(Blocks.MOVING_PISTON), "A denied push is atomic");

        var base = outside.west().above();
        var sticky = Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, east)
                .setValue(PistonBaseBlock.EXTENDED, true);
        world.setBlock(base, sticky, 18);
        world.setBlock(base.east(), Blocks.PISTON_HEAD.defaultBlockState().setValue(PistonHeadBlock.FACING, east)
                .setValue(PistonHeadBlock.TYPE, PistonType.STICKY), 18);
        world.setBlock(inside.above(), Blocks.GOLD_BLOCK.defaultBlockState(), 2);
        sticky.triggerEvent(world, base, PistonBaseBlock.TRIGGER_CONTRACT, east.get3DDataValue());
        h.assertTrue(world.getBlockState(inside.above()).is(Blocks.GOLD_BLOCK)
                && world.isEmptyBlock(base.east()), "Sticky piston retracts without stealing the protected block");

        var side = piston.setValue(PistonBaseBlock.FACING, Direction.SOUTH);
        world.setBlock(outside, side, 2);
        world.setBlock(outside.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
        world.setBlock(outside.south(), Blocks.SLIME_BLOCK.defaultBlockState(), 2);
        world.setBlock(inside.south(), Blocks.STONE.defaultBlockState(), 2);
        h.assertTrue(!side.triggerEvent(world, outside, PistonBaseBlock.TRIGGER_EXTEND, Direction.SOUTH.get3DDataValue())
                && world.getBlockState(inside.south()).is(Blocks.STONE), "Slime cannot pull a protected side branch");
    }

    private static void verifyBoundaryFluids(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        for (var source : new BlockPos[]{outside, inside.east()}) {
            world.setBlock(source.below(), Blocks.STONE.defaultBlockState(), 2);
            world.setBlock(source, Blocks.WATER.defaultBlockState(), 2);
            world.getFluidState(source).tick(world, source);
            h.assertTrue(world.getFluidState(inside).isEmpty() == source.equals(outside), "Water spread across border");
        }
        world.setBlock(outside, Blocks.SPONGE.defaultBlockState(), 2);
        h.assertTrue(!world.getFluidState(inside).isEmpty(), "An outside sponge drained the protected side");
        world.setBlock(inside.east(), Blocks.SPONGE.defaultBlockState(), 2);
        h.assertTrue(world.getFluidState(inside).isEmpty(), "A local sponge must still drain water");

        var lava = inside.above();
        world.setBlock(lava, Blocks.LAVA.defaultBlockState(), 3);
        world.setBlock(lava.west(), Blocks.WATER.defaultBlockState(), 3);
        h.assertTrue(world.getBlockState(lava).is(Blocks.LAVA), "Outside water solidified protected lava");
        world.setBlock(lava.east(), Blocks.WATER.defaultBlockState(), 3);
        h.assertTrue(world.getBlockState(lava).is(Blocks.OBSIDIAN), "Internal lava/water reaction stopped");
    }

    private static void verifyBoundaryStorage(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        var dispenser = Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST);
        world.setBlock(outside, dispenser, 2);
        var inventory = (Container) world.getBlockEntity(outside);
        inventory.setItem(0, new ItemStack(Items.WATER_BUCKET));
        dispenser.tick(world, outside, world.random);
        h.assertTrue(world.isEmptyBlock(inside) && inventory.getItem(0).is(Items.WATER_BUCKET),
                "Foreign dispenser placed water or consumed its bucket");

        var chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
        var left = chest.setValue(ChestBlock.TYPE, ChestType.LEFT);
        var right = chest.setValue(ChestBlock.TYPE, ChestType.RIGHT);
        for (var pos : new BlockPos[]{outside.above(), inside.east().above()}) {
            world.setBlock(pos, left, 18);
            world.setBlock(pos.east(), right, 18);
            var combined = ChestBlock.getContainer((ChestBlock) Blocks.CHEST, left, world, pos, true);
            h.assertTrue(combined != null && combined.getContainerSize() == (pos.equals(outside.above()) ? 27 : 54),
                    "Double chest combined inventories across the border or split a local pair");
        }

        var storage = (Container) world.getBlockEntity(inside.above());
        storage.setItem(0, new ItemStack(Items.DIAMOND));
        for (var spawn : new BlockPos[]{outside, inside}) {
            var cart = new MinecartHopper(world, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
            try {
                h.assertTrue(world.addFreshEntity(cart), "Could not spawn guard test hopper minecart");
                cart.setPos(inside.getX() + 0.5, inside.getY(), inside.getZ() + 0.5);
                boolean taken = HopperBlockEntity.suckInItems(world, cart);
                h.assertTrue(taken == spawn.equals(inside) && storage.isEmpty() == taken, "Hopper cart origin bypass");
            } finally {
                cart.discard();
            }
        }
    }

    private static void verifyBoundaryFall(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        world.setBlock(inside.below(), Blocks.STONE.defaultBlockState(), 2);
        for (var source : new BlockPos[]{outside, inside}) {
            var sand = FallingBlockEntity.fall(world, source.above(), Blocks.SAND.defaultBlockState());
            sand.dropItem = false;
            sand.setPos(inside.getX() + 0.5, inside.getY(), inside.getZ() + 0.5);
            sand.tick();
            h.assertTrue(sand.isRemoved() && world.getBlockState(inside).is(Blocks.SAND) == source.equals(inside),
                    "Falling sand must respect its original territory");
            sand.discard();
        }
    }

    private static void verifyBoundaryFire(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        world.setBlock(outside.below(), Blocks.NETHERRACK.defaultBlockState(), 2);
        world.setBlock(inside, Blocks.WHITE_WOOL.defaultBlockState(), 2);
        world.setBlock(outside.west(), Blocks.WHITE_WOOL.defaultBlockState(), 2);
        world.setBlock(outside, Blocks.FIRE.defaultBlockState(), 2);
        var fireTick = world.getGameRules().getRule(GameRules.RULE_DOFIRETICK);
        boolean previous = fireTick.get();
        try {
            fireTick.set(true, world.getServer());
            world.getBlockState(outside).tick(world, outside, new LegacyRandomSource(0) {
                @Override public int nextInt(int bound) { return 0; }
            });
        } finally {
            fireTick.set(previous, world.getServer());
        }
        h.assertTrue(world.getBlockState(inside).is(Blocks.WHITE_WOOL) && world.isEmptyBlock(inside.above())
                && !world.getBlockState(outside.west()).is(Blocks.WHITE_WOOL), "Fire spread or burnout bypass");
    }
}
