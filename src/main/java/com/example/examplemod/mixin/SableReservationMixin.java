package com.example.examplemod.mixin;

import com.example.examplemod.physics.SablePlotReservations;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.BitSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.SubLevelContainer", remap = false)
abstract class SableReservationMixin implements SablePlotReservations.Holder {
    @Unique private BitSet ccec$storedPlots;

    @Override public void ccec$reservePlots(BitSet slots) { ccec$storedPlots = slots; }

    // Only the allocator for NEW bodies consults this mask. Loading an existing
    // body still goes through allocateSubLevel with its recorded coordinates.
    @WrapOperation(method = "getFirstEmptyPlot", at = @At(value = "INVOKE",
            target = "Ljava/util/BitSet;get(I)Z"))
    private boolean ccec$checkStoredPlot(BitSet occupied, int slot, Operation<Boolean> original) {
        return original.call(occupied, slot) || (ccec$storedPlots != null && ccec$storedPlots.get(slot));
    }
}
