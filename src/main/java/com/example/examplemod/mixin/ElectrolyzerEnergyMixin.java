package com.example.examplemod.mixin;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.energy.EnergyStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.maxenonyme.createsubmarine.submarine.block.entity.ElectrolyzerBlockEntity", remap = false)
abstract class ElectrolyzerEnergyMixin {
    // FE transfers are disabled on this server. Only the shaft and electrolysis may
    // change this internal buffer. No block capability or general FE storage is enabled.
    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/energy/EnergyStorage;receiveEnergy(IZ)I"))
    private int ccec$chargeAlternator(EnergyStorage storage, int generated, boolean simulate) {
        return ccec$adjustEnergy(storage, generated, simulate);
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/energy/EnergyStorage;extractEnergy(IZ)I"))
    private int ccec$consumeEnergy(EnergyStorage storage, int cost, boolean simulate) {
        return -ccec$adjustEnergy(storage, -cost, simulate);
    }

    @Unique
    private int ccec$adjustEnergy(EnergyStorage storage, int change, boolean simulate) {
        int before = storage.getEnergyStored();
        int after = Math.clamp((long) before + change, 0, storage.getMaxEnergyStored());
        if (!simulate && after != before) {
            var level = ((BlockEntity) (Object) this).getLevel();
            storage.deserializeNBT(level.registryAccess(), IntTag.valueOf(after));
        }
        return after - before;
    }

    // Create Deep Seas 3.4.8 also loads the entire battery via a single limited transfer.
    @Redirect(method = "read", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/energy/EnergyStorage;receiveEnergy(IZ)I"))
    private int ccec$restoreEnergy(EnergyStorage storage, int saved, boolean simulate,
                                   CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        if (simulate) return storage.receiveEnergy(saved, true);
        int energy = Math.clamp(saved, 0, storage.getMaxEnergyStored());
        storage.deserializeNBT(registries, IntTag.valueOf(energy));
        return energy;
    }
}
