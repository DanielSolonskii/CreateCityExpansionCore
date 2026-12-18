package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.drmangotea.tfmg.content.items.ScrewdriverItem", remap = false)
abstract class TfmgScrewdriverGuardMixin {
    @Inject(method = "useOn", at = @At("HEAD"), cancellable = true)
    private void ccec$checkPipeLock(UseOnContext context, CallbackInfoReturnable<InteractionResult> ci) {
        if (context.getLevel() instanceof ServerLevel level && (!(context.getPlayer() instanceof ServerPlayer player)
                || !LandGuard.canEdit(level, player, context.getClickedPos()))) {
            ci.setReturnValue(InteractionResult.FAIL);
        }
    }
}
