package com.example.examplemod.presentation;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.client.screen.SlideTextures;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class PresentationRenderer implements BlockEntityRenderer<PresentationDisplay> {
    private static final RenderType PAPER = NeoForgeRenderTypes.getUnlitTranslucent(
            ResourceLocation.withDefaultNamespace("textures/misc/white.png"), false);
    private final Font font;

    PresentationRenderer(Font font) {
        this.font = font;
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(CityDisplays.DISPLAY.get(), context -> new PresentationRenderer(context.getFont()));
    }

    static void edit(PresentationDisplay display, BlockPos clicked) {
        var deck = display.deck();
        var revision = display.revision();
        Minecraft.getInstance().setScreen(new PresentationScreen(display.isPoster(), deck.slides(), deck.current(),
                (ids, start) -> PacketDistributor.sendToServer(new PresentationDisplay.Save(clicked, revision, ids, start))));
    }

    @Override
    public AABB getRenderBoundingBox(PresentationDisplay display) {
        var facing = display.getBlockState().getValue(DisplayPanelBlock.FACING);
        return new AABB(display.getBlockPos()).inflate(2 * Math.abs(facing.getStepZ()), 2, 2 * Math.abs(facing.getStepX()));
    }

    @Override
    public void render(PresentationDisplay display, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        var deck = display.deck();
        var slide = deck.slide();
        var facing = display.getBlockState().getValue(DisplayPanelBlock.FACING);
        boolean poster = display.isPoster();
        int illumination = poster ? light : LightTexture.FULL_BRIGHT;
        pose.pushPose();
        try {
            // Local drawing surface: 320 units square, positive Y down, visible side facing +Z.
            pose.translate(0.5, 0.5, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
            pose.translate(-2.5, 2.5, -0.371);
            pose.scale(1f / 64, -1f / 64, 1f / 64);
            var paper = new Surface(buffers.getBuffer(PAPER), pose.last(), illumination, overlay);
            int frame = poster ? 0xFF795139 : 0xFF213D42;
            paper.fill(0, 0, 320, 320, 0, frame);
            paper.fill(4, 4, 316, 316, 0.12f, 0xFFD8B172);
            var imageType = NeoForgeRenderTypes.getUnlitTranslucent(SlideTextures.texture(slide), false);
            if (slide == CitySlides.COVER) {
                paper.fill(6, 6, 314, 314, 0.24f, 0xFF171615);
                new Surface(buffers.getBuffer(imageType), pose.last(), illumination, overlay)
                        .quad(6, 6, 314, 314, 0.5f, 0xFFFFFFFF, 0, 1);
                return;
            }
            paper.fill(6, 6, 314, 314, 0.24f, 0xFFF9F2E0);
            paper.fill(12, 277, 308, 308, 0.36f, 0xFF26474A);
            paper.fill(12, 277, 308, 279, 0.48f, 0xFFBA793E);
            var image = new Surface(buffers.getBuffer(imageType), pose.last(), illumination, overlay);
            image.quad(26, 7, 294, 275, 0.5f, 0xFFFFFFFF, 0, 1);

            int titleEnd = poster ? 304 : 253;
            label(pose, buffers, slide.title(), 18, titleEnd, 1.65f, 0xFFFFF1D2, illumination);
            if (!poster) {
                Component page = Component.literal((deck.current() + 1) + " / " + deck.slides().size());
                label(pose, buffers, page, 254, 303, 1.2f, 0xFFFFCD78, illumination);
            }
        } finally {
            pose.popPose();
        }
    }

    private void label(PoseStack pose, MultiBufferSource buffers, Component text, int left, int right,
                       float maxScale, int color, int light) {
        int width = font.width(text);
        float scale = Math.min(maxScale, (right - left) / (float) Math.max(1, width));
        pose.pushPose();
        pose.translate((left + right - width * scale) / 2f, 294 - font.lineHeight * scale / 2, 0.72);
        pose.scale(scale, scale, 1);
        font.drawInBatch(text, 0, 0, color, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, light);
        pose.popPose();
    }

    private record Surface(VertexConsumer vertices, PoseStack.Pose pose, int light, int overlay) {
        void fill(int x, int y, int right, int bottom, float z, int color) {
            quad(x, y, right, bottom, z, color, 0.5f, 0.5f);
        }

        void quad(int x, int y, int right, int bottom, float z, int color, float min, float max) {
            vertex(x, y, z, min, min, color);
            vertex(x, bottom, z, min, max, color);
            vertex(right, bottom, z, max, max, color);
            vertex(right, y, z, max, min, color);
        }

        void vertex(int x, int y, float z, float u, float v, int color) {
            vertices.addVertex(pose.pose(), x, y, z).setColor(color).setUv(u, v)
                    .setOverlay(overlay).setLight(light).setNormal(pose, 0, 0, 1);
        }
    }
}
