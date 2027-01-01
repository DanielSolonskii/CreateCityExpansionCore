package com.example.examplemod.mixin;

import com.example.examplemod.auth.PlayerNames;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets = "dev.createserver.blockledger.LedgerFilters", remap = false)
abstract class LedgerFilterMixin {
    // Resolve once before pagination so SQL lookup and rollback match the same actor,
    // including entries recorded under a previous login alias.
    @ModifyArg(method = "parse", index = 6, at = @At(value = "INVOKE",
            target = "Ldev/createserver/blockledger/Query;<init>(Ljava/lang/String;IIIIJLjava/lang/String;Ldev/createserver/blockledger/Action;Ljava/lang/String;I)V"))
    private static String ccec$userFilter(String user) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread()) return user;
        var id = PlayerNames.uniqueSavedId(server, user);
        return id == null ? user : id.toString();
    }
}
