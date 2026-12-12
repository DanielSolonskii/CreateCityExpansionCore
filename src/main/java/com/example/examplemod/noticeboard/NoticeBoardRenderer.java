package com.example.examplemod.noticeboard;

import static com.example.examplemod.noticeboard.NoticeBoardLayout.LINES;

import com.example.examplemod.CreateCityExpansionCore;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID, value = Dist.CLIENT)
public final class NoticeBoardRenderer implements BlockEntityRenderer<NoticeBoardEntity> {
    private static final RenderType SURFACE = NeoForgeRenderTypes.getUnlitTranslucent(
            ResourceLocation.withDefaultNamespace("textures/misc/white.png"), false);
    private static final int PAPER = 0xfffffdeb, FRAME = 0xff799b91, RULE = 0xffc7dbd5;
    private static final int UNIT = 128;
    private final Font font;

    NoticeBoardRenderer(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(NoticeBoards.ENTITY.get(), NoticeBoardRenderer::new);
    }

    @Override public AABB getRenderBoundingBox(NoticeBoardEntity board) {
        var facing = board.getBlockState().getValue(NoticeBoard.FACING);
        var end = board.getBlockPos().relative(facing.getCounterClockWise(), NoticeBoardLayout.SIDE - 1);
        return new AABB(board.getBlockPos()).minmax(new AABB(end));
    }

    @Override public void render(NoticeBoardEntity board, float partialTick, PoseStack pose, MultiBufferSource buffers,
                                 int light, int overlay) {
        var snapshot = board.snapshot();
        if (snapshot == null) return;
        var layout = snapshot.layout();
        int strip = layout.stripAt(board.getBlockPos());
        var positions = layout.strips().get(strip);
        // The first panel draws its entire strip so a glyph can straddle two blocks.
        if (!positions.getFirst().equals(board.getBlockPos())) return;
        int width = UNIT * positions.size();
        var facing = board.getBlockState().getValue(NoticeBoard.FACING);
        pose.pushPose();
        pose.translate(.5, 1, .5);
        pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
        pose.translate(-.5, 0, -.373);
        pose.scale(1f / UNIT, -1f / UNIT, 1f / UNIT);
        var surface = new Surface(buffers.getBuffer(SURFACE), pose.last(), light, overlay);
        surface.fill(0, 0, width, UNIT, PAPER);
        surface.fill(3, 0, 23, UNIT, 0xffe6f4ea);
        surface.fill(23, 0, 24, UNIT, 0xffdda899);
        for (int i = 1; i < LINES; i++) {
            int y = i * UNIT / LINES;
            surface.fill(0, y, width, y + 1, RULE);
        }
        for (int column = 0; column < positions.size(); column++) {
            BlockPos pos = positions.get(column);
            int x = column * UNIT;
            if (layout.panels().contains(pos.above())) surface.fill(x, 0, x + UNIT, 1, RULE);
            else surface.fill(x, 0, x + UNIT, 3, FRAME);
            if (!layout.panels().contains(pos.below())) surface.fill(x, UNIT - 3, x + UNIT, UNIT, FRAME);
        }
        surface.fill(0, 0, 3, UNIT, FRAME);
        surface.fill(width - 3, 0, width, UNIT, FRAME);
        pose.translate(0, 0, .35);
        for (int row = 0; row < LINES; row++) {
            int line = strip * LINES + row;
            int y = (2 * row + 1) * UNIT / (2 * LINES);
            String number = Integer.toString(line + 1);
            font.drawInBatch(number, 13 - font.width(number) / 2f, y - 4, 0xff437a6e, false,
                    pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, light);
            String text = snapshot.text(line);
            if (text.isEmpty()) continue;
            float scale = Math.min(1.35f, (width - 36f) / Math.max(1, font.width(text)));
            pose.pushPose();
            pose.translate(29, y, 0);
            pose.scale(scale, 1.35f, 1);
            font.drawInBatch(text, 0, -4, 0xff223c4b, false, pose.last().pose(), buffers,
                    Font.DisplayMode.NORMAL, 0, light);
            pose.popPose();
        }
        pose.popPose();
    }

    private record Surface(VertexConsumer vertices, PoseStack.Pose pose, int light, int overlay) {
        void fill(int left, int top, int right, int bottom, int color) {
            point(left, top, color);
            point(left, bottom, color);
            point(right, bottom, color);
            point(right, top, color);
        }

        private void point(int x, int y, int color) {
            vertices.addVertex(pose.pose(), x, y, 0).setColor(color).setUv(.5f, .5f)
                    .setOverlay(overlay).setLight(light).setNormal(pose, 0, 0, 1);
        }
    }
}
