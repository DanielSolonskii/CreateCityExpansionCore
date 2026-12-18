package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandInventory;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.foundation.blockEntity.behaviour.inventory.CapManipulationBehaviourBase;
import com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = CapManipulationBehaviourBase.class, remap = false)
abstract class LandInventoryAccessMixin {
    // Packagers also read the cached item handler directly, bypassing extract/insert.
    @ModifyExpressionValue(method = {"getInventory", "hasInventory"}, require = 2,
            at = @At(value = "FIELD", target = "Lcom/simibubi/create/foundation/blockEntity/behaviour/inventory/CapManipulationBehaviourBase;targetCapability:Ljava/lang/Object;"))
    private Object ccec$guardDirectInventory(Object handler) {
        return (Object) this instanceof InvManipulationBehaviour transfer
                ? LandInventory.guardLinkedInventory(transfer, handler) : handler;
    }
}
