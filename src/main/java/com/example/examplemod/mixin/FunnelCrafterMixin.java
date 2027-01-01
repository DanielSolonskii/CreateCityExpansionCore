package com.example.examplemod.mixin;

import com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlock;
import com.simibubi.create.content.logistics.funnel.BrassFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FunnelItem.class, remap = false)
abstract class FunnelCrafterMixin {
    // The mine gateway uses a brass funnel as an ingredient. Leave the slot click to the crafter,
    // preserving any interaction denials already set by protection handlers.
    @Inject(method = "funnelItemAlwaysPlacesWhenUsed", at = @At("HEAD"), cancellable = true)
    private static void ccec$allowCrafterInput(PlayerInteractEvent.RightClickBlock event, CallbackInfo ci) {
        if (!(event.getItemStack().getItem() instanceof BlockItem item)
                || !(item.getBlock() instanceof BrassFunnelBlock)
                || event.getEntity().isSecondaryUseActive()) return;

        var state = event.getLevel().getBlockState(event.getPos());
        if (state.getBlock() instanceof MechanicalCrafterBlock
                && event.getHitVec().getDirection() == state.getValue(BlockStateProperties.HORIZONTAL_FACING)) {
            ci.cancel();
        }
    }
}
