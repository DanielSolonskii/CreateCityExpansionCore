package com.example.examplemod.electrical.bridge;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.Minecraft;

final class TfmgTerminalDisplay {
    static void render(DcBridgeEntity entity, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        if (!(entity instanceof TfmgBridgePort port) || !port.isTfmgSection()) return;
        var endpoint=port.terminal();var origin=endpoint.getCablePosition();var pos=port.getBlockPos();
        var renderer = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(endpoint);
        if (renderer == null) return;
        pose.pushPose();
        try {
            pose.translate(origin.x()-pos.getX(),origin.y()-pos.getY(),origin.z()-pos.getZ());
            renderer.render(endpoint, partialTick, pose, buffers, light, overlay);
        } finally {
            pose.popPose();
        }
    }
}
