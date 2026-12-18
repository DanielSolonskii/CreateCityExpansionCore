package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.simibubi.create.content.contraptions.ContraptionCollider;
import com.simibubi.create.content.contraptions.TranslatingContraption;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ContraptionCollider.class)
public abstract class ContraptionCollisionMixin {
    @Inject(method = "isCollidingWithWorld", at = @At("HEAD"), cancellable = true)
    private static void ccec$claimCollision(Level level, TranslatingContraption body, BlockPos next,
                                            Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (!(level instanceof ServerLevel) || direction.getAxis().isVertical()) return;
        try (var ignored = CreateAction.machine(level, CreateAction.origin(level, body))) {
            for (BlockPos local : body.getBlocks().keySet()) {
                // Check the leading edge, including non-solid blocks excluded by Create's colliders.
                if (!body.getBlocks().containsKey(local.relative(direction))
                        && !CreateAction.permits(level, next.offset(local))) {
                    cir.setReturnValue(true);
                    return;
                }
            }
        }
    }
}
