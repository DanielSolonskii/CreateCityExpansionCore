package com.example.examplemod.mixin;

import com.example.examplemod.block.SimulatedCompat;
import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Buckets bypass NeoForge's block snapshots. Check before pickup, waterlogging or releasing a mob. */
@Mixin(BucketItem.class)
abstract class LandBucketMixin {
    @WrapOperation(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;mayInteract(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean ccec$bucketHit(Level level, Player player, BlockPos pos, Operation<Boolean> original) {
        return original.call(level, player, pos) && (!(level instanceof ServerLevel server)
                || player instanceof ServerPlayer actor && ccec$mayUseBucket(server, actor, pos));
    }

    @Inject(method = "emptyContents(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"), cancellable = true)
    private void ccec$bucketTarget(Player player, Level level, BlockPos pos, BlockHitResult hit, ItemStack stack,
                                   CallbackInfoReturnable<Boolean> ci) {
        if (level instanceof ServerLevel server && player instanceof ServerPlayer actor
                && (!ccec$mayUseBucket(server, actor, pos)
                || hit != null && !hit.getBlockPos().equals(pos)
                && !ccec$mayUseBucket(server, actor, hit.getBlockPos()))) ci.setReturnValue(false);
    }

    private static boolean ccec$mayUseBucket(ServerLevel level, ServerPlayer player, BlockPos pos) {
        return LandGuard.canEdit(level, player, pos) && SimulatedCompat.canModifySubLevelBlock(player, level, pos);
    }
}
