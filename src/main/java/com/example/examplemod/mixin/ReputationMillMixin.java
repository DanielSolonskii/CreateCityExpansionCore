package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity;

@Mixin(value=MillstoneBlockEntity.class,remap=false)
abstract class ReputationMillMixin {
    @ModifyExpressionValue(method="process",at=@At(value="INVOKE",
            target="Lcom/simibubi/create/content/kinetics/millstone/MillingRecipe;rollResults(Lnet/minecraft/util/RandomSource;)Ljava/util/List;"))
    private List<ItemStack> ccec$process(List<ItemStack> outputs) {
        var block=(MillstoneBlockEntity)(Object)this;
        if (block.getLevel() instanceof ServerLevel level && !block.isVirtual())
            for (var stack:outputs) ReputationProduction.crafted(level,block.getBlockPos(),null,stack);
        return outputs;
    }
}
