package com.example.examplemod.personnel;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.world.level.Level;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = Personnel.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class TradeCounterRenderer implements BlockEntityRenderer<TradeCounterData> {
    private final Font font;
    private static final net.minecraft.resources.ResourceLocation CREATE_WRENCH =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("create", "wrench");
    private record CachedFit(net.minecraft.client.resources.model.BakedModel model, boolean market,
                             net.minecraft.core.Direction front, int turns, TradeItemLayout layout) {}
    private static final java.util.Map<ItemStack, CachedFit> fits = new java.util.WeakHashMap<>();

    private TradeCounterRenderer(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(TradeCounter.TYPE.get(), TradeCounterRenderer::new);
    }

    @Override public void render(TradeCounterData counter, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var state = counter.getBlockState();
        if (!(state.getBlock() instanceof TradeCounter block)) return;
        var front = TradeCounter.front(state);
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(Axis.YP.rotationDegrees(180 - front.toYRot()));
        pose.translate(-.5, 0, -.5);
        for (int slot = 0; slot < Merchant.SLOTS; slot++) {
            var offer = counter.offer(slot);
            if (offer == null) continue;
            var display = TradeDisplay.slot(block.market, slot);
            var item = offer.item();
            pose.pushPose();
            pose.translate(display.x()/16, display.trayY()/16, display.trayZ()/16);
            orientTray(pose);
            renderGoods(item, slot, block.market, offer.displayFront(), offer.quarterTurns(), counter.getLevel(), pose, buffers, light);
            pose.popPose();

            pose.pushPose();
            pose.translate(display.x()/16, display.plateY()/16, (display.plateZ()-.025)/16);
            pose.mulPose(Axis.YP.rotationDegrees(180));
            String quantity = (counter.buying() ? "Скупка " : "Продажа ") + offer.count() + " шт.";
            String price = Long.toString(offer.price());
            int ink = block.market ? 0xffffe4ad : 0xff282825;
            float width = (float)(display.plateWidth()-1.4)/16;
            plaqueLine(item.getHoverName().getString(), .048f, width, ink, pose, buffers, light);
            plaqueLine(quantity, 0, width, ink, pose, buffers, light);
            plaqueLine(price, -.048f, width, ink, pose, buffers, light);
            pose.popPose();
        }
        pose.popPose();
    }

    static void orientTray(PoseStack pose) {
        pose.mulPose(Axis.XP.rotationDegrees(67.5f));
        pose.mulPose(Axis.YP.rotationDegrees(180));
    }

    static void renderGoods(ItemStack item, int slot, boolean market, Direction front, int turns, Level level,
                            PoseStack pose, MultiBufferSource buffers, int light) {
        var renderer = Minecraft.getInstance().getItemRenderer();
        var model = renderer.getModel(item, level, null, slot);
        if (front == null && CREATE_WRENCH.equals(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem()))) {
            pose.mulPose(Axis.ZP.rotationDegrees(90 * turns));
            float size = market ? .42f : .29f;
            pose.scale(size, size, size);
            pose.translate(0, 0, model.isGui3d() ? .5 : 1.0/32);
        } else {
            var fit = fits.get(item);
            if (fit == null || fit.model != model || fit.market != market || fit.front != front || fit.turns != turns) {
                fit = new CachedFit(model, market, front, turns, TradeItemLayout.measure(renderer, item, model, market, front, turns));
                fits.put(item, fit);
            }
            fit.layout.apply(pose);
        }
        renderer.render(item, ItemDisplayContext.NONE, false, pose, buffers, light, OverlayTexture.NO_OVERLAY, model);
    }

    private void plaqueLine(String text, float y, float width, int ink, PoseStack pose, MultiBufferSource buffers, int light) {
        int pixels = font.width(text);
        if (pixels == 0) return;
        float scale = Math.min(.0052f, width / pixels);
        pose.pushPose();
        pose.translate(0, y, 0);
        pose.scale(scale, -scale, scale);
        font.drawInBatch(text, -pixels / 2f, -font.lineHeight / 2f, ink, false,
                pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, light);
        pose.popPose();
    }

    @Override public net.minecraft.world.phys.AABB getRenderBoundingBox(TradeCounterData counter) {
        return new net.minecraft.world.phys.AABB(counter.getBlockPos()).inflate(2, 1, 2);
    }
}

