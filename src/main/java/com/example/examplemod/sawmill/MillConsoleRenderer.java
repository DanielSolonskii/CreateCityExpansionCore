package com.example.examplemod.sawmill;

import com.example.examplemod.machine.MachineTelemetry;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

/** Coordinates below are in the north-facing Blockbench model's 16-pixel space. */
final class MillConsoleRenderer implements BlockEntityRenderer<MillMachine> {
    private static final ResourceLocation INSTRUMENTS = ResourceLocation.fromNamespaceAndPath(Sawmill.ID, "textures/block/sawmill_instruments.png");
    private static final ResourceLocation LAMP = ResourceLocation.fromNamespaceAndPath(Sawmill.ID, "textures/block/sawmill_signal.png");
    private final WeakHashMap<MillMachine, Needle> needles = new WeakHashMap<>();

    private static final class Needle {
        double volts;
        double time;
        Needle(double volts, double time) { this.volts = volts; this.time = time; }
        double advance(double target, double now) {
            double elapsed = Math.clamp(now - time, 0, 100);
            volts += (target - volts) * -Math.expm1(-elapsed / 2.5);
            time = now;
            return volts;
        }
    }

    private final GreenhouseRenderer gardens = new GreenhouseRenderer();

    @Override public net.minecraft.world.phys.AABB getRenderBoundingBox(MillMachine machine) {
        return new net.minecraft.world.phys.AABB(machine.getBlockPos()).inflate(12);
    }

    @Override public void render(MillMachine machine, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var level = machine.getLevel();
        if (level == null) return;
        var data = machine.telemetry();
        double now = level.getGameTime() + (double)partial;
        double target = Math.clamp(data.power().voltage(), 0, 700);
        double volts = needles.computeIfAbsent(machine, key -> new Needle(target, now)).advance(target, now);
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-machine.getBlockState().getValue(MillController.FACING).toYRot()), .5f,.5f,.5f);
        gardens.draw(machine,now,pose,buffers);
        pose.scale(1/16f,1/16f,1/16f);
        var wood = Timber.at(level.getBiome(machine.getBlockPos()));
        if (wood != null) {
            pose.pushPose();
            pose.translate(9.8,8.9,1.6);
            pose.scale(4,4.32f,1.2f);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(Block.byItem(wood.log).defaultBlockState(),pose,buffers,light,overlay);
            pose.popPose();
        }

        pose.pushPose();
        pose.translate(15.65,11.1,9.5);
        pose.mulPose(Axis.YP.rotationDegrees(90));
        tile(pose,buffers,0,3.4f,3.4f,light);
        pose.translate(0,0,.012);
        pose.mulPose(Axis.ZP.rotationDegrees((float)(-145 - 250 * volts / 700)));
        tile(pose,buffers,1,3.4f,3.4f,light);
        pose.popPose();

        drawIndicator(data.state(), now, pose, buffers);
        pose.translate(5.17,11.30,2.195);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        drawScreen(data, now, pose, buffers);
        pose.popPose();
    }

    private static void drawIndicator(String state, double now, PoseStack pose, MultiBufferSource buffers) {
        double height;
        int color;
        switch (state) {
            case "RUNNING" -> {
                height = 4.475;
                // A two-second pulse retains a visible green core at the trough.
                int alpha = (int)Math.round(175 + 80 * Math.cos(now * Math.PI / 20));
                color = (alpha << 24) | 0x54ff68;
            }
            case "OUTPUT_BLOCKED" -> { height = 5.925; color = 0xffffce38; }
            case "NO_POWER" -> { height = 3.025; color = 0xffff4934; }
            default -> { return; }
        }
        pose.pushPose();
        pose.translate(13.425, height, .10);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        var out = buffers.getBuffer(RenderType.entityTranslucentEmissive(LAMP));
        vertex(out, pose, -1.38f, -1, 0, 1, LightTexture.FULL_BRIGHT, color);
        vertex(out, pose,  1.38f, -1, 1, 1, LightTexture.FULL_BRIGHT, color);
        vertex(out, pose,  1.38f,  1, 1, 0, LightTexture.FULL_BRIGHT, color);
        vertex(out, pose, -1.38f,  1, 0, 0, LightTexture.FULL_BRIGHT, color);
        pose.popPose();
    }

    private static void drawScreen(MachineTelemetry data, double now, PoseStack pose, MultiBufferSource buffers) {
        int tile = switch (data.state()) {
            case "RUNNING" -> 2 + ((int)(now / 5) & 1);
            case "OUTPUT_BLOCKED" -> 4;
            case "NO_POWER", "LOW_POWER", "OVERLOAD" -> 5;
            default -> 6;
        };
        tile(pose,buffers,tile,6.7f,4.72f,LightTexture.FULL_BRIGHT);
        var font = Minecraft.getInstance().font;
        var caption = Component.translatable(data.state().equals("RUNNING") ? "gui.createcityexpansioncore.sawmill.harvesting" : "gui.createcityexpansioncore.machine.state." +
                data.state().toLowerCase(java.util.Locale.ROOT));
        float scale = Math.min(.13f, 6.1f / Math.max(1,font.width(caption)));
        pose.translate(0,-.78,.012);
        pose.scale(scale,-scale,scale);
        font.drawInBatch(caption,-font.width(caption)/2f,0,0xffbaefaa,false,pose.last().pose(),buffers,
                Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);
    }

    private static void tile(PoseStack pose, MultiBufferSource buffers, int index, float width, float height, int light) {
        var out = buffers.getBuffer(RenderType.entityCutout(INSTRUMENTS));
        float u = (index % 4) / 4f, v = (index / 4) / 2f;
        vertex(out,pose,-width/2,-height/2,u,v+.5f,light,-1);
        vertex(out,pose,width/2,-height/2,u+.25f,v+.5f,light,-1);
        vertex(out,pose,width/2,height/2,u+.25f,v,light,-1);
        vertex(out,pose,-width/2,height/2,u,v,light,-1);
    }

    private static void vertex(VertexConsumer out, PoseStack pose, float x, float y, float u, float v, int light, int color) {
        out.addVertex(pose.last(),x,y,0).setColor(color).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose.last(),0,0,1);
    }
}
