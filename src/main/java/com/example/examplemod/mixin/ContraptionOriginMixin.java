package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.simibubi.create.content.contraptions.bearing.BearingContraption;
import com.simibubi.create.content.contraptions.bearing.ClockworkContraption;
import com.simibubi.create.content.contraptions.bearing.StabilizedContraption;
import com.simibubi.create.content.contraptions.piston.PistonContraption;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** These controllers start searching one or more blocks away from their actual base. */
@Mixin({BearingContraption.class, ClockworkContraption.class, StabilizedContraption.class, PistonContraption.class})
public abstract class ContraptionOriginMixin {
    @Inject(method = "assemble", at = @At("HEAD"))
    private void ccec$rememberBase(Level level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        ((CreateAction.Anchored) this).ccec$controller(level, pos);
    }
}
