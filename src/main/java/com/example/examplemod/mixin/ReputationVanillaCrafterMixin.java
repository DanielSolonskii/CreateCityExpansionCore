package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(CrafterBlock.class)
abstract class ReputationVanillaCrafterMixin {
    // The second call dispenses remaining ingredients, not another batch of products.
    @ModifyArg(method="dispenseFrom",index=3,at=@At(value="INVOKE",ordinal=0,
            target="Lnet/minecraft/world/level/block/CrafterBlock;dispenseItem(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/CrafterBlockEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/item/crafting/RecipeHolder;)V"))
    private ItemStack ccec$recordBatch(ServerLevel level,BlockPos pos,CrafterBlockEntity crafter,ItemStack result,
                                       BlockState state,RecipeHolder<?> recipe) {
        for (var input:crafter.getItems()) if (input.is(result.getItem())) return result;
        ReputationProduction.crafted(level,pos,null,result);
        return result;
    }
}
