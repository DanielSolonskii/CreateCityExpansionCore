package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({DispenserBlock.class, CrafterBlock.class})
abstract class LandDispenserMixin {
    // Droppers inherit the dispenser tick. Stop before choosing a slot or consuming ingredients.
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void ccec$checkOutput(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        var facing = state.hasProperty(DispenserBlock.FACING) ? state.getValue(DispenserBlock.FACING)
                : state.getValue(BlockStateProperties.ORIENTATION).front();
        if (!LandGuard.canTransfer(level, pos, pos.relative(facing))) ci.cancel();
    }
}
