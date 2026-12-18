package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.base.BlockBreakingKineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockBreakingKineticBlockEntity.class)
public abstract class CreateBreakerGuardMixin {
    @Shadow protected BlockPos breakingPos;

    @Inject(method = "canBreak", at = @At("HEAD"), cancellable = true)
    private void ccec$checkTarget(BlockState state, float hardness, CallbackInfoReturnable<Boolean> cir) {
        var machine = (BlockBreakingKineticBlockEntity) (Object) this;
        if (breakingPos != null && !LandGuard.canTransfer(machine.getLevel(), machine.getBlockPos(), breakingPos))
            cir.setReturnValue(false);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/base/BlockBreakingKineticBlockEntity;onBlockBroken(Lnet/minecraft/world/level/block/state/BlockState;)V"))
    private void ccec$break(BlockBreakingKineticBlockEntity machine, BlockState state, Operation<Void> original) {
        try (var ignored = CreateAction.machine(machine.getLevel(), machine.getBlockPos())) {
            if (CreateAction.permits(machine.getLevel(), breakingPos)) original.call(machine, state);
        }
    }
}
