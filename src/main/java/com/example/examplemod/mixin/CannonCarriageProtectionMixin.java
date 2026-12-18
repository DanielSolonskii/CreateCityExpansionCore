package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Wrenching a carriage calls destroyBlock and places a carriage block directly. */
@Pseudo
@Mixin(targets = "rbasamoyai.createbigcannons.cannon_control.carriage.CannonCarriageEntity", remap = false)
abstract class CannonCarriageProtectionMixin {
    @Inject(method = "interact", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/cannon_control/carriage/CannonCarriageEntity;disassemble()V"),
            cancellable = true)
    private void ccec$checkCarriage(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> ci) {
        var carriage = (Entity) (Object) this;
        if (carriage.level() instanceof ServerLevel level && (!(player instanceof ServerPlayer serverPlayer)
                || !LandGuard.canEdit(level, serverPlayer, carriage.blockPosition()))) {
            ci.setReturnValue(InteractionResult.FAIL);
        }
    }
}
