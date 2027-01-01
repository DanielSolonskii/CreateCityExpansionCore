package com.example.examplemod.mixin;

import com.example.examplemod.event.StoredExperience;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = {
        "plus.dragons.createenchantmentindustry.common.fluids.experience.ExperienceEffectHandler",
        "plus.dragons.createenchantmentindustry.common.fluids.experience.ExperienceFluidType",
        "com.possible_triangle.sliceanddice.block.sprinkler.actions.ExperienceAction$Type"
}, remap = false)
abstract class FluidExperienceMixin {
    @Redirect(method = {"consume", "onVaporize", "giveToPlayers"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ExperienceOrb;award(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;I)V"))
    private void ccec$recover(ServerLevel level, Vec3 pos, int amount) {
        StoredExperience.release(level, pos, amount);
    }
}
