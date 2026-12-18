package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.contraptions.glue.SuperGlueHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SuperGlueHandler.class)
public abstract class CreateGlueItemMixin {
    @Inject(method = "glueInOffHandAppliesOnBlockPlace", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/contraptions/glue/SuperGlueEntity;isValidFace(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"),
            cancellable = true)
    private static void ccec$offhandGlue(BlockEvent.EntityPlaceEvent event, BlockPos pos, Player player,
                                          CallbackInfo ci, @Local SuperGlueEntity glue) {
        if (player instanceof ServerPlayer server && !CreateAction.mayGlue(server, glue.getBoundingBox())) ci.cancel();
    }
}
