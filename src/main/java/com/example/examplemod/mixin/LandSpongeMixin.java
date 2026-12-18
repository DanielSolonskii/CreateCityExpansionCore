package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SpongeBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.Predicate;

@Mixin(SpongeBlock.class)
abstract class LandSpongeMixin {
    @ModifyArg(method = "removeWaterBreadthFirstSearch", index = 4, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;breadthFirstTraversal(Lnet/minecraft/core/BlockPos;IILjava/util/function/BiConsumer;Ljava/util/function/Predicate;)I"))
    private Predicate<BlockPos> ccec$limitAbsorption(Predicate<BlockPos> absorb,
                                                      @Local(argsOnly = true) Level level,
                                                      @Local(argsOnly = true) BlockPos sponge) {
        return target -> LandGuard.canTransfer(level, sponge, target) && absorb.test(target);
    }
}
