package com.example.examplemod.mixin;

import com.example.examplemod.command.EpfCommands;
import net.minecraft.world.damagesource.CombatRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(CombatRules.class)
abstract class CombatRulesMixin {
    @ModifyConstant(method = "getDamageAfterMagicAbsorb(FF)F", constant = @Constant(floatValue = 20.0F), require = 1)
    private static float ccec$enchantmentCap(float vanilla) {
        return EpfCommands.cap(vanilla);
    }
}
