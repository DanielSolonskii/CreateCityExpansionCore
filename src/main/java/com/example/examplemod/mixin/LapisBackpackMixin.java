package com.example.examplemod.mixin;

import com.example.examplemod.event.StoredExperience;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tiviacz.travelersbackpack.common.BackpackAbilities", remap = false)
abstract class LapisBackpackMixin {
    @Inject(method = "lapisAbility", at = @At("HEAD"), cancellable = true)
    private void ccec$noRepeatBonus(Player player, ExperienceOrb orb, CallbackInfo ci) {
        if (StoredExperience.stored(orb)) ci.cancel();
    }
}
