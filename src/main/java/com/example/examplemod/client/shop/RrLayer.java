package com.example.examplemod.client.shop;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.shop.RrProduct;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.EnumSet;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Small animated shoulder companions. No entity, hitbox, light or server AI. */
@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class RrLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final ResourceLocation FABRIC = ResourceLocation.fromNamespaceAndPath(
            "createcityexpansioncore", "textures/gui/wardrobe/fabric.png");
    private static final ModelPart.Cube UNIT = new ModelPart.Cube(0, 0, -.5f, -.5f, -.5f,
            1, 1, 1, 0, 0, 0, false, 128, 128, EnumSet.allOf(Direction.class));

    private static final ResourceLocation BEE_TEXTURE = ResourceLocation.withDefaultNamespace("textures/entity/bee/bee.png");
    private final ModelPart bee, leftWing, rightWing;

    private RrLayer(PlayerRenderer renderer, ModelPart beeRoot) {
        super(renderer);
        bee = beeRoot.getChild("bone");
        bee.y = 0;
        leftWing = bee.getChild("left_wing");
        rightWing = bee.getChild("right_wing");
    }

    @SubscribeEvent public static void register(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) {
            PlayerRenderer renderer = event.getSkin(skin);
            if (renderer != null) renderer.addLayer(new RrLayer(renderer, event.getEntityModels().bakeLayer(ModelLayers.BEE)));
        }
    }

    @Override public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                                 float swing, float amount, float partial, float age, float yaw, float pitch) {
        if (player.isInvisible() || player.isSpectator()) return;
        var companion = RrClient.companion(player);
        var aura = RrClient.aura(player);
        if (companion == null && aura == null) return;
        float time = CommunityFx.reduced ? 0 : age;
        if (aura != null && !player.isCrouching() && !player.isSwimming() && !player.isFallFlying()) {
            var model = new Model(pose, buffers.getBuffer(RenderType.entityCutout(FABRIC)),
                    net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
            model.aura(aura, time);
        }
        if (companion == null) return;
        pose.pushPose();
        try {
            pose.translate(-.76f, -.22f + (player.isCrouching() ? .23f : 0) + .05f * Mth.sin(time * .12f), .04f);
            pose.mulPose(Axis.YP.rotation(-.22f + .12f * Mth.sin(time * .05f)));
            if (companion == RrProduct.BEETLE) {
                // Render the client's bee layer directly, without spawning a mob in the level.
                pose.scale(.78f, .78f, .78f);
                pose.mulPose(Axis.YP.rotation(-.28f));
                bee.xRot = .12f + .07f*Mth.cos(time*.16f);
                leftWing.zRot = -.42f - .54f*Mth.cos(time*2.1f);
                rightWing.zRot = -leftWing.zRot;
                bee.render(pose,buffers.getBuffer(RenderType.entityCutoutNoCull(BEE_TEXTURE)),light,OverlayTexture.NO_OVERLAY);
            } else if (companion == RrProduct.MOTH) {
                pose.scale(.57f, .57f, .57f);
                new Model(pose, buffers.getBuffer(RenderType.entityCutout(FABRIC)), light).moth(time);
            }
        } finally {
            pose.popPose();
        }
    }

    private record Model(PoseStack pose, VertexConsumer buffer, int light) {
        void box(float x, float y, float z, float w, float h, float d, int color) {
            pose.pushPose();
            pose.translate(x / 16, y / 16, z / 16);
            pose.scale(w, h, d);
            UNIT.compile(pose.last(), buffer, light, OverlayTexture.NO_OVERLAY, 0xff000000 | color);
            pose.popPose();
        }

        void aura(RrProduct effect, float time) {
            // Model coordinates in pixels. The shoulders sit at 0, the ground at 24.
            if (effect == RrProduct.CLOCK) {
                pose.pushPose();
                pose.mulPose(Axis.YP.rotation(time * .025f));
                for (int i=0; i<12; i++) {
                    boolean major = i%3 == 0;
                    box(0,23,11,major ? 1.6f : .8f,.42f,major ? 3 : 1.6f,major ? 0xffedb5 : 0xffaa44);
                    pose.mulPose(Axis.YP.rotationDegrees(30));
                }
                pose.mulPose(Axis.YP.rotation(-time * .12f));
                box(0,22.9f,8,.6f,.45f,4,0xfff6d2);
                pose.popPose();
            } else if (effect == RrProduct.ORBIT) {
                for (int i=0; i<12; i++) {
                    float angle = time*.105f + (i/6)*Mth.PI - (i%6)*.16f;
                    float size = 1.65f - (i%6)*.24f;
                    box(12*Mth.cos(angle),8+6*Mth.sin(angle),10*Mth.sin(angle),
                            size,size,size,i%6==0 ? 0xfff9fd : i<6 ? 0x5de9ff : 0xb287ff);
                }
            } else if (effect == RrProduct.FIREFLIES) {
                for (int i=0; i<10; i++) {
                    float t = time*.045f + i*2.4f;
                    float radius = 10 + 2*Mth.sin(1.7f*t);
                    float size = .85f + .38f*Mth.sin(time*.12f+i*7);
                    box(radius*Mth.cos(t),7+11*Mth.sin(t*.83f),radius*Mth.sin(t),size,size,size,
                            i%3==0 ? 0xffc645 : 0xf0ff89);
                }
            }
        }

        void moth(float time) {
            box(0, 0, 0, 3, 8, 3, 0x463061);
            box(0, -3, -.5f, 4, 3, 4, 0xf6d391);
            for (int side : new int[]{-1, 1}) {
                box(side, -3, -2.6f, 1, 1, .4f, 0x39274d);
                pose.pushPose();
                pose.mulPose(Axis.YP.rotation(side * (.6f + .53f * Mth.sin(time * .36f))));
                box(side*5, -2, 0, 7, 6, 1, 0x7954c4);
                box(side*6, -4, 0, 5, 4, 1.1f, 0x55becf);
                box(side*7, -5, 0, 3, 3, 1.2f, 0xb8fcff);
                box(side*5, -1.5f, 0, 2, 2, 1.3f, 0xff9ec2);
                box(side*4, 3, 0, 5, 4, 1, 0x9861d1);
                box(side*5, 5, 0, 2, 3, 1.1f, 0x72d9f3);
                pose.popPose();
            }
        }
    }
}
