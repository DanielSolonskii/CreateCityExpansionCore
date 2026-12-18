package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.schematics.packet.SchematicPlacePacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(SchematicPlacePacket.class)
public abstract class CreateSchematicPacketMixin {
    @WrapMethod(method = "handle(Lnet/minecraft/server/level/ServerPlayer;)V")
    private void ccec$boundPrinting(ServerPlayer player, Operation<Void> original) {
        if (player == null) return;
        try (var ignored = CreateAction.operator(player.level(), player.getUUID())) {
            original.call(player);
        }
    }
}
