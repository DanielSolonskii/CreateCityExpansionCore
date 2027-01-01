package com.example.examplemod.estate;

import com.example.examplemod.territory.CreateAction;
import com.example.examplemod.territory.LandEditScope;
import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.LevelBasedValue;
import net.minecraft.world.item.enchantment.effects.ReplaceDisk;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.List;
import java.util.Optional;

final class LandBlockDamageCheck {
    static void verify(GameTestHelper h, ServerLevel world, ServerPlayer owner, ServerPlayer guest,
                       BlockPos core, BlockPos inside, BlockPos outside) {
        h.assertTrue(LandGuard.protectedAt(world, core) && LandGuard.protectedAt(world, inside)
                && !LandGuard.protectedAt(world, outside), "Core, estate and wilderness must be distinguished");
        h.assertTrue(LandGuard.sameDomain(world, inside, inside.east().below(80))
                && !LandGuard.sameDomain(world, core, inside) && !LandGuard.canTransfer(world, inside, core)
                && !LandGuard.canTransfer(world, outside, inside) && LandGuard.canTransfer(world, inside, outside),
                "Local builders cannot authorize machines in the city core");
        var fake = new FakePlayer(world, owner.getGameProfile());
        h.assertTrue(!LandGuard.canEdit(world, fake, inside), "A fake player cannot inherit the mayor's UUID");
        try (var ignored = CreateAction.machine(world, outside)) {
            h.assertTrue(!LandGuard.canEdit(world, fake, inside), "Deployer cannot borrow its owner's rights");
        }
        try (var ignored = CreateAction.machine(world, inside.east())) {
            h.assertTrue(LandGuard.canEdit(world, fake, inside), "Local deployer is unable to operate");
        }

        var glass = Blocks.GLASS.defaultBlockState();
        world.setBlock(inside, glass, 3);
        world.setBlock(outside, glass, 3);
        var center = outside.getCenter();
        world.explode(null, center.x, center.y, center.z, 3, Level.ExplosionInteraction.TNT);
        h.assertTrue(world.getBlockState(inside).is(Blocks.GLASS) && world.isEmptyBlock(outside),
                "A blast must destroy only the unclaimed half of the wall");

        checkEnchantmentIndustry(h, world, inside, outside);
        world.setBlock(inside, Blocks.CHEST.defaultBlockState(), 3);
        var chest = (Container) world.getBlockEntity(inside);
        chest.setItem(0, new ItemStack(Items.DIAMOND));
        world.setBlock(outside, glass, 3);
        var explosion = new Explosion(world, null, center.x, center.y, center.z, 4, true,
                Explosion.BlockInteraction.DESTROY, List.of(inside, outside));
        explosion.finalizeExplosion(false);
        h.assertTrue(explosion.getToBlow().equals(List.of(outside)) && world.getBlockEntity(inside) == chest
                && chest.getItem(0).is(Items.DIAMOND), "Precomputed blast bypassed inventory protection");
        try (var player = LandEditScope.tool(owner)) {
            try (var blast = LandEditScope.destruction()) {
                world.removeBlockEntity(inside);
                h.assertTrue(!world.destroyBlock(inside, true) && world.getBlockEntity(inside) == chest,
                        "A nested explosion borrowed the player's rights");
            }
            chest.clearContent();
            h.assertTrue(world.removeBlock(inside, false), "Owner scope was lost after the explosion");
        }
        var bucket = (BucketItem) Items.LAVA_BUCKET;
        var hit = new BlockHitResult(center, Direction.EAST, outside, false);
        h.assertTrue(!bucket.emptyContents(guest, world, inside, hit, Items.LAVA_BUCKET.getDefaultInstance())
                && world.isEmptyBlock(inside), "Pouring across the edge bypassed the claim");
        h.assertTrue(bucket.emptyContents(owner, world, inside, hit, Items.LAVA_BUCKET.getDefaultInstance())
                && world.getBlockState(inside).is(Blocks.LAVA), "Owner cannot use a bucket");

        var tnt = Blocks.TNT.defaultBlockState();
        world.setBlock(inside, tnt, 3);
        var arrow = new Arrow(EntityType.ARROW, world);
        arrow.igniteForSeconds(5);
        tnt.onProjectileHit(world, tnt, new BlockHitResult(inside.getCenter(), Direction.WEST, inside, false), arrow);
        h.assertTrue(world.getBlockState(inside).is(Blocks.TNT), "A burning arrow activated protected TNT");
        var zombie = new Zombie(world);
        zombie.setPos(center);
        h.assertTrue(NeoForge.EVENT_BUS.post(new LivingDestroyBlockEvent(zombie, inside, tnt)).isCanceled()
                && !NeoForge.EVENT_BUS.post(new LivingDestroyBlockEvent(zombie, outside, glass)).isCanceled(),
                "Mob destruction must use the target coordinates");
        h.assertTrue(NeoForge.EVENT_BUS.post(new BlockEvent.FarmlandTrampleEvent(world, inside,
                Blocks.FARMLAND.defaultBlockState(), 4, guest)).isCanceled(), "Farmland trample bypass");
        var stand = new ArmorStand(world, inside.getX() + 0.5, inside.getY(), inside.getZ() + 0.5);
        h.assertTrue(stand.isInvulnerableTo(world.damageSources().playerAttack(guest))
                && !stand.isInvulnerableTo(world.damageSources().playerAttack(owner)), "Decoration ownership");
        world.removeBlock(inside, false);
        world.removeBlock(outside, false);

        var freeze = new ReplaceDisk(LevelBasedValue.constant(2), LevelBasedValue.constant(1), Vec3i.ZERO,
                Optional.empty(), BlockStateProvider.simple(Blocks.ICE), Optional.empty());
        freeze.apply(world, 1, null, guest, center);
        h.assertTrue(world.getBlockState(outside).is(Blocks.ICE) && world.isEmptyBlock(inside),
                "A guest's enchantment must stop at the edge");
        freeze.apply(world, 1, null, owner, center);
        h.assertTrue(world.getBlockState(inside).is(Blocks.ICE), "An owner's enchantment was blocked");
        for (var pos : BlockPos.betweenClosed(outside.offset(-2, 0, -2), outside.offset(2, 0, 2))) {
            if (world.getBlockState(pos).is(Blocks.ICE)) world.removeBlock(pos.immutable(), false);
        }

        // Even the forced fallback must not carve an exit in the middle of an estate.
        h.assertTrue(world.getPortalForcer().createPortal(inside.east(25), Direction.Axis.X).isEmpty(),
                "A portal from another dimension carved into the estate");
    }

