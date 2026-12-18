package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Cancellable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Check the scanned barrel and the output before CBC moves ammunition between block entities. */
@Pseudo
@Mixin(targets = {
        "rbasamoyai.createbigcannons.equipment.manual_loading.RamRodItem",
        "rbasamoyai.createbigcannons.equipment.manual_loading.WormItem"
}, remap = false)
abstract class CannonManualLoadingMixin {
    @ModifyExpressionValue(method = "useOn", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;I)Lnet/minecraft/core/BlockPos;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;")
    }, require = 2)
    private BlockPos ccec$checkLoading(BlockPos pos, UseOnContext context,
                                       @Cancellable CallbackInfoReturnable<InteractionResult> ci) {
        if (!(context.getLevel() instanceof ServerLevel level)) return pos;
        boolean allowed = context.getPlayer() instanceof ServerPlayer player
                ? LandGuard.canEdit(level, player, pos) : !LandGuard.protectedAt(level, pos);
        if (!allowed) ci.setReturnValue(InteractionResult.FAIL);
        return pos;
    }
}
