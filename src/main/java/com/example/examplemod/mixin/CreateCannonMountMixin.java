package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.simibubi.create.content.contraptions.AssemblyException;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "rbasamoyai.createbigcannons.cannon_control.fixed_cannon_mount.FixedCannonMountBlockEntity", remap = false)
public abstract class CreateCannonMountMixin {
    // Unlike the vertical mounts, a fixed mount can start its barrel in another plot.
    @Inject(method = "assemble", at = @At("HEAD"))
    private void ccec$checkMount(CallbackInfo ci) throws AssemblyException {
        var mount = (BlockEntity) (Object) this;
        var state = mount.getBlockState();
        if (!state.hasProperty(BlockStateProperties.FACING)) return;
        var pos = mount.getBlockPos();
        if (!LandGuard.sameDomain(mount.getLevel(), pos, pos.relative(state.getValue(BlockStateProperties.FACING))))
            throw new AssemblyException(Component.literal("Орудие пересекает границу привата."));
    }
}
