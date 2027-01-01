package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;
import java.util.List;

@Mixin(value=BasinBlockEntity.class,remap=false)
abstract class ReputationBasinMixin {
    @Inject(method="acceptOutputs",at=@At("RETURN"))
    private void ccec$batch(List<ItemStack> items,List<FluidStack> fluids,boolean simulate,
                            CallbackInfoReturnable<Boolean> ci) {
        var basin=(BasinBlockEntity)(Object)this;
        if (!simulate && ci.getReturnValueZ() && basin.getLevel() instanceof ServerLevel level && !basin.isVirtual()) {
            for (var output:items) ReputationProduction.crafted(level,basin.getBlockPos(),null,output);
            for (var fluid:fluids) ReputationProduction.mixed(level,basin.getBlockPos(),fluid);
        }
    }
}
