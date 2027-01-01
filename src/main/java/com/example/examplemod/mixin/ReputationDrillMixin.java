package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets="rbasamoyai.createbigcannons.crafting.boring.AbstractCannonDrillBlockEntity",remap=false)
abstract class ReputationDrillMixin {
    // At the single write committing a bored part to the bearing's contraption.
    @ModifyArg(method="tryFinishingBoring",index=1,at=@At(value="INVOKE",
            target="Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),require=0)
    private Object ccec$bored(Object result) {
        var drill=(BlockEntity)(Object)this;
        if (result instanceof StructureTemplate.StructureBlockInfo info && drill.getLevel() instanceof ServerLevel level)
            ReputationProduction.crafted(level,drill.getBlockPos(),null,new ItemStack(info.state().getBlock()));
        return result;
    }
}
