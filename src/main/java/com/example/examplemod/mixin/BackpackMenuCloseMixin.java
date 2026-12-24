package com.example.examplemod.mixin;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tiviacz.travelersbackpack.inventory.menu.BackpackBlockEntityMenu", remap = false)
abstract class BackpackMenuCloseMixin {
    @Shadow @Final private ContainerLevelAccess access;

    @Inject(method = "removed", at = @At("RETURN"))
    private void ccec$markBackpackDirty(Player player, CallbackInfo ci) {
        if (!(player instanceof ServerPlayer)) return;
        access.execute((level, pos) -> {
            if (!(level instanceof ServerLevel) || !level.hasChunkAt(pos)) return;
            var block = level.getBlockEntity(pos);
            if (block != null && !block.isRemoved() && BuiltInRegistries.BLOCK
                    .getKey(block.getBlockState().getBlock()).getNamespace().equals("travelersbackpack"))
                block.setChanged();
        });
    }
}
