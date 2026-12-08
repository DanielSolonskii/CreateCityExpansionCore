package com.example.examplemod.mixin;

import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.RecipeBookMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RecipeBookComponent.class)
public abstract class InventoryRecipeBookMixin {
    @Shadow
    private RecipeBookMenu<?, ?> menu;

    @Inject(method = "isVisibleAccordingToBookData", at = @At("HEAD"), cancellable = true)
    private void ccec$hideInventoryRecipeBook(CallbackInfoReturnable<Boolean> callback) {
        if (menu instanceof InventoryMenu) {
            callback.setReturnValue(false);
        }
    }
}
