package com.example.examplemod.mixin.simulated;

import com.example.examplemod.territory.CreateAction;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.simulated_team.simulated.content.blocks.physics_assembler.PhysicsAssemblerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(PhysicsAssemblerBlockEntity.class)
public abstract class CreateSimPlacementMixin {
    @Unique private UUID ccec$requester;

    // Alignment takes multiple ticks. Carry only the requester, then recheck the final coordinates.
    @Inject(method = "startDisassembling", at = @At("HEAD"))
    private void ccec$rememberRequester(CallbackInfo ci) {
        ccec$requester = CreateAction.operatorId();
    }

    @WrapMethod(method = "placeIntoWorld")
    private void ccec$finishAlignment(Operation<Void> original) {
        var level = ((PhysicsAssemblerBlockEntity) (Object) this).getLevel();
        try (var ignored = CreateAction.operator(level, ccec$requester)) {
            original.call();
        } finally {
            ccec$requester = null;
        }
    }
}
