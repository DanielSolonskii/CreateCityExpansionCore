package com.example.examplemod.mixin;

import com.example.examplemod.block.TransportProtection;
import com.example.examplemod.cargo.CargoTrainRegistry;
import com.example.examplemod.cargo.center.CargoCharters;
import com.example.examplemod.cargo.center.CargoOwners;
import com.example.examplemod.cargo.center.PublicFleetRegistry;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import com.simibubi.create.content.trains.RailwaySavedData;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TrainRelocationPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * Create uses the same packet for moving a healthy train and rerailing a wreck.
 * Keep the normal range, carriage, track and collision checks inside Create.
 */
@Mixin(TrainRelocationPacket.class)
public abstract class TrainRelocationPacketMixin {

    @Shadow
    @Final
    private UUID trainId;

    @Inject(method = "handle(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"), cancellable = true)
    private void ccec$enforceTransportProtection(ServerPlayer player, CallbackInfo ci) {
        if (player == null) {
            return;
        }
        Train train = RailwaySavedData.load(player.server).getTrains().get(trainId);
        if (train == null) {
            return;
        }
        if (PublicFleetRegistry.get(player.server).hasJob(train.id)
                || CargoCharters.get(player.server).locks(player.server, "train", train.id)) {
            if (!train.derailed || train.invalid) {
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable("ccec.center.error.active_shipment"), true);
                ci.cancel();
                return;
            }
            var registration = CargoTrainRegistry.find(player.server, train.id).orElse(null);
            if (player.isSpectator() || !(player.getMainHandItem().getItem() instanceof WrenchItem) || registration == null
                    || !CargoOwners.get(player.server).owner("train/" + train.id, registration.ownerId())
                            .manages(player.server, player.getUUID())) {
                TransportProtection.deny(player);
                ci.cancel();
                return;
            }
        }
        if (TransportProtection.canModifyTrain(player, train)) {
            return;
        }
        TransportProtection.deny(player);
        ci.cancel();
    }

    @Inject(method = "handle(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("RETURN"))
    private void ccec$repairFailed(ServerPlayer player, CallbackInfo ci) {
        if (player == null) return;
        var train = RailwaySavedData.load(player.server).getTrains().get(trainId);
        if (train != null && train.derailed && PublicFleetRegistry.get(player.server).hasJob(trainId))
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("ccec.center.error.train_derailed"), true);
    }
}
