package com.example.examplemod.mixin;

import com.example.examplemod.hud.TabCityLabel;
import java.util.ArrayList;
import java.util.Collection;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientSuggestionProvider.class)
public abstract class ClientCommandNamesMixin {
    @Shadow @Final private ClientPacketListener connection;

    @Inject(method = "getOnlinePlayerNames", at = @At("RETURN"), cancellable = true)
    private void ccec$names(CallbackInfoReturnable<Collection<String>> result) {
        var names = new ArrayList<>(result.getReturnValue());
        for (var info : connection.getOnlinePlayers()) {
            String profile = info.getProfile().getName();
            if (!profile.matches("cs[a-z0-9]{14}")) continue;
            int index = names.indexOf(profile);
            if (index >= 0) names.set(index, TabCityLabel.playerName(info.getTabListDisplayName(), profile));
        }
        result.setReturnValue(names);
    }
}
