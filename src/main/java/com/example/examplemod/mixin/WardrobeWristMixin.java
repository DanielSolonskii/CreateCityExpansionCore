package com.example.examplemod.mixin;

import com.example.examplemod.client.wardrobe.WardrobeClient;
import com.example.examplemod.personnel.PlayerGlassesLayer;
import com.example.examplemod.wardrobe.WardrobeItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
public abstract class WardrobeWristMixin {
    @Inject(method = "renderHand", at = @At("RETURN"))
    private void ccec$watch(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                            ModelPart arm, ModelPart sleeve, CallbackInfo callback) {
        var renderer = (PlayerRenderer)(Object)this;
        if (arm == renderer.getModel().rightArm && !player.isInvisible() && !player.isSpectator()
                && WardrobeClient.shows(player,WardrobeItem.WATCH)) {
            PlayerGlassesLayer.drawAccessory(WardrobeItem.WATCH,arm,pose,buffers,light);
        }
    }
}
