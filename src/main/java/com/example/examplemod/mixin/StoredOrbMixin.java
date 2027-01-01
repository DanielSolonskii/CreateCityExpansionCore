package com.example.examplemod.mixin;

import com.example.examplemod.event.StoredExperience;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = {
        "com.simibubi.create.content.materials.ExperienceNuggetItem",
        "com.possible_triangle.sliceanddice.block.sprinkler.actions.ExperienceAction$Type"
}, remap = false)
abstract class StoredOrbMixin {
    @ModifyExpressionValue(method = {"use", "dropOnFloor"}, at = @At(value = "NEW", target = "net/minecraft/world/entity/ExperienceOrb"))
    private ExperienceOrb ccec$stored(ExperienceOrb orb) {
        return StoredExperience.mark(orb);
    }
}
