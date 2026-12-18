package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ControlledContraptionEntity.class)
public abstract class CreateLegacyControllerMixin {
    @Shadow protected BlockPos controllerPos;

    // Pre-update bearings, pistons and pulleys have a persisted stationary controller.
    // Never infer ownership from a passing vehicle's current coordinates.
    @Inject(method = "readAdditional", at = @At("RETURN"))
    private void ccec$restoreController(CompoundTag data, boolean spawn, CallbackInfo ci) {
        var entity = (ControlledContraptionEntity) (Object) this;
        if (!spawn && controllerPos != null && entity.getContraption() instanceof CreateAction.Anchored body)
            body.ccec$controller(entity.level(), controllerPos);
    }
}
