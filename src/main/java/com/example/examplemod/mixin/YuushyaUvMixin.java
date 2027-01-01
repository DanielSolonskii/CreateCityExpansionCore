package com.example.examplemod.mixin;

import com.simibubi.create.foundation.model.BakedModelHelper;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Create and Copycats share this cropper. Yuushya packs multiple variants into one sprite. */
@Mixin(value = BakedModelHelper.class, remap = false)
abstract class YuushyaUvMixin {
    @Inject(method = "cropAndMove", at = @At("HEAD"), cancellable = true)
    private static void ccec$crop(int[] vertices, TextureAtlasSprite sprite, AABB crop, Vec3 move,
                                  CallbackInfoReturnable<int[]> result) {
        if ("yuushya".equals(sprite.contents().name().getNamespace()))
            result.setReturnValue(com.example.examplemod.client.YuushyaQuad.crop(vertices, crop, move));
    }
}
