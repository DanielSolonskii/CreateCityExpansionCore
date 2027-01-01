package com.example.examplemod.mixin;

import com.example.examplemod.event.StoredExperience;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

@Mixin(ExperienceOrb.class)
abstract class ExperienceOrbMixin {
    @Shadow public int value;

    @ModifyArg(method = "tryMergeToExisting", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"), index = 2)
    private static Predicate<ExperienceOrb> ccec$newExperience(Predicate<ExperienceOrb> original) {
        return original.and(orb -> !StoredExperience.stored(orb));
    }

    @Inject(method = "canMerge(Lnet/minecraft/world/entity/ExperienceOrb;)Z", at = @At("HEAD"), cancellable = true)
    private void ccec$separateSources(ExperienceOrb other, CallbackInfoReturnable<Boolean> ci) {
        if (StoredExperience.stored((ExperienceOrb) (Object) this) != StoredExperience.stored(other))
            ci.setReturnValue(false);
    }

    // Travelers Backpack changes value during PickupXp. A bonus belongs to just one pickup,
    // not every remaining member of the merged stack.
    @WrapMethod(method = "playerTouch")
    private void ccec$singlePickup(Player player, Operation<Void> original) {
        int before = value;
        try {
            original.call(player);
        } finally {
            value = before;
        }
    }
}
