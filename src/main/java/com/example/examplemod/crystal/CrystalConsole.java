package com.example.examplemod.crystal;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;

final class CrystalConsole implements BlockEntityRenderer<CrystalMachine> {
    private static RenderType texture(String name) {
        return RenderType.entityCutoutNoCull(ResourceLocation.fromNamespaceAndPath(Crystallizer.ID,
                "textures/block/crystallizer/" + name + ".png"));
    }

    private static final RenderType[] DIALS = CrystalMineral.ALL.stream()
            .map(m -> texture("dial_" + m.key)).toArray(RenderType[]::new);
    private static final RenderType START = texture("start"), REPEAT = texture("repeat"),
            EDGE = texture("steel"), GREEN = texture("mint"), GOLD = texture("amber"), PURPLE = texture("violet");
    private static final int LIT = LightTexture.FULL_BRIGHT;

    @Override
    public AABB getRenderBoundingBox(CrystalMachine machine) {
        return new AABB(machine.getBlockPos()).inflate(.16);
    }

    @Override
    public void render(CrystalMachine machine, float partial, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        var meter = machine.telemetry();
        var state = meter.state();
        float fill = (float)meter.production().progress();
        long tick = machine.getLevel().getGameTime();
        float pulse = (float)Math.sin((tick % 40 + partial) * Math.PI / 20);
        pose.pushPose();
        pose.translate(.5, 0, .5);
        var facing = machine.getBlockState().getValue(Crystallizer.Controller.FACING);
        light = net.minecraft.client.renderer.LevelRenderer.getLightColor(machine.getLevel(), machine.getBlockPos().relative(facing));
        pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
        pose.scale(1/16f, 1/16f, 1/16f);
        pose.translate(-8, 0, 8);
        key(pose, buffers, START, 2.41f, tick - machine.pressedAt[0] + partial, light);
        key(pose, buffers, REPEAT, 8.61f, tick - machine.pressedAt[1] + partial, light);

        // Fill the engraved crystal from its point up, leaving room below for the exact percentage.
        var screen = buffers.getBuffer(DIALS[CrystalMineral.from(meter.product()).ordinal()]);
        float split = 1 - fill;
        if (split > 0) face(pose, screen, 4.12f, 9.25f, 7.76f, 4.25f, 1.51f, 0, split, 0x8c8c9a, LIT);
        if (split < 1) face(pose, screen, 4.12f, 9.25f, 7.76f, 4.25f, 1.51f, split, 1, 0xffffff, LIT);
        var font = Minecraft.getInstance().font;
        String label = (int)(100 * fill) + "%";
        pose.pushPose();
        pose.translate(8, 9.17, 1.53);
        pose.scale(.135f, -.135f, .135f);
        font.drawInBatch(label, -font.width(label) / 2f, 0, 0xffe8ceff, false, pose.last().pose(), buffers,
                Font.DisplayMode.NORMAL, 0, LIT);
        pose.popPose();

        boolean running = state.equals("RUNNING");
        boolean waiting = state.equals("NO_WATER") || state.equals("MISSING_MATERIALS") || state.equals("OUTPUT_BLOCKED");
        boolean fault = state.equals("NO_POWER") || state.equals("OVERLOAD") || state.equals("RESEARCH_REQUIRED") || state.equals("TIER_REQUIRED")
                || !meter.assembled();
        lamp(pose, buffers, 2.61f, 0, GREEN, running, 0xffffff, running ? .78f + .21f * pulse : 1);
        lamp(pose, buffers, 2.61f, 1, GOLD, state.equals("PAUSED"), 0xffffff, 1);
        lamp(pose, buffers, 2.61f, 2, PURPLE, meter.production().continuous(), 0xffffff, 1);
        lamp(pose, buffers, 12.34f, 0, GREEN, meter.assembled(), 0xffffff, 1);
        lamp(pose, buffers, 12.34f, 1, GOLD, waiting, 0xffffff, 1);
        lamp(pose, buffers, 12.34f, 2, GOLD, fault, 0xff3838, 1);
        pose.popPose();
    }

    private static void lamp(PoseStack pose, MultiBufferSource buffers, float x, int row, RenderType lens,
                             boolean on, int tint, float brightness) {
        int color = !on ? 0x342f39 : brightness == 1 ? tint : Math.round(brightness * 255) * 0x010101;
        face(pose, buffers.getBuffer(lens), x, 8.42f + row * 1.8f, 1.05f, 1.05f, 1.59f, 0, 1, color, LIT);
    }

    private static void key(PoseStack pose, MultiBufferSource buffers, RenderType cap, float x, float age, int light) {
        float press = age < 0 || age >= 8 ? 0 : Math.min(1f, Math.min(age / 2, (8 - age) / 4));
        float depth = .65f - .58f * press * press * (3 - 2 * press);
        pose.pushPose();
        pose.translate(x, 2.21, 1.48);
        float w = 4.98f, h = 4.48f;
        face(pose, buffers.getBuffer(cap), 0, 0, w, h, depth, 0, 1, Math.round(255 - 46 * press) * 0x010101, light);
        var side = buffers.getBuffer(EDGE);
        for (int i = 0; i < 4; i++) {
            pose.pushPose();
            if (i < 2) {
                pose.translate(i == 0 ? 0 : w, 0, 0);
                pose.mulPose(Axis.YP.rotationDegrees(-90));
                face(pose, side, 0, 0, depth, h, 0, 0, 1, 0xffffff, light);
            } else {
                pose.translate(0, i == 2 ? 0 : h, 0);
                pose.mulPose(Axis.XP.rotationDegrees(90));
                face(pose, side, 0, 0, w, depth, 0, 0, 1, 0xffffff, light);
            }
            pose.popPose();
        }
        pose.popPose();
    }

    private static void face(PoseStack pose, VertexConsumer out, float x, float y, float w, float h,
                             float z, float top, float bottom, int tint, int light) {
        var p = pose.last();
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1 : 0;
            float v = i < 2 ? bottom : top;
            out.addVertex(p.pose(), x + u * w, y + (1 - v) * h, z).setColor(0xff000000 | tint)
                    .setUv(u, v).setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                    .setLight(light).setNormal(p, 0, 0, 1);
        }
    }
}
