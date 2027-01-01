package com.example.examplemod.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.drmangotea.tfmg.content.decoration.pipes.rendering.TFMGPipeAttachmentModel", remap = false)
abstract class TfmgPipeAttachmentGuardMixin {
    @Inject(method = "gatherModelData", at = @At("HEAD"), cancellable = true)
    private void ccec$skipForeignAttachments(ModelData.Builder builder, BlockAndTintGetter level,
            BlockPos pos, BlockState state, ModelData data, CallbackInfoReturnable<ModelData.Builder> cir) {
        // A terrain particle can carry a different block than the pipe supplying the behaviour here.
        var entity = level.getBlockEntity(pos);
        if (entity != null && entity.getBlockState().getBlock() != state.getBlock()) {
            cir.setReturnValue(builder);
        }
    }
}
