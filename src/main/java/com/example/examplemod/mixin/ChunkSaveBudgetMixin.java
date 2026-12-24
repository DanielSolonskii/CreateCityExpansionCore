package com.example.examplemod.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * The last loop scans all visible holders, including Sable plots. The server's
 * time supplier reads the hypervisor clock even for holders that cannot save.
 * Batch only these deadline polls. The unload queue and forced saves must keep
 * their own checks. No holder, plot check, POI flush or cooldown is bypassed.
 */
@Mixin(ChunkMap.class)
abstract class ChunkSaveBudgetMixin {
    @WrapOperation(method = "processUnloads",
            slice = @Slice(from = @At(value = "FIELD", target =
                    "Lnet/minecraft/server/level/ChunkMap;visibleChunkMap:Lit/unimi/dsi/fastutil/longs/Long2ObjectLinkedOpenHashMap;")),
            at = @At(value = "INVOKE", target = "Ljava/util/function/BooleanSupplier;getAsBoolean()Z"),
            require = 1, allow = 1)
    private boolean ccec$pollSaveBudget(BooleanSupplier budget, Operation<Boolean> poll,
                                       @Share("saveScan") LocalIntRef remaining) {
        int left = remaining.get();
        if (left > 0) {
            remaining.set(left - 1);
            return true;
        }
        if (!poll.call(budget)) return false;
        remaining.set(7);
        return true;
    }

    // A write can be expensive. Always recheck the deadline immediately afterwards.
    @ModifyExpressionValue(method = "processUnloads", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/level/ChunkMap;saveChunkIfNeeded(Lnet/minecraft/server/level/ChunkHolder;)Z"),
            require = 1, allow = 1)
    private boolean ccec$afterSave(boolean saved, @Share("saveScan") LocalIntRef remaining) {
        if (saved) remaining.set(0);
        return saved;
    }
}
