package com.example.examplemod.mixin;

import com.example.examplemod.physics.SableGrid;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.SubLevel", remap = false)
abstract class SableBoundsMixin {
    // Includes physics substeps, teleportation and block changes within a tick.
    @Inject(method = "updateBoundingBox", at = @At("RETURN"))
    private void ccec$boundsChanged(CallbackInfo ci) {
        var level = ((SubLevel)(Object)this).getLevel();
        if (SubLevelContainer.getContainer(level) instanceof SableGrid.Holder holder)
            holder.ccec$grid().invalidate();
    }
}
