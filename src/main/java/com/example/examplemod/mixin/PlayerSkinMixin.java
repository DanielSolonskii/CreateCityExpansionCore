package com.example.examplemod.mixin;

import com.example.examplemod.client.LauncherSkins;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerInfo.class)
public abstract class PlayerSkinMixin {
    @Inject(method="getSkin",at=@At("RETURN"),cancellable=true)
    private void ccec$launcherSkin(CallbackInfoReturnable<PlayerSkin> result) {
        var info=(PlayerInfo)(Object)this;
        var original=result.getReturnValue();
        var skin=LauncherSkins.resolve(info.getProfile().getId(),original);
        if (skin!=original) result.setReturnValue(skin);
    }
}
