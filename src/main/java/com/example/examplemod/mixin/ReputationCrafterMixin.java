package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value=MechanicalCrafterBlockEntity.class,remap=false)
abstract class ReputationCrafterMixin {
    // Only the completed recipe in tick(), never the grid inputs or repeated ejection attempts.
    @ModifyArg(method="tick",at=@At(value="INVOKE",target="Lcom/simibubi/create/content/kinetics/crafter/RecipeGridHandler$GroupedItems;<init>(Lnet/minecraft/world/item/ItemStack;)V"),index=0,require=0)
    private ItemStack ccec$recordProduction(ItemStack output) {
        var crafter=(MechanicalCrafterBlockEntity)(Object)this;
        if (crafter.getLevel() instanceof ServerLevel level && !crafter.isVirtual())
            ReputationProduction.crafted(level,crafter.getBlockPos(),null,output);
        return output;
    }
}
