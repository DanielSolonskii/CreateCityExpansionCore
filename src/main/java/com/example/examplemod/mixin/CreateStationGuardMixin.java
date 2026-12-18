package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.UUID;

@Mixin(StationBlockEntity.class)
public abstract class CreateStationGuardMixin {
    @WrapMethod(method = "assemble")
    private void ccec$bindBuilder(UUID player, Operation<Void> original) {
        var station = (StationBlockEntity) (Object) this;
        try (var ignored = CreateAction.operator(station.getLevel(), player)) {
            if (CreateAction.permits(station.getLevel(), station.getBlockPos())) original.call(player);
        }
    }

    @WrapOperation(method = "tryDisassembleTrain", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/trains/entity/Train;disassemble(Lnet/minecraft/core/Direction;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean ccec$checkWholeTrain(Train train, Direction direction, BlockPos start, Operation<Boolean> original,
                                         ServerPlayer sender) {
        var level = ((StationBlockEntity) (Object) this).getLevel();
        try (var ignored = CreateAction.operator(level, sender == null ? null : sender.getUUID())) {
            // Mirror Train.disassemble's layout before it hands back storage or moves the first carriage.
            boolean reverse = train.currentlyBackwards;
            int offset = 1;
            for (int i = 0; i < train.carriages.size(); i++) {
                var car = train.carriages.get(reverse ? train.carriages.size() - i - 1 : i);
                var entity = car.anyAvailableEntity();
                if (entity == null || entity.level() != level || entity.getContraption() == null) return false;
                var pos = start.relative(direction, offset + (reverse ? car.bogeySpacing : 0))
                        .below(car.leadingBogey().isUpsideDown() ? 2 : 0);
                var transform = new StructureTransform(pos, 0, entity.getInitialYaw() - entity.yaw, 0);
                if (!CreateAction.fits(level, entity.getContraption(), transform)) return false;
                offset += car.bogeySpacing;
                if (i < train.carriageSpacing.size())
                    offset += train.carriageSpacing.get(reverse ? train.carriageSpacing.size() - i - 1 : i);
            }
            return original.call(train, direction, start);
        }
    }
}
