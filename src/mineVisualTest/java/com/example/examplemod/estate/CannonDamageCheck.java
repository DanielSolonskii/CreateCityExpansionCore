package com.example.examplemod.estate;

import com.drmangotea.tfmg.content.decoration.concrete.ConcreteloggedBlock;
import com.drmangotea.tfmg.content.machinery.misc.concrete_hose.ConcreteHoseBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.phys.Vec3;

/** The land GameTest uses the actual CBC runtime jar, without a compile-time dependency. */
public final class CannonDamageCheck {
    static void verify(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        try {
            var hook = Class.forName("rbasamoyai.createbigcannons.munitions.ProjectileDamageHooks")
                    .getMethod("canDamageTerrain", Level.class, BlockPos.class);
            h.assertTrue(Boolean.FALSE.equals(hook.invoke(null, world, inside)), "CBC allowed damage on claimed land");
            h.assertTrue(Boolean.TRUE.equals(hook.invoke(null, world, outside)), "CBC blocked damage in wilderness");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot exercise the CBC terrain damage hook", e);
        }

        // A control shot through identical glass rules out a missed hit or disabled terrain damage.
        fire(h, world, inside.above(6), outside.above(6), false);
        fire(h, world, outside.above(6), inside.above(6), true);
        thermite(h, world, inside.above(9), outside.above(9));
        concrete(h, world, inside, outside);
    }

    /** Exercise CBC's real terrain and entity paths in a live conflict, far above generated structures. */
    public static void verifyWar(GameTestHelper h, ServerLevel world, BlockPos firstCity, BlockPos secondCity,
                                 BlockPos disputed, BlockPos wilderness) {
        try {
            var shellType=Class.forName("rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile");
            var contextType=Class.forName("rbasamoyai.createbigcannons.munitions.ProjectileContext");
            var griefType=Class.forName("rbasamoyai.createbigcannons.config.CBCCfgMunitions$GriefState");
            var context=contextType.getConstructor(shellType,griefType);
            var allDamage=griefType.getField("ALL_DAMAGE").get(null);
            var strike=shellType.getDeclaredMethod("onHitEntity",net.minecraft.world.entity.Entity.class,contextType);
            strike.setAccessible(true);
            var type=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse("createbigcannons:shot")).orElseThrow();
            for (var site : new BlockPos[]{firstCity,secondCity,disputed,wilderness}) {
                var target=site.atY(world.getMaxBuildHeight()-16);
                boolean claimed=site.equals(firstCity) || site.equals(secondCity);
                fire(h,world,target.west(),target,claimed);
                var player=h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
                player.setPos(target.getCenter());
                player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000);
                player.setHealth(player.getMaxHealth());
                float before=player.getHealth();
                var round=type.create(world);
                if (round==null) throw new AssertionError("Missing CBC entity round");
                try {
                    round.setPos(target.west().getCenter());
                    round.setDeltaMovement(new Vec3(3,0,0));
                    h.assertTrue(world.addFreshEntity(round),"A live CBC round must enter the world during a war");
                    strike.invoke(round,player,context.newInstance(round,allDamage));
                    h.assertTrue(player.getHealth()<before,"CBC cannot harm a survival player at "+site);
                } finally {
                    round.discard();
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot exercise the live CBC collision handler",e);
        }
    }

    private static void concrete(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        var hose = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("tfmg:concrete_hose"));
        var bars = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("tfmg:rebar_pillar")).defaultBlockState();
        var fluid = BuiltInRegistries.FLUID.get(ResourceLocation.parse("tfmg:liquid_concrete"));
        var control = outside.west();
        try {
            world.setBlock(outside.above(), hose.defaultBlockState(), 2);
            world.setBlock(control, bars, 2);
            world.setBlock(inside, bars, 2);
            var filler = ((ConcreteHoseBlockEntity) world.getBlockEntity(outside.above())).filler;
            // The first pass establishes the root, subsequent passes walk adjacent rebar.
            for (int i = 0; i < 4; i++) filler.tryDeposit(fluid, outside, false);
            h.assertTrue(world.getBlockState(control).getValue(ConcreteloggedBlock.CONCRETELOGGED)
                    && !world.getBlockState(inside).getValue(ConcreteloggedBlock.CONCRETELOGGED),
                    "Concrete hose must fill only unclaimed rebar");
        } finally {
            world.removeBlock(inside, false);
            world.removeBlock(control, false);
            world.removeBlock(outside.above(), false);
        }
    }

    private static void thermite(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        var flame = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("tfmg:lithium_fire"))
                .orElseThrow(() -> new AssertionError("TFMG thermite missing from test server")).defaultBlockState();
        var wool = Blocks.WHITE_WOOL.defaultBlockState();
        var control = outside.above();
        var fireTick = world.getGameRules().getRule(GameRules.RULE_DOFIRETICK);
        boolean previous = fireTick.get();
        try {
            world.setBlock(outside.below(), Blocks.NETHERRACK.defaultBlockState(), 3);
            world.setBlock(inside, wool, 3);
            world.setBlock(control, wool, 3);
            world.setBlock(outside, flame, 3);
            // GameTestServer disables fire globally. Enable it for just this synchronous tick.
            fireTick.set(true, null);
            flame.tick(world, outside, new LegacyRandomSource(0) {
                @Override public int nextInt(int bound) { return 0; }
            });
            h.assertTrue(world.getBlockState(inside) == wool, "Thermite burned protected wool");
            h.assertTrue(world.getBlockState(control) != wool, "Thermite control failed to ignite wool");
        } finally {
            fireTick.set(previous, null);
            world.removeBlock(inside, false);
            world.removeBlock(control, false);
            world.removeBlock(outside, false);
            world.removeBlock(outside.below(), false);
        }
    }

    private static void fire(GameTestHelper h, ServerLevel world, BlockPos from, BlockPos target, boolean protectedLand) {
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse("createbigcannons:shot"))
                .orElseThrow(() -> new AssertionError("CBC solid shot missing from test server"));
        var shot = type.create(world);
        if (shot == null) throw new AssertionError("CBC solid shot could not be created");
        var previous = world.getBlockState(target);
        try {
            world.setBlock(target, Blocks.GLASS.defaultBlockState(), 3);
            shot.setPos(Vec3.atCenterOf(from));
            shot.setDeltaMovement(Vec3.atCenterOf(target).subtract(shot.position()).normalize().scale(3));
            world.tickNonPassenger(shot);
            h.assertTrue(protectedLand ? world.getBlockState(target).is(Blocks.GLASS) : world.isEmptyBlock(target),
                    protectedLand ? "CBC pierced protected glass" : "CBC control shot failed to break glass");
        } finally {
            shot.discard();
            world.setBlock(target, previous, 3);
        }
    }
}
