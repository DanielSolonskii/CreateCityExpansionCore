package com.example.examplemod.mixin;

import com.example.examplemod.auth.PlayerDisplayNames;
import com.example.examplemod.compat.LedgerActor;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "dev.createserver.blockledger.Entry", remap = false)
abstract class LedgerEntryMixin implements LedgerActor {
    // Capture the name before the immutable entry goes to the database worker.
    @ModifyVariable(method = "at", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static String ccec$recordName(String actor, @Local(argsOnly = true) ServerLevel level,
                                         @Local(argsOnly = true, ordinal = 1) String uuid) {
        String name = LedgerActor.display(level.getServer(), uuid, actor);
        return PlayerDisplayNames.UNKNOWN.equals(name) ? actor : name;
    }
}
