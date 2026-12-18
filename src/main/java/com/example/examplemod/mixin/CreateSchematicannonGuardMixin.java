package com.example.examplemod.mixin;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.territory.CreateAction;
import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.belt.BeltBlock;
import com.simibubi.create.content.kinetics.belt.BeltPart;
import com.simibubi.create.content.schematics.cannon.LaunchedItem;
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SchematicannonBlockEntity.class)
public abstract class CreateSchematicannonGuardMixin {
    @WrapOperation(method = "findInventories", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;isLoaded(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean ccec$guardSupply(Level level, BlockPos pos, Operation<Boolean> original) {
        var source = ((SchematicannonBlockEntity) (Object) this).getBlockPos();
        return LandGuard.canTransfer(level, source, pos) && original.call(level, pos);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void ccec$refreshBorderSupplies(CallbackInfo ci) {
        var cannon = (SchematicannonBlockEntity) (Object) this;
        if (!(cannon.getLevel() instanceof ServerLevel)
                || !cannon.hasCreativeCrate && cannon.attachedInventories.isEmpty()) return;
        // Create caches anonymous handlers for 100 ticks, even when drawing fuel while
        // idle. Re-resolve on the border before extraction, including double chests.
        var pos = cannon.getBlockPos();
        int x = Math.floorMod(pos.getX(), CityPlot.PLOT_SIZE);
        int z = Math.floorMod(pos.getZ(), CityPlot.PLOT_SIZE);
        if (x < 2 || z < 2 || x >= CityPlot.PLOT_SIZE - 2 || z >= CityPlot.PLOT_SIZE - 2)
            cannon.findInventories();
    }

    @Inject(method = "shouldPlace", at = @At("HEAD"), cancellable = true)
    private void ccec$beforeConsumption(BlockPos pos, BlockState state, BlockEntity be, BlockState old,
                                        BlockState other, boolean solid, CallbackInfoReturnable<Boolean> cir) {
        var cannon = (SchematicannonBlockEntity) (Object) this;
        var level = cannon.getLevel();
        var source = cannon.getBlockPos();
        if (!LandGuard.canTransfer(level, source, pos)
                || state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.FOOT
                && !LandGuard.canTransfer(level, source, pos.relative(state.getValue(BedBlock.FACING))))
            cir.setReturnValue(false);
    }

    // A flying item may have been saved or the parcel purchased since launch.
    @WrapOperation(method = "tickFlyingBlocks", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/schematics/cannon/LaunchedItem;update(Lnet/minecraft/world/level/Level;)Z"))
    private boolean ccec$beforeLanding(LaunchedItem item, Level level, Operation<Boolean> original) {
        if (item.ticksRemaining > 0 || level.isClientSide) return original.call(item, level);
        var cannon = (SchematicannonBlockEntity) (Object) this;
        try (var ignored = CreateAction.machine(level, cannon.getBlockPos())) {
            if (!CreateAction.permits(level, item.target)) return true;
            if (item instanceof LaunchedItem.ForBelt belt) {
                boolean forward = belt.state.getValue(BeltBlock.PART) == BeltPart.START;
                var step = BeltBlock.nextSegmentPosition(belt.state, BlockPos.ZERO, forward);
                if (step == null) return true;
                for (int i = 1; i < belt.length; i++)
                    if (!CreateAction.permits(level, item.target.offset(step.multiply(i)))) return true;
            }
            return original.call(item, level);
        }
    }
}
