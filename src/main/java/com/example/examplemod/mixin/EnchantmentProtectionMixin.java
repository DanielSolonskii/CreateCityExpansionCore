package com.example.examplemod.mixin;

import com.example.examplemod.Config;
import net.minecraft.world.damagesource.CombatRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(CombatRules.class)
abstract class EnchantmentProtectionMixin {
    // Only the upper bound changes. Vanilla still applies four percent per EPF point.
    @ModifyArg(method = "getDamageAfterMagicAbsorb", index = 2,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(FFF)F"))
    private static float ccec$protectionLimit(float vanillaMax) {
        return Config.ENCHANTMENT_PROTECTION_CAP_PERCENT.get() / 4.0F;
    }
}
