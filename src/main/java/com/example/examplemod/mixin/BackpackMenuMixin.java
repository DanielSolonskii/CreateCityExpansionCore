package com.example.examplemod.mixin;

import com.mojang.logging.LogUtils;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tiviacz.travelersbackpack.inventory.menu.BackpackItemMenu", remap = false)
abstract class BackpackMenuMixin {
    @Unique private static final Map<ServerPlayer, Integer> ccec$lastPackSave = new WeakHashMap<>();

    // Vanilla saves the complete inventory and Curios together. Never serialize
    // while removed() is still settling the cursor and upgrade crafting slots.
    @Inject(method = "removed", at = @At("RETURN"))
    private void ccec$saveClosedPack(Player player, CallbackInfo ci) {
        if (!(player instanceof ServerPlayer sp) || !sp.server.isSameThread() || !sp.isAlive()
                || sp.hasDisconnected() || sp.server.getPlayerList().getPlayer(sp.getUUID()) != sp) return;
        int now = sp.server.getTickCount();
        Integer last = ccec$lastPackSave.get(sp);
        if (last != null && now - last < 600) return;
        ccec$lastPackSave.put(sp, now);
        try {
            ((PlayerListSaveInvoker) sp.server.getPlayerList()).ccec$savePlayer(sp);
        } catch (RuntimeException e) {
            LogUtils.getLogger().warn("Extra backpack save failed for {}", sp.getUUID(), e);
        }
    }
}
