package com.example.examplemod.mixin;

import com.example.examplemod.city.KnockdownService;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class KnockdownPlayerMixin {
    @Inject(method={"teleportTo(DDD)V","teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V"},
            at=@At("HEAD"), cancellable=true)
    private void ccec$blockWarp(CallbackInfo ci) {
        if (KnockdownService.downed((ServerPlayer)(Object)this)) ci.cancel();
    }

    @Inject(method="teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at=@At("HEAD"), cancellable=true)
    private void ccec$blockRelativeWarp(CallbackInfoReturnable<Boolean> ci) {
        if (KnockdownService.downed((ServerPlayer)(Object)this)) ci.setReturnValue(false);
    }
}
