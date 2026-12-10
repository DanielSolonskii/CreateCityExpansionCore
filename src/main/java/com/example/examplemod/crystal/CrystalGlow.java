package com.example.examplemod.crystal;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4f;

@EventBusSubscriber(modid = Crystallizer.ID, value = Dist.CLIENT)
public final class CrystalGlow implements BlockEntityRenderer<Crystallizer.HolderEntity> {
    private static final class GlowLayer extends RenderType {
        // Test against solids without writing a disc into the water/glass depth buffer.
        static final RenderType TYPE = create("ccec_amethyst_halo", DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.QUADS, 20480, false, false, CompositeState.builder()
                        .setShaderState(RENDERTYPE_LIGHTNING_SHADER)
                        .setTransparencyState(LIGHTNING_TRANSPARENCY)
                        .setWriteMaskState(COLOR_WRITE).setCullState(NO_CULL)
                        .createCompositeState(false));

        private GlowLayer() {
            super("unused", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 256,
                    false, false, () -> {}, () -> {});
        }
    }

    private static final float[] X = new float[25], Y = new float[25];
    static {
        for (int i = 0; i <= 24; i++) {
            X[i] = (float)Math.cos(i * Math.PI / 12);
            Y[i] = (float)Math.sin(i * Math.PI / 12);
        }
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Crystallizer.MACHINE.get(), context -> new CrystalConsole());
        event.registerBlockEntityRenderer(Crystallizer.HOLDER_ENTITY.get(), context -> new CrystalGlow());
    }

    @Override
    public AABB getRenderBoundingBox(Crystallizer.HolderEntity holder) {
        return new AABB(holder.getBlockPos()).expandTowards(net.minecraft.world.phys.Vec3.atLowerCornerOf(holder.getBlockState().getValue(Crystallizer.FACING).getNormal()).scale(4)).inflate(2);
    }

    @Override
    public void render(Crystallizer.HolderEntity holder, float partial, PoseStack pose,
                       MultiBufferSource buffers, int light, int overlay) {
        int stage = holder.getBlockState().getValue(Crystallizer.STAGE);
        var mineral = CrystalMineral.ALL.get(holder.getBlockState().getValue(Crystallizer.MINERAL));
        int color = mineral.color;
        long tick = holder.getLevel().getGameTime();
        float age = (tick - holder.flashStart) + partial;
        boolean bursting = age >= 0 && age < 26;
        if (stage == 0 && !bursting) return;
        boolean decorative = holder.getBlockState().getValue(Crystallizer.DECORATIVE);
        int period = decorative ? 82 : 54;
        long phase = decorative ? net.minecraft.util.Mth.getSeed(holder.getBlockPos()) % period : 0;
        float pulse = (float)Math.sin(((tick + phase) % period + partial) * 2 * Math.PI / period);
        if (bursting) burst(pose, buffers.getBuffer(GlowLayer.TYPE), age, color);
        if (stage == 0) return;
        float length = .95f + .75f * stage;
        var vertices = buffers.getBuffer(GlowLayer.TYPE);
        for (int i = 0; i < 3; i++) {
            pose.pushPose();
            var facing = holder.getBlockState().getValue(Crystallizer.FACING);
            double offset = length * (.23 + .29 * i) - .15;
            pose.translate(.5 + facing.getStepX() * offset, .5 + facing.getStepY() * offset, .5 + facing.getStepZ() * offset);
            pose.mulPose(Minecraft.getInstance().gameRenderer.getMainCamera().rotation());
            // Keep the soft core just in front of the mineral, still depth-tested against the casing.
            pose.translate(0, 0, .22 + stage * .16);
            float radius = (.59f + .41f * stage) * (i == 2 ? .72f : 1);
            halo(vertices, pose.last().pose(), radius * (1 + .045f * pulse), Math.round((4 + 49 * stage) * (1 + .15f * pulse) * (mineral == CrystalMineral.QUARTZ ? .36f : 1)), color);
            pose.popPose();
        }
    }

    private static void burst(PoseStack pose, VertexConsumer vertices, float age, int color) {
        var rotation = Minecraft.getInstance().gameRenderer.getMainCamera().rotation();
        float fade = Math.max(0, 1 - age / 10);
        if (fade > 0) {
            pose.pushPose();
            pose.translate(.5, -1.32, .5);
            pose.mulPose(rotation);
            pose.translate(0, 0, 1);
            for (int i = 0; i < 5; i++) {
                halo(vertices, pose.last().pose(), 3.35f + age * .11f, Math.round(245 * fade * fade), color);
                halo(vertices, pose.last().pose(), 1.95f, Math.round(250 * fade * fade * fade), 0xfff3ff);
                pose.translate(0, .03, 0);
            }
            pose.popPose();
        }
        // Deterministic paths keep the motes coherent across partial ticks.
        float time = age / 26;
        for (int i = 0; i < 64; i++) {
            double angle = i * 2.399963;
            double radius = .2 + (1 - Math.pow(1 - time, 3)) * (.6 + i % 13 * .105);
            pose.pushPose();
            pose.translate(.5 + Math.cos(angle) * radius,
                    .24 - (i * 17 % 61) * .051 + time * (i % 9 * .17 - .25) - time * time * .94,
                    .5 + Math.sin(angle) * radius);
            pose.mulPose(rotation);
            float size = (.105f + .035f * (i % 5)) * (1 - time * time);
            var mat = pose.last().pose();
            int alpha = Math.round(255 * (1 - time * time));
            vertices.addVertex(mat, 0, size, 0).setColor((alpha << 24) | 0xffffff);
            vertices.addVertex(mat, -size * .53f, 0, 0).setColor((alpha << 24) | color);
            vertices.addVertex(mat, 0, -size, 0).setColor((alpha << 24) | color);
            vertices.addVertex(mat, size * .53f, 0, 0).setColor((alpha << 24) | color);
            pose.popPose();
        }
    }

    private static void halo(VertexConsumer out, Matrix4f matrix, float radius, int strength, int color) {
        for (int band = 0; band < 4; band++) {
            float inner = band * .25f, outer = inner + .25f;
            for (int i = 0; i < 24; i++) {
                vertex(out, matrix, radius, inner, i, strength, color);
                vertex(out, matrix, radius, outer, i, strength, color);
                vertex(out, matrix, radius, outer, i + 1, strength, color);
                vertex(out, matrix, radius, inner, i + 1, strength, color);
            }
        }
    }

    private static void vertex(VertexConsumer out, Matrix4f matrix, float radius, float t, int index, int strength, int color) {
        out.addVertex(matrix, radius * t * X[index], radius * t * Y[index], 0)
                .setColor(color >> 16, color >> 8 & 255, color & 255, Math.round(strength * (1 - t) * (1 - t)));
    }
}
