package com.example.examplemod.mixin;

import com.example.examplemod.sawmill.DomeLampSupply;
import com.george_vi.electroenergetics.content.bulb.BulbDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value = BulbDevice.class, remap = false)
abstract class SawmillBulbMixin implements DomeLampSupply {
    @Unique private long ccec$poweredUntil = Long.MIN_VALUE;

    public void ccec$supplyUntil(long tick) {
        ccec$poweredUntil = tick;
    }

    @Unique private boolean ccec$domePowered() {
        return ((BulbDevice)(Object)this).level.getGameTime() <= ccec$poweredUntil;
    }

    // Override only the two visual readings. Circuit resistance, heat and wired lamps still use actual voltage.
    @ModifyArg(method = "postTick", at = @At(value = "INVOKE", target =
            "Lcom/george_vi/electroenergetics/content/bulb/BulbDevice;getLightLevel(D)I"), index = 0)
    private double ccec$worldLight(double voltage) {
        return ccec$domePowered() ? Math.max(500, voltage) : voltage;
    }

    @ModifyArg(method = "postTick", at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(DD)D", ordinal = 0), index = 1)
    private double ccec$filamentLight(double fraction) {
        return ccec$domePowered() ? Math.max(1, fraction) : fraction;
    }
}
