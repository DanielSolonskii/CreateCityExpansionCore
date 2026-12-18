package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The spool walks a row of connectors at each end. Check both actual endpoints before linking. */
@Pseudo
@Mixin(targets = "com.drmangotea.tfmg.content.machinery.misc.winding_machine.SpoolItem", remap = false)
abstract class TfmgSpoolGuardMixin {
    @Inject(method = "useOn", at = {
            @At(value = "INVOKE", ordinal = 1, target = "Lnet/minecraft/world/item/ItemStack;has(Lnet/minecraft/core/component/DataComponentType;)Z"),
            @At(value = "INVOKE", target = "Lcom/drmangotea/tfmg/base/TFMGUtils;getCableType(Lnet/minecraft/resources/ResourceLocation;)Lcom/drmangotea/tfmg/content/electricity/connection/cable_type/CableType;")
    }, cancellable = true, require = 2)
    private void ccec$checkConnector(UseOnContext context, CallbackInfoReturnable<InteractionResult> ci,
                                      @Local(ordinal = 0) BlockPos current, @Local(ordinal = 2) BlockPos other) {
        if (!(context.getLevel() instanceof ServerLevel level)) return;
        // An unbound spool uses a sentinel position above the build limit.
        if (!(context.getPlayer() instanceof ServerPlayer player) || !LandGuard.canEdit(level, player, current)
                || !level.isOutsideBuildHeight(other) && !LandGuard.canEdit(level, player, other)) {
            ci.setReturnValue(InteractionResult.FAIL);
        }
    }
}
