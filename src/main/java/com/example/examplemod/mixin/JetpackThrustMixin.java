package com.example.examplemod.mixin;

import com.example.examplemod.event.JetpackThrust;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.furtitwo.createstuffadditions.item.armor.JetpackItem", remap = false)
abstract class JetpackThrustMixin {
    // Both chest and Curios packs enter this branch only during powered flight.
    @Inject(method = "tickWorn", at = @At(value = "INVOKE",
            target = "Lnet/furtitwo/createstuffadditions/network/CreateSaModVariables$MapVariables;get(Lnet/minecraft/world/level/LevelAccessor;)Lnet/furtitwo/createstuffadditions/network/CreateSaModVariables$MapVariables;"))
    private void ccec$boost(ItemStack stack, Level level, Player player, CallbackInfo ci) {
        JetpackThrust.record(player);
    }
}
