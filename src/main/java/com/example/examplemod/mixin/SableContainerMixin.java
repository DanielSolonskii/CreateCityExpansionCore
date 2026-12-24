package com.example.examplemod.mixin;

import com.example.examplemod.physics.SableGrid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.SubLevelContainer", remap = false)
abstract class SableContainerMixin implements SableGrid.Holder {
    @Unique private final SableGrid ccec$index = new SableGrid();

    @Override public SableGrid ccec$grid() { return ccec$index; }

    @Inject(method = "allocateSubLevel", at = @At("RETURN"))
    private void ccec$added(CallbackInfoReturnable<?> ci) { ccec$index.invalidate(); }

    @Inject(method = "removeSubLevel", at = @At("RETURN"))
    private void ccec$removed(CallbackInfo ci) { ccec$index.invalidate(); }
}
