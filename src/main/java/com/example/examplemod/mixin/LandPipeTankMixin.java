package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.fluids.FlowSource;
import com.simibubi.create.foundation.ICapabilityProvider;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FlowSource.FluidHandler.class, remap = false)
abstract class LandPipeTankMixin {
    @Unique private BlockFace ccec$pipeFace;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void ccec$recordPipe(BlockFace face, CallbackInfo ci) {
        ccec$pipeFace = face;
    }

    // FluidNetwork caches the provider. Re-evaluate the endpoint on every tank lookup.
    @ModifyExpressionValue(method = "manageSource", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/foundation/ICapabilityProvider;of(Ljava/util/function/Function;)Lcom/simibubi/create/foundation/ICapabilityProvider;"))
    private ICapabilityProvider<IFluidHandler> ccec$guardPipeTank(ICapabilityProvider<IFluidHandler> provider, Level level) {
        var source = ccec$pipeFace.getPos();
        var target = ccec$pipeFace.getConnectedPos();
        return () -> LandGuard.canTransfer(level, source, target) ? provider.getCapability() : null;
    }
}
