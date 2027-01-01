package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.deployer.BeltDeployerCallbacks;
import com.simibubi.create.content.kinetics.deployer.DeployerBlockEntity;
import java.util.List;

@Mixin(value=BeltDeployerCallbacks.class,remap=false)
abstract class ReputationDeployerMixin {
    @ModifyExpressionValue(method="activate",at=@At(value="INVOKE",
            target="Lcom/simibubi/create/foundation/recipe/RecipeApplier;applyRecipeOn(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/crafting/Recipe;Z)Ljava/util/List;"))
    private static List<ItemStack> ccec$assembled(List<ItemStack> results,TransportedItemStack input,
            TransportedItemStackHandlerBehaviour belt,DeployerBlockEntity deployer) {
        if (deployer.getLevel() instanceof ServerLevel level && !deployer.isVirtual()) {
            for (var output:results) if (!output.is(input.stack.getItem()))
                ReputationProduction.crafted(level,deployer.getBlockPos(),null,output);
        }
        return results;
    }
}
