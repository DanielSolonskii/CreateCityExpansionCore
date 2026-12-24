package com.example.examplemod.mixin;

import com.example.examplemod.world.BackpackCheckpoint;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerDataStorage.class)
abstract class PlayerBackpackMixin {
    @Inject(method = "save", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/Util;safeReplaceFile(Ljava/nio/file/Path;Ljava/nio/file/Path;Ljava/nio/file/Path;)V"))
    private void ccec$checkpoint(Player player, CallbackInfo ci, @Local CompoundTag saved) {
        if (player instanceof ServerPlayer serverPlayer) BackpackCheckpoint.player(serverPlayer, saved);
    }
}
