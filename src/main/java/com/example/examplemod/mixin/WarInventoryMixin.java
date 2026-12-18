package com.example.examplemod.mixin;

import com.example.examplemod.city.WarInventory;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Scope the item branch to the dying player. The XP rule, other drops and game rules are untouched. */
@Mixin(Player.class)
abstract class WarInventoryMixin {
    @ModifyExpressionValue(method="dropEquipment",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/GameRules;getBoolean(Lnet/minecraft/world/level/GameRules$Key;)Z"),require=1)
    private boolean ccec$keepWarGear(boolean original) {
        return (Object)this instanceof ServerPlayer player ? WarInventory.keep(player,original) : original;
    }
}
