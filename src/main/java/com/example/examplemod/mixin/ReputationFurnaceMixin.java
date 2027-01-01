package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;

@Mixin(AbstractFurnaceBlockEntity.class)
abstract class ReputationFurnaceMixin {
    @Inject(method="burn",at=@At("RETURN"))
    private static void ccec$cooked(RegistryAccess registries,RecipeHolder<?> recipe,NonNullList<ItemStack> inventory,
                                    int limit,AbstractFurnaceBlockEntity furnace,CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValueZ() && recipe!=null && furnace.getLevel() instanceof ServerLevel level)
            ReputationProduction.crafted(level,furnace.getBlockPos(),null,recipe.value().getResultItem(registries));
    }
}
