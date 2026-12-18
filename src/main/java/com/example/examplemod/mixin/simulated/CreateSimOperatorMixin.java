package com.example.examplemod.mixin.simulated;

import com.example.examplemod.territory.CreateAction;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.simulated_team.simulated.network.packets.AssemblePacket;
import foundry.veil.api.network.handler.ServerPacketContext;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(AssemblePacket.class)
public abstract class CreateSimOperatorMixin {
    @WrapMethod(method = "handle(Lfoundry/veil/api/network/handler/ServerPacketContext;)V")
    private void ccec$assemblyRequest(ServerPacketContext context, Operation<Void> original) {
        var player = context.player();
        if (player == null) return;
        try (var ignored = CreateAction.operator(player.level(), player.getUUID())) {
            if (CreateAction.permits(player.level(), ((AssemblePacket) (Object) this).pos())) original.call(context);
        }
    }
}