    private static void checkEnchantmentIndustry(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        var charged = BuiltInRegistries.BLOCK.getOptional(
                ResourceLocation.parse("create_enchantment_industry:super_experience_block"));
        try (var strike = LandEditScope.lightning(inside)) {
            h.assertTrue(!world.setBlockAndUpdate(inside, Blocks.FIRE.defaultBlockState())
                    && !world.destroyBlock(inside, false), "Lightning damaged protected glass");
            if (charged.isEmpty()) return; // CEI is optional on the development server.
            h.assertTrue(!world.setBlockAndUpdate(inside, charged.get().defaultBlockState()),
                    "Lightning converted a non-experience block");
        }
        var experience = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("create:experience_block")).orElseThrow();
        world.setBlockAndUpdate(inside, experience.defaultBlockState());
        try (var strike = LandEditScope.lightning(outside)) {
            h.assertTrue(!world.setBlockAndUpdate(inside, charged.get().defaultBlockState()),
                    "Lightning charged across the claim boundary");
        }
        try (var blast = LandEditScope.destruction()) {
            h.assertTrue(!world.setBlockAndUpdate(inside, charged.get().defaultBlockState()),
                    "Other destructive effects inherited the lightning exception");
        }
        var bolt = new LightningBolt(EntityType.LIGHTNING_BOLT, world);
        bolt.setPos(inside.getBottomCenter().add(0, 1, 0));
        bolt.setVisualOnly(true);
        bolt.getPersistentData().putBoolean("ExperienceCharge", true);
        world.tickNonPassenger(bolt);
        h.assertTrue(world.getBlockState(inside).is(charged.get()), "CEI failed to charge claimed experience");

        // Verify effective rules after resource pack merging, without requiring CEI on the compile classpath.
        var enchantments = world.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        try {
            var rules = Class.forName("plus.dragons.createenchantmentindustry.common.processing.EnchantmentProcessingRules");
            for (var name : List.of("blazeEnchanterLevelExtension", "blazeForgerLevelExtension")) {
                var extension = rules.getMethod(name, Holder.class);
                for (var key : List.of(Enchantments.SHARPNESS, Enchantments.INFINITY, Enchantments.MENDING)) {
                    int expected = key.equals(Enchantments.SHARPNESS) ? 3 : 0;
                    int actual = (int) extension.invoke(null, enchantments.getHolderOrThrow(key));
                    h.assertTrue(actual == expected, name + " returned " + actual + " for " + key.location());
                }
            }
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot verify CEI enchantment limits", ex);
        }
    }
}
