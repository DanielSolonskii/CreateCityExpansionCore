package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.example.examplemod.territory.LandEditScope;
import com.example.examplemod.territory.LandGuard;
import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.TranslatingContraption;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = {
        "rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption",
        "rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption",
        "rbasamoyai.createbigcannons.base.PoleContraption"
}, remap = false)
public abstract class CreateCannonAssemblyMixin {
    @Inject(method = "assemble", at = @At("HEAD"))
    private void ccec$bindSource(Level level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        ((CreateAction.Anchored) this).ccec$controller(level, pos);
    }

    // Mounted guns collect their barrels directly, bypassing Create's structure search.
    @Inject(method = "assemble", at = @At("RETURN"))
    private void ccec$verifyBarrel(Level level, BlockPos pos, CallbackInfoReturnable<Boolean> cir)
            throws AssemblyException {
        var body = (Contraption) (Object) this;
        if (!(level instanceof ServerLevel server) || body instanceof TranslatingContraption || !cir.getReturnValueZ()) return;
        for (var block : body.getBlocks().values()) {
            var target = body.anchor.offset(block.pos());
            if (!LandGuard.sameDomain(level, pos, target) || !LandEditScope.permits(server, target))
                throw new AssemblyException(Component.literal("Орудие пересекает границу привата."));
        }
    }
}
