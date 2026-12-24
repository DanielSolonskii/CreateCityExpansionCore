package com.example.examplemod.mixin.disc;

import com.example.examplemod.disc.DiscPosition;
import com.example.examplemod.disc.DiscStream;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.motvard.customdiscs.client.audio.CustomDiscSoundInstance", remap = false)
abstract class DiscSoundMixin extends AbstractTickableSoundInstance {
    @Shadow @Final private BlockPos jukeboxPos;
    @Shadow @Final private int entityId;
    @Unique private volatile boolean ccec$failed;

    protected DiscSoundMixin(SoundEvent event, SoundSource source, RandomSource random) {
        super(event, source, random);
    }

    // Project before SoundEngine.play so Sable doesn't replace the custom streaming sound.
    @Inject(method = {"<init>(Lnet/minecraft/core/BlockPos;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;J)V",
            "tick"}, at = @At("RETURN"))
    private void ccec$follow(CallbackInfo ci) {
        if (ccec$failed) stop();
        if (entityId >= 0 || isStopped()) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var pos = DiscPosition.world(level, jukeboxPos);
        x = pos.x;
        y = pos.y;
        z = pos.z;
    }

    @Inject(method = "getStream", at = @At("RETURN"), cancellable = true)
    private void ccec$guard(CallbackInfoReturnable<CompletableFuture<AudioStream>> ci) {
        ci.setReturnValue(ci.getReturnValue().<AudioStream>thenApply(DiscStream::new)
                .whenComplete((stream, failure) -> {
                    if (failure != null) ccec$failed = true;
                }));
    }
}
