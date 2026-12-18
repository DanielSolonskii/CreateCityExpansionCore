package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.api.contraption.dispenser.MountedDispenseBehavior;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.contraptions.actors.harvester.HarvesterMovementBehaviour;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.behaviour.dispenser.DropperMovementBehaviour;
import com.simibubi.create.content.kinetics.base.BlockBreakingMovementBehaviour;
import com.simibubi.create.content.kinetics.deployer.DeployerMovementBehaviour;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContraptionEntity.class)
public abstract class ContraptionEntityGuardMixin {
    @Shadow protected abstract StructureTransform makeStructureTransform();

    @WrapMethod(method = "tickActors")
    private void ccec$boundActors(Operation<Void> original) {
        var entity = (AbstractContraptionEntity) (Object) this;
        try (var ignored = CreateAction.machine(entity.level(), CreateAction.origin(entity.level(), entity.getContraption()))) {
            original.call();
        }
    }

    @Inject(method = "isActorActive", at = @At("HEAD"), cancellable = true)
    private void ccec$guardActor(MovementContext context, MovementBehaviour actor, CallbackInfoReturnable<Boolean> cir) {
        // Leave transport controls, seats and storage interfaces operational in transit.
        if (context.position == null || !(actor instanceof BlockBreakingMovementBehaviour
                || actor instanceof DeployerMovementBehaviour || actor instanceof HarvesterMovementBehaviour
                || actor instanceof DropperMovementBehaviour)) return;
        var target = BlockPos.containing(context.position);
        if (!CreateAction.permits(context.world, target)
                || actor instanceof DropperMovementBehaviour && !CreateAction.permits(context.world,
                target.relative(MountedDispenseBehavior.getClosestFacingDirection(MountedDispenseBehavior.getDispenserNormal(context))))) {
            if (context.stall) actor.cancelStall(context);
            cir.setReturnValue(false);
        }
    }

    @WrapMethod(method = "disassemble")
    private void ccec$verifyBeforeStopping(Operation<Void> original) {
        var entity = (AbstractContraptionEntity) (Object) this;
        var body = entity.getContraption();
        if (!(entity.level() instanceof ServerLevel level) || body == null || !entity.isAlive()) {
            original.call();
            return;
        }
        // Stations validate the requesting player and all carriages before splitting the train.
        try (var ignored = body instanceof CarriageContraption && CreateAction.active()
                ? null : CreateAction.machine(level, CreateAction.origin(level, body))) {
            if (!CreateAction.fits(level, body, makeStructureTransform())) {
                // A rotating arm may overhang another plot. Return it to its unrotated
                // position when safe instead of discarding it or partially placing blocks.
                if (!(entity instanceof ControlledContraptionEntity controlled)) return;
                float angle = controlled.getAngle(1);
                controlled.setAngle(0);
                if (!CreateAction.fits(level, body, makeStructureTransform())) {
                    controlled.setAngle(angle);
                    return;
                }
            }
            original.call();
        }
    }
}
