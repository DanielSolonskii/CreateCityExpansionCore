package com.example.examplemod.client.screen;

import com.example.examplemod.multiblock.BlueprintCatalog.Plan;
import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import com.example.examplemod.presentation.CitySlides.Page;
import com.example.examplemod.presentation.CitySlides.Slide;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Queue;

/** GUI and world posters share the same transparent, square snapshots of the terminal models. */
@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class SlideTextures {
    private static final int SIZE = 512;
    private static final int MARGIN = 16;
    private static final Map<Page, ResourceLocation> IMAGES = new HashMap<>();
    private static final Queue<Page> PENDING = new ArrayDeque<>();

    private SlideTextures() {}

    public static ResourceLocation texture(Page slide) {
        return IMAGES.computeIfAbsent(slide, requested -> {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                    "createcityexpansioncore", "presentation/" + requested.id());
            // A transparent first frame keeps the texture ID stable while the current batch finishes.
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(new NativeImage(1, 1, true)));
            PENDING.add(requested);
            return id;
        });
    }

    /** Bake at most one new slide per frame, outside the world's and GUI's draw batches. */
    @SubscribeEvent
    static void bakeNext(RenderFrameEvent.Post event) {
        if (PENDING.isEmpty()) return;
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.getOverlay() != null) return;
        Page slide = PENDING.remove();
        try {
            DynamicTexture texture = bake(client, slide);
            texture.setFilter(true, false);
            client.getTextureManager().register(IMAGES.get(slide), texture);
        } catch (RuntimeException exception) {
            LogUtils.getLogger().error("Could not render city slide {}", slide.id(), exception);
        }
    }

    private static DynamicTexture bake(Minecraft client, Page page) {
        int side = page instanceof Slide ? SIZE : TitleSlide.SIZE;
        TextureTarget target = new TextureTarget(side, side, true, Minecraft.ON_OSX);
        Matrix4f projection = RenderSystem.getProjectionMatrix();
        VertexSorting sorting = RenderSystem.getVertexSorting();
        float fogStart = RenderSystem.getShaderFogStart();
        var view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        try (var vertices = new ByteBufferBuilder(256 * 1024)) {
            target.setClearColor(0, 0, 0, 0);
            target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);
            RenderSystem.setProjectionMatrix(
                    new Matrix4f().setOrtho(0, side, side, 0, -2048, 2048), VertexSorting.ORTHOGRAPHIC_Z);
            view.identity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setShaderFogStart(Float.MAX_VALUE);
            var graphics = new GuiGraphics(client, new SlideBuffers(vertices));
            if (page instanceof Slide slide) {
                // The full set of parts is already assembled. Hide the terminal's upgrade wireframe.
                Plan plan = slide.plan();
                Plan completed = new Plan(plan.structure(), Tier.I, plan.anchor(), plan.parts());
                new BlueprintPreview(completed).draw(graphics, MARGIN, MARGIN, SIZE - MARGIN * 2, SIZE - MARGIN * 2);
            } else {
                TitleSlide.draw(graphics, client.font);
            }
            graphics.flush();

            RenderSystem.bindTexture(target.getColorTextureId());
            NativeImage image = new NativeImage(side, side, false);
            image.downloadTexture(0, false);
            image.flipY();
            return new DynamicTexture(image);
        } finally {
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setShaderFogStart(fogStart);
            target.destroyBuffers();
            client.getMainRenderTarget().bindWrite(true);
        }
    }

    /** Fabulous graphics normally redirects glass to the world's translucent framebuffer. */
    private static final class SlideBuffers extends MultiBufferSource.BufferSource {
        SlideBuffers(ByteBufferBuilder vertices) {
            super(vertices, new LinkedHashMap<>());
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return super.getBuffer(type == Sheets.translucentItemSheet() ? Sheets.translucentCullBlockSheet() : type);
        }
    }

    @EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    static final class ModelReload {
        @SubscribeEvent
        static void clear(ModelEvent.BakingCompleted event) {
            PENDING.clear();
            IMAGES.values().forEach(Minecraft.getInstance().getTextureManager()::release);
            IMAGES.clear();
        }
    }
}
