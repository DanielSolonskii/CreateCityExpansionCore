package com.example.examplemod.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** CBC AT 0.1.4c rockets and heavy autocannon rounds link to the old integer overload. */
@Pseudo
@Mixin(targets = "rbasamoyai.createbigcannons.base.PartialBlockDamageManager", remap = false)
public abstract class CbcBlockDamageMixin {
    @Shadow
    public abstract boolean damageBlock(BlockPos pos, float damage, BlockState state, Level level);

    public boolean damageBlock(BlockPos pos, int damage, BlockState state, Level level) {
        return damageBlock(pos, (float) damage, state, level);
    }
}
