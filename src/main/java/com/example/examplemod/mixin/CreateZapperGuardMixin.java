package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.equipment.zapper.ZapperInteractionHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ZapperInteractionHandler.class)
public abstract class CreateZapperGuardMixin {
    // The sample comes from Create's own long-range ray, not the LeftClickBlock event position.
    @Inject(method = "trySelect", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;destroyBlockProgress(ILnet/minecraft/core/BlockPos;I)V"), cancellable = true)
    private static void ccec$beforeCopy(ItemStack stack, Player player, CallbackInfoReturnable<Boolean> cir,
                                        @Local BlockPos sample) {
        if (player instanceof ServerPlayer server && !LandGuard.canEdit(server.serverLevel(), server, sample))
            cir.setReturnValue(false);
    }
}
