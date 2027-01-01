package com.example.examplemod.mixin;

import com.example.examplemod.city.ReputationProduction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets={
        "rbasamoyai.createbigcannons.crafting.incomplete.IncompleteAutocannonBlock",
        "rbasamoyai.createbigcannons.crafting.incomplete.IncompleteScrewBreechBlock",
        "rbasamoyai.createbigcannons.crafting.incomplete.IncompleteSlidingBreechBlock"
},remap=false)
abstract class ReputationCannonMixin {
    @Inject(method="useItemOn",at=@At("RETURN"))
    private void ccec$finish(ItemStack held,BlockState before,Level world,BlockPos pos,Player player,
                             InteractionHand hand,BlockHitResult hit,CallbackInfoReturnable<ItemInteractionResult> ci) {
        if (!(world instanceof ServerLevel level) || !(player instanceof ServerPlayer actor)) return;
        var result=level.getBlockState(pos);
        if (!result.is(before.getBlock()) && !result.isAir())
            ReputationProduction.crafted(level,pos,actor instanceof FakePlayer?null:actor,new ItemStack(result.getBlock()));
    }
}
