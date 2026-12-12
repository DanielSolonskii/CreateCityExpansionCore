package com.example.examplemod.mixin;

import com.example.examplemod.quarry.QuarryFanVisuals;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity;
import com.simibubi.create.content.kinetics.fan.EncasedFanRenderer;
import com.simibubi.create.content.kinetics.fan.FanVisual;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value={FanVisual.class,EncasedFanRenderer.class},remap=false)
abstract class QuarryFanSpeedMixin {
    @WrapOperation(method={"getFanSpeed","renderSafe"},at=@At(value="INVOKE",
            target="Lcom/simibubi/create/content/kinetics/fan/EncasedFanBlockEntity;getSpeed()F"))
    private float quarryFanSpeed(EncasedFanBlockEntity fan,Operation<Float> original){
        return QuarryFanVisuals.speed(fan,original.call(fan));
    }
}
