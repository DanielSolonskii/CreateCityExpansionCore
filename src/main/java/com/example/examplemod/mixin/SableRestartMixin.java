package com.example.examplemod.mixin;

import com.example.examplemod.physics.SablePlotReservations;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer", remap = false)
abstract class SableRestartMixin {
    @Inject(method = "initialize", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;loadForceLoadedSubLevels()V"))
    private void ccec$readStoredPlots(CallbackInfo ci) {
        var container = (ServerSubLevelContainer)(Object)this;
        var storage = container.getHoldingChunkMap().getStorage();
        ((SablePlotReservations.Holder)this).ccec$reservePlots(
                SablePlotReservations.scan(storage.getFolder(), container.getLogSideLength()));
    }
}
