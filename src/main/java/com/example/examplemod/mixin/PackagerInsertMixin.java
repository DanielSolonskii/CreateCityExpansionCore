package com.example.examplemod.mixin;

import com.example.examplemod.cargo.CargoInsertAttempt;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packager.PackagerItemHandler;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PackagerItemHandler.class, remap = false)
abstract class PackagerInsertMixin {
    @Shadow private PackagerBlockEntity blockEntity;

    @Inject(method = "insertItem", cancellable = true, require = 1, allow = 1,
            at = @At(value = "INVOKE", ordinal = 1, target =
                    "Lcom/simibubi/create/content/logistics/packager/PackagerBlockEntity;unwrapBox(Lnet/minecraft/world/item/ItemStack;Z)Z"))
    private void ccec$commitInsertion(int slot, ItemStack stack, boolean simulate, CallbackInfoReturnable<ItemStack> result) {
        if (!com.example.examplemod.cargo.CargoAddress.reserved(com.simibubi.create.content.logistics.box.PackageItem.getAddress(stack))) return;
        if (CargoInsertAttempt.refusedBeforeTransfer(() -> blockEntity.unwrapBox(stack, false))) {
            result.setReturnValue(stack);
            return;
        }
        blockEntity.triggerStockCheck();
        result.setReturnValue(stack.copyWithCount(stack.getCount() - 1));
    }
}
