package com.example.examplemod.mixin;

import com.example.examplemod.multiblock.StructureWatch;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunkSection.class)
abstract class StructureSectionMixin implements StructureWatch.Section {
    // Only watched sections allocate a token. Nothing retains a chunk across unload.
    @Unique private Object ccec$token;

    @Override public Object ccec$revision() {
        if (ccec$token == null) ccec$token = new Object();
        return ccec$token;
    }

    @Inject(method="setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", at=@At("RETURN"))
    private void ccec$changed(int x, int y, int z, BlockState state, boolean lock,
                              CallbackInfoReturnable<BlockState> result) {
        if (result.getReturnValue() != state) ccec$token = null;
    }
}
