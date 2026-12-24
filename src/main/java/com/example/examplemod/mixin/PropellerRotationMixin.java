package com.example.examplemod.mixin;

import net.minecraft.core.Direction;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Aeronautics 1.3.2 copies this rotation in tick and reads it in pushEntities.
 * Never share a mutable quaternion between propellers or cache a craft's pose. */
@Pseudo
@Mixin(targets = {
        "dev.eriksonn.aeronautics.content.blocks.propeller.small.BasePropellerBlockEntity",
        "dev.eriksonn.aeronautics.content.blocks.propeller.behaviour.PropellerActorBehaviour"
}, remap = false)
abstract class PropellerRotationMixin {
    @Unique private Direction ccec$lastFacing;
    @Unique private Quaternionf ccec$facingRotation;

    @Redirect(method = {"tick", "pushEntities"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/Direction;getRotation()Lorg/joml/Quaternionf;"),
            require = 0)
    private Quaternionf ccec$rotationForFacing(Direction facing) {
        if (facing != ccec$lastFacing) {
            ccec$facingRotation = facing.getRotation();
            ccec$lastFacing = facing;
        }
        return ccec$facingRotation;
    }
}
