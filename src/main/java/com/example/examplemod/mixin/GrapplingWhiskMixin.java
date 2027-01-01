package com.example.examplemod.mixin;

import com.example.examplemod.event.JetpackThrust;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.furtitwo.createstuffadditions.item.GrapplinHook", remap = false)
abstract class GrapplingWhiskMixin {
    @Shadow public static void release(ItemStack stack) { throw new AssertionError(); }

    @Inject(method = "tickHeld", at = @At("HEAD"), cancellable = true)
    private static void ccec$detach(Level level, Player player, ItemStack stack, CallbackInfo ci) {
        if (!JetpackThrust.recent(player)) return;
        release(stack);
        ci.cancel();
    }

    @Inject(method = "toggle", at = @At("HEAD"), cancellable = true)
    private static void ccec$preventImpact(Level level, Player player, ItemStack stack, CallbackInfoReturnable<Boolean> ci) {
        if (!JetpackThrust.recent(player)) return;
        release(stack);
        ci.setReturnValue(false);
    }
}
