package com.example.examplemod.mixin;

import com.example.examplemod.territory.MountedCannon;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity", remap = false)
abstract class CannonMountPositionMixin implements MountedCannon {
    @Shadow private BlockPos controllerPos;

    @Override public BlockPos ccec$mount() {
        return controllerPos;
    }
}
