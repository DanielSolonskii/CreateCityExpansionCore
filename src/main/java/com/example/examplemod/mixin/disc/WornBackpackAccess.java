package com.example.examplemod.mixin.disc;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "com.tiviacz.travelersbackpack.capability.AttachmentUtils", remap = false)
public interface WornBackpackAccess {
    @Invoker("getWearingBackpack")
    static ItemStack ccec$worn(Player player) { throw new AssertionError(); }
}
