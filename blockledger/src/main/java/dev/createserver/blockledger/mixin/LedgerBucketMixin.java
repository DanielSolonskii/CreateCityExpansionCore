package dev.createserver.blockledger.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.createserver.blockledger.LedgerEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BucketItem.class)
abstract class LedgerBucketMixin {
    @WrapOperation(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/BucketPickup;pickupBlock(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack blockledger$fill(BucketPickup pickup, Player player, LevelAccessor world, BlockPos pos,
                                       BlockState state, Operation<ItemStack> original) {
        ItemStack result = original.call(pickup, player, world, pos, state);
        if (!result.isEmpty()) LedgerEvents.recordBucket(player, world, pos, state, false);
        return result;
    }

    @WrapOperation(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/BucketItem;emptyContents(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean blockledger$empty(BucketItem bucket, Player player, Level level, BlockPos pos,
                                      BlockHitResult hit, ItemStack stack, Operation<Boolean> original) {
        BlockState before = level instanceof ServerLevel server && server.isLoaded(pos) ? level.getBlockState(pos) : null;
        boolean placed = original.call(bucket, player, level, pos, hit, stack);
        if (placed && before != null) LedgerEvents.recordBucket(player, level, pos, before, true);
        return placed;
    }
}
