package com.example.examplemod.personnel;

import com.example.examplemod.client.wardrobe.WardrobeClient;
import com.example.examplemod.client.wardrobe.StyleLayer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import com.example.examplemod.wardrobe.WardrobeItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

@EventBusSubscriber(modid = Personnel.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class PlayerGlassesLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final CompoundTag REST = new CompoundTag();
    private record Visual(StaffModel model, StaffScene scene) {}
    private static final Map<WardrobeItem, Visual> models = new HashMap<>();

    private PlayerGlassesLayer(PlayerRenderer renderer) {
        super(renderer);
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) {
            PlayerRenderer renderer = event.getSkin(skin);
            if (renderer != null) renderer.addLayer(new PlayerGlassesLayer(renderer));
        }
    }

    @SubscribeEvent
    public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            for (var visual : models.values()) if (visual != null) visual.model.close();
            models.clear();
        });
    }

    private static Visual load(WardrobeItem item) {
        var id = Personnel.id("wardrobe/" + item.id + ".bbmodel");
        try (var stream = Minecraft.getInstance().getResourceManager().open(id)) {
            var model = StaffModel.parse(stream.readAllBytes());
            return new Visual(model, new StaffScene(model, REST, 0));
        } catch (IOException | RuntimeException error) {
            LogUtils.getLogger().warn("Could not load wardrobe accessory {}", id, error);
            return null;
        }
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                       float swing, float amount, float partial, float age, float yaw, float pitch) {
        if (player.isInvisible() || player.isSpectator()) return;
        StyleLayer.draw(getParentModel(), WardrobeClient.style(player), pose, buffers, light, age, amount,
                com.example.examplemod.client.shop.RrClient.ornaments(player));
        for (var item : WardrobeItem.CATALOG) {
            if (!WardrobeClient.shows(player,item)) continue;
            var parent = getParentModel();
            var anchor = item == WardrobeItem.WATCH ? parent.rightArm
                    : item == WardrobeItem.BAG ? parent.body : parent.head;
            drawAccessory(item,anchor,pose,buffers,light);
        }
    }

    public static void drawAccessory(WardrobeItem item, net.minecraft.client.model.geom.ModelPart anchor,
                                     PoseStack pose, MultiBufferSource buffers, int light) {
        if (!models.containsKey(item)) models.put(item,load(item));
        var visual = models.get(item);
        if (visual == null) return;
        pose.pushPose();
        try {
            anchor.translateAndRotate(pose);
            pose.scale(-1,-1,1);
            if (item == WardrobeItem.WATCH) pose.translate(-5/16f,-22/16f,0);
            else pose.translate(0,-24/16f,0);
            visual.model.draw(pose,buffers,light,REST,0,0,visual.scene);
        } finally {
            pose.popPose();
        }
    }
}
