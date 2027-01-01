package com.example.examplemod.mixin;

import com.example.examplemod.chunkloader.StorageChunks;
import com.simibubi.create.foundation.ICapabilityProvider;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = {
        "com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity",
        "com.hlysine.create_connected.content.itemsilo.ItemSiloBlockEntity"
}, remap = false)
abstract class StorageInventoryMixin implements StorageChunks.Part {
    @Shadow(remap = false) protected ICapabilityProvider<IItemHandler> itemCapability;

    @Override public void ccec$forgetInventory() {
        itemCapability = null;
        ((BlockEntity)(Object)this).invalidateCapabilities();
    }

    // Both mods otherwise cache a dummy ItemStackHandler for each missing part.
    @Inject(method = "initCapability", at = @At("HEAD"), cancellable = true)
    private void ccec$requireLoadedStorage(CallbackInfo ci) {
        if (((BlockEntity)(Object)this).getLevel() instanceof ServerLevel level
                && !StorageChunks.available(level, this)) {
            itemCapability = null;
            ci.cancel();
        }
    }
}
