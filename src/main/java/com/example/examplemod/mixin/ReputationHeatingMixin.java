package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets={"rbasamoyai.createbigcannons.crafting.builtup.BuiltUpHeatingRecipe",
        "rbasamoyai.createbigcannons.crafting.casting.CannonCastingRecipe"},remap=false)
abstract class ReputationHeatingMixin {
    @ModifyExpressionValue(method="assembleInWorld",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean ccec$finished(boolean placed,Level world,BlockPos pos) {
        if (placed && world instanceof ServerLevel level)
            ReputationProduction.crafted(level,pos,null,new ItemStack(level.getBlockState(pos).getBlock()));
        return placed;
    }
}
