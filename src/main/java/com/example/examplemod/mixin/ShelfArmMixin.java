package com.example.examplemod.mixin;

import com.example.examplemod.belt.ShelfSegment;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(targets="com.simibubi.create.content.kinetics.mechanicalArm.AllArmInteractionPointTypes$BeltType",remap=false)
public class ShelfArmMixin {
    @Inject(method="canCreatePoint",at=@At("HEAD"),cancellable=true)
    private void ccec$target(Level world,BlockPos pos,BlockState state,CallbackInfoReturnable<Boolean> result){
        if(state.getBlock() instanceof com.simibubi.create.content.kinetics.belt.BeltBlock && world.getBlockEntity(pos) instanceof BeltBlockEntity belt && ShelfSegment.vertical(belt)!=null)
            result.setReturnValue(true);
    }
}
