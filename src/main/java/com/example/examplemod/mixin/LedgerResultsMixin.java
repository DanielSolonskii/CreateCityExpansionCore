package com.example.examplemod.mixin;

import com.example.examplemod.compat.LedgerActor;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "dev.createserver.blockledger.LedgerCommands", remap = false)
abstract class LedgerResultsMixin {
    // Repair old aliases on the server thread, only for the rows being shown.
    @Redirect(method = "results", at = @At(value = "INVOKE",
            target = "Ldev/createserver/blockledger/Entry;actor()Ljava/lang/String;"))
    private static String ccec$displayName(@Coerce Object entry, @Local(argsOnly = true) CommandSourceStack source) {
        LedgerActor row = (LedgerActor) entry;
        return LedgerActor.display(source.getServer(), row.uuid(), row.actor());
    }
}
