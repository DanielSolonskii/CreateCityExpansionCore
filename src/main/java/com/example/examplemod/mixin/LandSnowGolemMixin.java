package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEnvironmentEvents;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SnowGolem.class)
abstract class LandSnowGolemMixin {
    // The four snow positions can straddle a claim boundary. Reject a foreign target
    // before vanilla places the layer or broadcasts its block placement game event.
    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;canSurvive(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean ccec$localSnow(BlockState state, LevelReader world, BlockPos pos, Operation<Boolean> original) {
        return original.call(state, world, pos)
                && LandEnvironmentEvents.canAffectLand((SnowGolem) (Object) this, pos);
    }
}
