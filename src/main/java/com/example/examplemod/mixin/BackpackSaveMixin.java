package com.example.examplemod.mixin;

import com.example.examplemod.world.BackpackCheckpoint;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tiviacz.travelersbackpack.blockentity.BackpackBlockEntity", remap = false)
abstract class BackpackSaveMixin {
    @Unique private long ccec$nextPackCheck;
    @Unique private int ccec$lastPackHash;

    @Inject(method = "saveAdditional", at = @At("RETURN"))
    private void ccec$checkpoint(CompoundTag saved, HolderLookup.Provider registries, CallbackInfo ci) {
        var self = (BlockEntity)(Object)this;
        if (self.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()
                && !self.isRemoved() && saved.contains("Backpack", 10)) {
            // The mod also calls saveAdditional for client update packets.
            int hash = saved.getCompound("Backpack").hashCode();
            if (level.getGameTime() < ccec$nextPackCheck && hash == ccec$lastPackHash) return;
            ccec$lastPackHash = hash;
            ccec$nextPackCheck = level.getGameTime() + 200;
            BackpackCheckpoint.placed(level, self, saved);
        }
    }
}
