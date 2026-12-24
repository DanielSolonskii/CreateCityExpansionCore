package com.example.examplemod.mixin;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** CBC AT 0.1.4c rocket pods and rails still link against the two-argument CBC API. */
@Pseudo
@Mixin(targets = "rbasamoyai.createbigcannons.cannon_control.ControlPitchContraption", remap = false)
public interface RocketRecoilMixin {
    @Shadow
    void onRecoil(Vec3 impulse, Vec3 point, AbstractContraptionEntity entity);

    // Same world-space breech center as CBC 5.11.7 MountedAutocannonContraption.fireShot.
    default void onRecoil(Vec3 impulse, AbstractContraptionEntity entity) {
        onRecoil(impulse, entity.toGlobalVector(Vec3.atCenterOf(BlockPos.ZERO), 0), entity);
    }
}
