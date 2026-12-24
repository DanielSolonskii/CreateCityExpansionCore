package com.example.examplemod.mixin;

import com.example.examplemod.cargo.center.PublicFleetRegistry;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TrainRelocator;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.track.BezierTrackPointLocation;
import java.util.List;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=TrainRelocator.class, remap=false)
abstract class TrainRelocatorMixin {
    // The projected wheel positions only exist after Create's collision check. Nothing has moved yet.
    @Inject(method="relocate", at=@At(value="INVOKE",
            target="Lcom/simibubi/create/content/trains/entity/Train;leaveStation()V"), cancellable=true)
    private static void ccec$checkRepair(Train train, Level level, BlockPos pos, BezierTrackPointLocation curve,
            boolean direction, Vec3 look, boolean simulate, CallbackInfoReturnable<Boolean> result,
            @Local TrackGraph graph, @Local(ordinal=0) List<Pair<Couple<TrackNode>,Double>> wheels) {
        if (!simulate && train.derailed && level instanceof ServerLevel serverLevel
                && !PublicFleetRegistry.get(serverLevel.getServer()).canRerail(serverLevel.getServer(),train.id,graph,wheels))
            result.setReturnValue(false);
    }
}
