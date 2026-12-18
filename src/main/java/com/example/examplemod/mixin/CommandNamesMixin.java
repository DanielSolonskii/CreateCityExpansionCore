package com.example.examplemod.mixin;

import com.example.examplemod.auth.CommandNames;
import java.util.Collection;
import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CommandSourceStack.class)
public abstract class CommandNamesMixin {
    @Inject(method = "getOnlinePlayerNames", at = @At("HEAD"), cancellable = true)
    private void ccec$names(CallbackInfoReturnable<Collection<String>> result) {
        var server = ((CommandSourceStack)(Object)this).getServer();
        result.setReturnValue(server.getPlayerList().getPlayers().stream().map(CommandNames::suggestion)
                .collect(java.util.stream.Collectors.toList()));
    }
}
