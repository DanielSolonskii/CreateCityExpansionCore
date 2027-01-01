package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.simibubi.create.content.kinetics.press.MechanicalPressBlockEntity;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=MechanicalPressBlockEntity.class,remap=false)
abstract class ReputationPressMixin {
    @Inject(method="onItemPressed",at=@At("HEAD"))
    private void ccec$pressed(ItemStack result,CallbackInfo ci) {
        var press=(MechanicalPressBlockEntity)(Object)this;
        if (press.getLevel() instanceof ServerLevel level && !press.isVirtual())
            ReputationProduction.crafted(level,press.getBlockPos(),null,result);
    }
}
