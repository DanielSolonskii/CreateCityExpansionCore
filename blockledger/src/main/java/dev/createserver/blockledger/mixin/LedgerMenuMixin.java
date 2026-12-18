package dev.createserver.blockledger.mixin;

import dev.createserver.blockledger.LedgerContainers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
abstract class LedgerMenuMixin implements LedgerContainers.Tracked {
    @Unique
    private LedgerContainers blockledger$tracker;

    @Override
    public void blockledger$track(LedgerContainers tracker) {
        blockledger$tracker = tracker;
    }

    @Inject(method = "clicked", at = @At("HEAD"))
    private void blockledger$before(int slot, int button, ClickType type, Player player, CallbackInfo ci) {
        if (blockledger$tracker != null) blockledger$tracker.beforeClick(player);
    }

    @Inject(method = "clicked", at = @At("RETURN"))
    private void blockledger$after(int slot, int button, ClickType type, Player player, CallbackInfo ci) {
        if (blockledger$tracker != null) blockledger$tracker.afterClick(player);
    }
}
