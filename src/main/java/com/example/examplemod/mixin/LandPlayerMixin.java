package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEditScope;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ServerPlayerGameMode.class)
abstract class LandPlayerMixin {
    @Shadow @Final protected ServerPlayer player;

    // Also cover tool callbacks and secondary removals outside of the original BreakEvent.
    @WrapMethod(method = "destroyBlock")
    private boolean ccec$mine(BlockPos pos, Operation<Boolean> original) {
        try (var ignored = LandEditScope.tool(player)) {
            return original.call(pos);
        }
    }
}
