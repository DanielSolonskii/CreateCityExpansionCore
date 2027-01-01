package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.List;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour.TransportedResult;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.fan.AirCurrent;
import com.simibubi.create.content.kinetics.fan.processing.FanProcessingType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

@Mixin(value=AirCurrent.class,remap=false)
abstract class ReputationAirMixin {
    @Inject(method="lambda$tickAffectedHandlers$0",at=@At("RETURN"))
    private void ccec$belt(Level world,FanProcessingType type,TransportedItemStackHandlerBehaviour belt,
                           TransportedItemStack input,CallbackInfoReturnable<TransportedResult> ci) {
        var result=ci.getReturnValue();
        if (!(world instanceof ServerLevel level) || result==null || result.doesNothing() || result.getOutputs()==null) return;
        var pos=BlockPos.containing(belt.getWorldPositionOf(input));
        for (var output:result.getOutputs()) if (!output.stack.is(input.stack.getItem()))
            ReputationProduction.crafted(level,pos,null,output.stack);
    }
}
