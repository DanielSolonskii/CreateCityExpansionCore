package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.simibubi.create.content.logistics.chute.ChuteBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ChuteBlockEntity.class, remap = false)
abstract class LandChuteMixin {
    // Chutes use inventories immediately above/below. Only diagonal chute connections
    // can cross an XZ boundary, and fans may reverse the direction of those connections.
    @ModifyReturnValue(method = {"getTargetChute", "getInputChute"}, at = @At("RETURN"))
    private ChuteBlockEntity ccec$guardChute(ChuteBlockEntity neighbor) {
        if (neighbor == null) return null;
        var chute = (ChuteBlockEntity) (Object) this;
        return LandGuard.sameDomain(chute.getLevel(), chute.getBlockPos(), neighbor.getBlockPos()) ? neighbor : null;
    }
}
