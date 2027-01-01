package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEditScope;
import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
abstract class LandLevelMixin {
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"), cancellable = true)
    private void ccec$guardWrite(BlockPos pos, BlockState state, int flags, int recursion,
                                 CallbackInfoReturnable<Boolean> ci) {
        if ((Object) this instanceof ServerLevel level && !LandEditScope.permitsWrite(level, pos, state)) {
            ci.setReturnValue(false);
        }
    }

    // destroyBlock emits drops and break effects BEFORE calling setBlock.
    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",
            at = @At("HEAD"), cancellable = true)
    private void ccec$guardDrops(BlockPos pos, boolean drop, Entity source, int recursion,
                                 CallbackInfoReturnable<Boolean> ci) {
        if ((Object) this instanceof ServerLevel level && (!LandEditScope.permits(level, pos)
                || source instanceof ServerPlayer player && !LandGuard.canEdit(level, player, pos)
                || (source instanceof Mob || source instanceof Projectile) && LandGuard.protectedAt(level, pos))) {
            ci.setReturnValue(false);
        }
    }

    @Inject(method = "removeBlockEntity", at = @At("HEAD"), cancellable = true)
    private void ccec$guardContents(BlockPos pos, CallbackInfo ci) {
        if ((Object) this instanceof ServerLevel level && !LandEditScope.permits(level, pos)) ci.cancel();
    }
}
