package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChestBlock.class)
abstract class LandChestMixin {
    @Inject(method = "candidatePartnerFacing", at = @At("HEAD"), cancellable = true)
    private void ccec$separateChest(BlockPlaceContext context, Direction direction, CallbackInfoReturnable<Direction> result) {
        var pos = context.getClickedPos();
        if (!LandGuard.sameDomain(context.getLevel(), pos, pos.relative(direction))) result.setReturnValue(null);
    }

    // A land purchase can divide a pre-existing double chest. Resolve only the requested
    // half for both menus and automation, without modifying either saved block or inventory.
    @ModifyVariable(method = "combine", at = @At("HEAD"), argsOnly = true)
    private BlockState ccec$separateExistingChest(BlockState state, @Local(argsOnly = true) Level level,
                                                  @Local(argsOnly = true) BlockPos pos) {
        if (state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                && !LandGuard.sameDomain(level, pos, pos.relative(ChestBlock.getConnectedDirection(state)))) {
            return state.setValue(ChestBlock.TYPE, ChestType.SINGLE);
        }
        return state;
    }
}
