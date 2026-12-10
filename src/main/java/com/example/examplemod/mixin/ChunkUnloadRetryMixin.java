package com.example.examplemod.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An old save-future callback can run after a new ticket has reclaimed its holder.
 * Vanilla checks pendingUnloads.remove(key, holder) only AFTER the readiness test.
 * With a completed save future and new generation references that stale callback
 * can enqueue itself indefinitely in the same drain (unbounded during flush).
 */
@Mixin(ChunkMap.class)
abstract class ChunkUnloadRetryMixin {
    @Shadow @Final private Long2ObjectLinkedOpenHashMap<ChunkHolder> pendingUnloads;

    @Inject(method = "scheduleUnload", at = @At("HEAD"), cancellable = true)
    private void ccec$ignoreReclaimedHolder(long key, ChunkHolder holder, CallbackInfo ci) {
        // Both the initial call and retries run on the chunk thread. Never remove an
        // entry, complete a future, or suppress a save for a still-pending holder.
        if (pendingUnloads.get(key) != holder) ci.cancel();
    }
}
