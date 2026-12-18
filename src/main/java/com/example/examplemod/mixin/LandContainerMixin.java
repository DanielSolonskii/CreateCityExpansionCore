package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandInventory;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = InvManipulationBehaviour.class, remap = false)
abstract class LandContainerMixin {
    // Both funnel variants access the cached handler directly, including simulated moves.
    @ModifyExpressionValue(method = {
            "extract(Lcom/simibubi/create/foundation/item/ItemHelper$ExtractionCountMode;ILjava/util/function/Predicate;)Lnet/minecraft/world/item/ItemStack;",
            "insert(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"
    }, require = 2, at = @At(value = "FIELD",
            target = "Lcom/simibubi/create/foundation/blockEntity/behaviour/inventory/InvManipulationBehaviour;targetCapability:Ljava/lang/Object;"))
    private Object ccec$guardInventory(Object handler) {
        return LandInventory.guardLinkedInventory((InvManipulationBehaviour) (Object) this, handler);
    }
}
