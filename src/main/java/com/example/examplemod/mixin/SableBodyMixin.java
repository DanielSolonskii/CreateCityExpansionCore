package com.example.examplemod.mixin;

import com.example.examplemod.physics.SableTiming;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.ServerSubLevel", remap = false)
abstract class SableBodyMixin implements SableTiming.Holder {
    @Unique private final SableTiming ccec$sample = new SableTiming();
    @Unique private long ccec$start;

    @Override public SableTiming ccec$timing() { return ccec$sample; }

    @Inject(method = "prePhysicsTick", at = @At("HEAD"))
    private void ccec$begin(CallbackInfo ci) { ccec$start = System.nanoTime(); }

    @Inject(method = "prePhysicsTick", at = @At("RETURN"))
    private void ccec$end(CallbackInfo ci) {
        long elapsed = System.nanoTime() - ccec$start;
        int now = ((ServerSubLevel)(Object)this).getLevel().getServer().getTickCount();
        ccec$sample.record(now, elapsed);
    }
}
