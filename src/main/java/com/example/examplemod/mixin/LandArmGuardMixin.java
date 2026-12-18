package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Recheck the current territory even for a saved point or a transfer already in motion. */
@Mixin(value = ArmBlockEntity.class, remap = false)
abstract class LandArmGuardMixin {
    @Unique
    private boolean ccec$mayReach(ArmInteractionPoint point) {
        var arm = (ArmBlockEntity) (Object) this;
        return LandGuard.canTransfer(arm.getLevel(), arm.getBlockPos(), point.getPos());
    }

    @WrapOperation(method = {"searchForItem", "searchForDestination", "simulateInsertion", "depositItem", "collectItem"},
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/kinetics/mechanicalArm/ArmInteractionPoint;isValid()Z"),
            require = 5)
    private boolean ccec$checkArmTarget(ArmInteractionPoint point, Operation<Boolean> valid) {
        return ccec$mayReach(point) && valid.call(point);
    }

    // Belt points can hold a transported stack in place while the arm is still moving.
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/mechanicalArm/ArmInteractionPoint;keepAlive()V"))
    private void ccec$checkHeldStack(ArmInteractionPoint point, Operation<Void> keepAlive) {
        if (ccec$mayReach(point)) keepAlive.call(point);
    }
}
