package com.example.examplemod.climate;

import com.example.examplemod.CreateCityExpansionCore;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;

/** Moving faces of the two recessed dials and the three lenses, in model pixels. */
final class ClimateInstruments {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            CreateCityExpansionCore.MODID, "textures/block/climate_instruments.png");

    static void render(ClimateMachine machine, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        double time = (machine.getLevel().getGameTime() % 1200 + partial) * Math.PI / 600;
        float load = machine.intensity() / 8f;
        float pressure = (float)(48 - 72 * load + 22 * Math.sin(time * 20));
        float regulator = (float)(67 - 83 * load + 29 * Math.sin(time * 12 + .8));
        pose.pushPose();
        var facing = machine.getBlockState().getValue(HorizontalDirectionalBlock.FACING);
        pose.rotateAround(Axis.YP.rotationDegrees(180 - facing.toYRot()), .5f, 0, .5f);
        pose.scale(1/16f, 1/16f, 1/16f);
        var out = buffers.getBuffer(RenderType.entityCutout(TEXTURE));
        dial(pose, out, 5.25f, 8.1f, -1.08f, 3.8f, 4, 0, pressure, light);
        dial(pose, out, 13.6f, 2.05f, -1.94f, 2.6f, 2.6f, .25f, regulator, light);

        var lamps = buffers.getBuffer(RenderType.entityTranslucentEmissive(TEXTURE));
        pose.translate(2, 5.52, -.9);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        for (int i = 0; i < 3; i++) {
            float width = 2 - .45f * i - (i == 2 ? .05f : 0);
            pose.pushPose();
            pose.translate(-width, i * .62, 0);
            face(pose, lamps, width, .29f, .5f, i / 8f, 1/8f, LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void dial(PoseStack pose, VertexConsumer out, float x, float y, float z, float w, float h,
                             float u, float angle, int light) {
        pose.pushPose();
        pose.translate(x,y,z);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        face(pose, out, w, h, u, 0, .5f, light);
        pose.translate(0,0,.012);
        pose.rotateAround(Axis.ZP.rotationDegrees(angle), w * 125.5f/256, h * 110.5f/256, 0);
        face(pose, out, w, h, u, .5f, .5f, light);
        pose.popPose();
    }

    private static void face(PoseStack pose, VertexConsumer out, float w, float h, float u, float v,
                             float uvHeight, int light) {
        vertex(pose,out,0,0,u,v+uvHeight,light);
        vertex(pose,out,w,0,u+.25f,v+uvHeight,light);
        vertex(pose,out,w,h,u+.25f,v,light);
        vertex(pose,out,0,h,u,v,light);
    }

    private static void vertex(PoseStack pose, VertexConsumer out, float x, float y, float u, float v, int light) {
        out.addVertex(pose.last(),x,y,0).setColor(-1).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose.last(),0,0,1);
    }
}
