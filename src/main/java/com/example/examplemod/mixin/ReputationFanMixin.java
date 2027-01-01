package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.kinetics.fan.processing.FanProcessing;
import net.minecraft.world.entity.item.ItemEntity;

@Mixin(value=FanProcessing.class,remap=false)
abstract class ReputationFanMixin {
    @ModifyExpressionValue(method="applyProcessing(Lnet/minecraft/world/entity/item/ItemEntity;Lcom/simibubi/create/content/kinetics/fan/processing/FanProcessingType;)Z",
            at=@At(value="INVOKE",target="Lcom/simibubi/create/content/kinetics/fan/processing/FanProcessingType;process(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;)Ljava/util/List;"))
    private static List<ItemStack> ccec$world(List<ItemStack> outputs,ItemEntity input) {
        if (outputs!=null && input.level() instanceof ServerLevel level)
            for (var output:outputs) if (!output.is(input.getItem().getItem()))
                ReputationProduction.crafted(level,input.blockPosition(),null,output);
        return outputs;
    }
}
