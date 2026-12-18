package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.contraptions.glue.SuperGlueRemovalPacket;
import com.simibubi.create.content.contraptions.glue.SuperGlueSelectionPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({SuperGlueSelectionPacket.class, SuperGlueRemovalPacket.class})
public abstract class CreateGlueGuardMixin {
    @Inject(method = "handle(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"), cancellable = true)
    private void ccec$checkGlue(ServerPlayer player, CallbackInfo ci) {
        Object packet = this;
        if (packet instanceof SuperGlueSelectionPacket selection) {
            if (!selection.to().closerThan(selection.from(), 25)
                    || !CreateAction.mayGlue(player, SuperGlueEntity.span(selection.from(), selection.to()))) ci.cancel();
        } else if (packet instanceof SuperGlueRemovalPacket removal
                && player.level().getEntity(removal.entityId()) instanceof SuperGlueEntity glue
                && !CreateAction.mayGlue(player, glue.getBoundingBox())) ci.cancel();
    }
}
