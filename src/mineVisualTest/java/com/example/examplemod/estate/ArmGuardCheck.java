package com.example.examplemod.estate;

import com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmPlacementPacket;
import net.createmod.catnip.nbt.NBTHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

final class ArmGuardCheck {
    static void verify(GameTestHelper h, ServerLevel world, ServerPlayer owner, ServerPlayer guest,
                       BlockPos inside, BlockPos outside) {
        var armState = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:mechanical_arm")).defaultBlockState();
        var depot = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:depot")).defaultBlockState();
        var target = inside.north();
        var control = outside.north();
        try {
            world.setBlock(inside, armState, 3);
            world.setBlock(outside, armState, 3);
            world.setBlock(target, depot, 3);
            world.setBlock(control, depot, 3);
            var claimed = (ArmBlockEntity) world.getBlockEntity(inside);
            var external = (ArmBlockEntity) world.getBlockEntity(outside);
            var first = ArmInteractionPoint.create(world, target, depot);
            var second = ArmInteractionPoint.create(world, control, depot);
            for (var point : List.of(first, second)) {
                if (point.getMode() != ArmInteractionPoint.Mode.DEPOSIT) point.cycleMode();
            }

            var packet = new ArmPlacementPacket(List.of(first), inside);
            packet.handle(guest);
            var saved = new CompoundTag();
            claimed.writeInteractionPoints(saved);
            h.assertTrue(saved.getList("InteractionPoints", Tag.TAG_COMPOUND).isEmpty(), "Guest configured claimed arm");
            packet.handle(owner);
            claimed.writeInteractionPoints(saved);
            h.assertTrue(saved.getList("InteractionPoints", Tag.TAG_COMPOUND).size() == 1, "Owner failed to set arm point");

            // Resume a saved delivery already in motion when the depot was claimed.
            // Create only restores the points if the entire range plus one block is loaded.
            int range = ArmBlockEntity.getRange() + 1;
            for (int x = (outside.getX() - range) >> 4; x <= (outside.getX() + range) >> 4; x++) {
                for (int z = (outside.getZ() - range) >> 4; z <= (outside.getZ() + range) >> 4; z++) {
                    world.getChunk(x, z);
                }
            }
            var data = external.saveWithoutMetadata(world.registryAccess());
            data.put("InteractionPoints", new ArmPlacementPacket(List.of(first, second), outside).tag());
            data.put("HeldItem", new ItemStack(Items.COPPER_INGOT).save(world.registryAccess()));
            NBTHelper.writeEnum(data, "Phase", ArmBlockEntity.Phase.MOVE_TO_OUTPUT);
            data.putFloat("MovementProgress", 1);
            for (int index = 0; index < 2; index++) {
                data.putInt("TargetPointIndex", index);
                external.loadWithComponents(data, world.registryAccess());
                external.tick();
                boolean empty = external.saveWithoutMetadata(world.registryAccess()).getCompound("HeldItem").isEmpty();
                h.assertTrue(empty == (index == 1), index == 0 ? "Arm deposited into a claimed depot" : "Arm failed control delivery");
            }
        } finally {
            for (var pos : List.of(inside, outside, target, control)) world.removeBlock(pos, false);
        }
    }
}
