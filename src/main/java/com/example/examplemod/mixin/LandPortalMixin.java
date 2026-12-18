package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Cancellable;
import net.minecraft.BlockUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.portal.PortalForcer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/** Automatic exits have no trusted builder. Existing portals still work. */
@Mixin(PortalForcer.class)
abstract class LandPortalMixin {
    @Shadow @Final protected ServerLevel level;

    @Inject(method = "canHostFrame", at = @At("RETURN"), cancellable = true)
    private void ccec$frame(BlockPos base, BlockPos.MutableBlockPos scratch, Direction direction, int offset,
                            CallbackInfoReturnable<Boolean> ci) {
        if (!ci.getReturnValueZ() || offset != 0) return;
        for (int i = -1; i <= 2; i++) {
            if (LandGuard.protectedAt(level, base.relative(direction, i))) {
                ci.setReturnValue(false);
                return;
            }
        }
    }

    // When no candidate was found, vanilla forcibly clears a platform before building the frame.
    @ModifyExpressionValue(method = "createPortal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/border/WorldBorder;clampToBounds(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos ccec$forcedExit(BlockPos base, BlockPos requested, Direction.Axis axis,
                                     @Cancellable CallbackInfoReturnable<Optional<BlockUtil.FoundRectangle>> ci) {
        var along = Direction.get(Direction.AxisDirection.POSITIVE, axis);
        for (int i = -1; i <= 2; i++) {
            var column = base.relative(along, i);
            if (LandGuard.protectedAt(level, column) || (i == 0 || i == 1)
                    && (LandGuard.protectedAt(level, column.relative(along.getClockWise()))
                    || LandGuard.protectedAt(level, column.relative(along.getCounterClockWise())))) {
                ci.setReturnValue(Optional.empty());
                break;
            }
        }
        return base;
    }
}
