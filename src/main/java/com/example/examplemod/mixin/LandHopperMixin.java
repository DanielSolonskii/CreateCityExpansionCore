package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEnvironmentEvents;
import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
abstract class LandHopperMixin {
    // Run before NeoForge's inventory hooks as well as the vanilla container paths.
    @Inject(method = "ejectItems", at = @At("HEAD"), cancellable = true)
    private static void ccec$limitEjection(Level level, BlockPos pos, HopperBlockEntity hopper,
                                           CallbackInfoReturnable<Boolean> result) {
        var target = pos.relative(hopper.getBlockState().getValue(HopperBlock.FACING));
        if (!LandGuard.canTransfer(level, pos, target)) result.setReturnValue(false);
    }

    @Inject(method = "suckInItems", at = @At("HEAD"), cancellable = true)
    private static void ccec$limitCartIntake(Level level, Hopper hopper, CallbackInfoReturnable<Boolean> result) {
        // A fixed hopper and the container above always share the same column.
        if (hopper instanceof MinecartHopper cart && !LandEnvironmentEvents.canAffectLand(cart, cart.blockPosition())) {
            result.setReturnValue(false);
        }
    }

    @Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z",
            at = @At("HEAD"), cancellable = true)
    private static void ccec$limitPickup(Container dest, ItemEntity item, CallbackInfoReturnable<Boolean> result) {
        if (dest instanceof MinecartHopper cart && !LandEnvironmentEvents.canAffectLand(cart, item.blockPosition())
                || dest instanceof HopperBlockEntity hopper
                && !LandGuard.canTransfer(item.level(), hopper.getBlockPos(), item.blockPosition())) {
            result.setReturnValue(false);
        }
    }
}
