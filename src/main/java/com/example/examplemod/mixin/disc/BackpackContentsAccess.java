package com.example.examplemod.mixin.disc;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "com.tiviacz.travelersbackpack.components.BackpackContainerContents", remap = false)
public interface BackpackContentsAccess {
    @Invoker("getItems")
    NonNullList<ItemStack> ccec$items();
}
