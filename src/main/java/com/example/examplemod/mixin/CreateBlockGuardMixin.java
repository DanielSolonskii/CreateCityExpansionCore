package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEditScope;
import com.simibubi.create.foundation.utility.BlockHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(BlockHelper.class)
public abstract class CreateBlockGuardMixin {
    // Drop callbacks and XP run before setBlock, including every extra log cut by a saw.
    @Inject(method = "destroyBlockAs", at = @At("HEAD"), cancellable = true)
    private static void ccec$beforeDrops(Level level, BlockPos pos, Player player, ItemStack tool,
                                          float chance, Consumer<ItemStack> drops, CallbackInfo ci) {
        if (level instanceof ServerLevel server && !LandEditScope.permits(server, pos)) ci.cancel();
    }

    // A failed setBlock alone would still allow NBT to merge into the existing inventory.
    @Inject(method = "placeSchematicBlock", at = @At("HEAD"), cancellable = true)
    private static void ccec$beforeMerge(Level level, BlockState state, BlockPos pos, ItemStack stack,
                                          CompoundTag data, CallbackInfo ci) {
        if (level instanceof ServerLevel server && !LandEditScope.permits(server, pos)) ci.cancel();
    }
}
