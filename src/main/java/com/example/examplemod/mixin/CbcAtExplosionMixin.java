package com.example.examplemod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Select only the CBC AT projectiles whose explosion constructors changed in CBC 5.11. */
@Pseudo
@Mixin(targets = {
        "com.dsvv.cbcat.cannon.autocannon.munitions.he.AutocannonHEProjectile",
        "com.dsvv.cbcat.cannon.autocannon.munitions.hei.AutocannonHEIProjectile",
        "com.dsvv.cbcat.cannon.heavy_autocannon.munitions.heat_shell.HA_HEATProjectile",
        "com.dsvv.cbcat.cannon.heavy_autocannon.munitions.hef_shell.HA_HEFProjectile",
        "com.dsvv.cbcat.cannon.heavy_autocannon.munitions.he_shell.HA_HEProjectile",
        "com.dsvv.cbcat.cannon.heavy_autocannon.munitions.smoke_shell.HA_SmokeProjectile"
}, remap = false)
public abstract class CbcAtExplosionMixin {
    // TransportMixinPlugin adapts the constructor calls before Mixin merges this class.
}
