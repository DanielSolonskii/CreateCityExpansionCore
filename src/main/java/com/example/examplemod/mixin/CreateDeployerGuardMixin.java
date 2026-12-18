package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.kinetics.deployer.DeployerBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(DeployerBlockEntity.class)
public abstract class CreateDeployerGuardMixin {
    @WrapMethod(method = "activate")
    private void ccec$boundHand(Operation<Void> original) {
        var hand = (DeployerBlockEntity) (Object) this;
        var source = hand.getBlockPos();
        var target = source.relative(hand.getBlockState().getValue(BlockStateProperties.FACING), 2);
        try (var ignored = CreateAction.machine(hand.getLevel(), source)) {
            if (CreateAction.permits(hand.getLevel(), target)) original.call();
        }
    }
}
