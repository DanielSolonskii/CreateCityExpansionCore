package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.*;

@Mixin(ServerPlayer.class)
abstract class ReputationSmithingMixin {
    // Both result slots award the recipe after successful pickup, even when Shift emptied the stack.
    @Inject(method="triggerRecipeCrafted",at=@At("HEAD"))
    private void ccec$upgrade(RecipeHolder<?> holder,List<ItemStack> inputs,CallbackInfo ci) {
        var recipe=holder.value();
        if (recipe.getType()!=RecipeType.SMITHING && recipe.getType()!=RecipeType.STONECUTTING) return;
        if (recipe instanceof SmithingTrimRecipe) return;
        var player=(ServerPlayer)(Object)this;
        var result=recipe.getResultItem(player.registryAccess());
        for (var input:inputs) if (input.is(result.getItem())) return;
        ReputationProduction.crafted(player.serverLevel(),player.blockPosition(),player,result);
    }
}
