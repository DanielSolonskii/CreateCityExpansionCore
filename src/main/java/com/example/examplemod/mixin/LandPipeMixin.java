package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.simibubi.create.content.fluids.OpenEndedPipe;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = OpenEndedPipe.class, remap = false)
abstract class LandPipeMixin {
    @Inject(method = "removeFluidFromSpace", at = @At("HEAD"), cancellable = true)
    private void ccec$guardPipeDrain(boolean simulate, CallbackInfoReturnable<FluidStack> result) {
        var pipe = (OpenEndedPipe) (Object) this;
        if (!LandGuard.canTransfer(pipe.getWorld(), pipe.getPos(), pipe.getOutputPos())) result.setReturnValue(FluidStack.EMPTY);
    }

    @Inject(method = "provideFluidToSpace", at = @At("HEAD"), cancellable = true)
    private void ccec$guardPipeFill(FluidStack fluid, boolean simulate, CallbackInfoReturnable<Boolean> result) {
        var pipe = (OpenEndedPipe) (Object) this;
        if (!LandGuard.canTransfer(pipe.getWorld(), pipe.getPos(), pipe.getOutputPos())) result.setReturnValue(false);
    }
}
