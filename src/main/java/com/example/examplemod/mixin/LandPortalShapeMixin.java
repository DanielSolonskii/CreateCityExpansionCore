package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.portal.PortalShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PortalShape.class)
abstract class LandPortalShapeMixin {
    @Shadow @Final private LevelAccessor level;
    @Shadow @Final private Direction rightDir;
    @Shadow @Final private int width;
    @Shadow private BlockPos bottomLeft;

    @Inject(method = "createPortalBlocks", at = @At("HEAD"), cancellable = true)
    private void ccec$portalInterior(CallbackInfo ci) {
        if (!(level instanceof ServerLevel server)) return;
        for (int i = 1; i < width; i++) {
            if (!LandGuard.sameDomain(server, bottomLeft, bottomLeft.relative(rightDir, i))) {
                ci.cancel();
                return;
            }
        }
    }
}
