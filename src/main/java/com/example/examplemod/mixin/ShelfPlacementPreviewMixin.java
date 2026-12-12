package com.example.examplemod.mixin;

import com.example.examplemod.belt.ShelfConnector;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorHandler;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value=BeltConnectorHandler.class,remap=false)
public class ShelfPlacementPreviewMixin {
    @ModifyArg(method="tick",at=@At(value="INVOKE",target="Lcom/tterrag/registrate/util/entry/ItemEntry;isIn(Lnet/minecraft/world/item/ItemStack;)Z"),index=0)
    private static ItemStack ccec$showShaftGuide(ItemStack actual){
        return actual.getItem() instanceof ShelfConnector ? BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:belt_connector")).getDefaultInstance() : actual;
    }
}
