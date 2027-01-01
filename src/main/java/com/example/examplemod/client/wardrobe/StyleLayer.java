package com.example.examplemod.client.wardrobe;

import com.example.examplemod.wardrobe.WardrobeStyle;
import com.example.examplemod.shop.RrProduct;
import com.example.examplemod.wardrobe.WardrobeStyle.Slot;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

/** The player supplies the skeleton. Only the local accessory tracks are sampled here. */
@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class StyleLayer {
    private static final ResourceLocation GEOMETRY = ResourceLocation.fromNamespaceAndPath(
            "createcityexpansioncore", "wardrobe/styles.json");
    private static final ResourceLocation FABRIC = ResourceLocation.fromNamespaceAndPath(
            "createcityexpansioncore", "textures/gui/wardrobe/fabric.png");
    private static final EnumSet<Direction> FACES = EnumSet.allOf(Direction.class);
    private static Map<Integer, List<Attachment>> models = Map.of();
    private record Box(ModelPart.Cube cube, int color) {}
    private record Attachment(String anchor, Joint joint) {}
    private record Joint(float[] pivot, List<Box> boxes, List<Joint> children, float[][] idle, float[][] walk) {}

    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) StyleLayer::reload);
    }

    private static void reload(ResourceManager resources) {
        try (var reader = resources.openAsReader(GEOMETRY)) {
            models = read(reader);
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().error("Cannot load wardrobe styles", e);
        }
    }

    private static int key(Slot slot, int n) { return slot.ordinal() * (WardrobeStyle.COUNT + 1) + n; }

    static Map<Integer, List<Attachment>> read(Reader reader) {
        var root = JsonParser.parseReader(reader).getAsJsonObject();
        var result = new HashMap<Integer, List<Attachment>>();
        for (var entry : WardrobeStyle.CATALOG) {
            if (entry.slot() == null) continue;
            var parts = new ArrayList<Attachment>();
            for (var element : root.getAsJsonArray(entry.key())) {
                var joint = element.getAsJsonObject();
                parts.add(new Attachment(joint.get("anchor").getAsString(), joint(joint)));
            }
            result.put(key(entry.slot(), entry.number()), List.copyOf(parts));
        }
        return Map.copyOf(result);
    }

    private static float[] values(com.google.gson.JsonArray array, int size) {
        var result = new float[size];
        for (int i = 0; i < size; i++) result[i] = array.get(i).getAsFloat();
        return result;
    }

    private static float[][] track(JsonObject json, String name) {
        if (json.get(name).isJsonNull()) return null;
        var frames = json.getAsJsonArray(name);
        float[][] result = new float[frames.size()][];
        for (int i = 0; i < frames.size(); i++) result[i] = values(frames.get(i).getAsJsonArray(), 9);
        return result;
    }

    private static Joint joint(JsonObject json) {
        var boxes = new ArrayList<Box>();
        for (var element : json.getAsJsonArray("boxes")) {
            var a = element.getAsJsonArray();
            float[] b = values(a, 6);
            var cube = new ModelPart.Cube(0, 0, b[0]-b[3]/2, b[1]-b[4]/2, b[2]-b[5]/2,
                    b[3], b[4], b[5], 0, 0, 0, false, 128, 128, FACES);
            boxes.add(new Box(cube, 0xff000000 | a.get(6).getAsInt()));
        }
        var children = new ArrayList<Joint>();
        for (var child : json.getAsJsonArray("children")) children.add(joint(child.getAsJsonObject()));
        return new Joint(values(json.getAsJsonArray("pivot"), 3), boxes, children, track(json,"idle"), track(json,"walk"));
    }

    public static void draw(PlayerModel<AbstractClientPlayer> model, WardrobeStyle style, PoseStack pose,
                            MultiBufferSource buffers, int light, float age, float amount, Map<Slot, RrProduct> ornaments) {
        if (models.isEmpty() || ornaments.isEmpty() && style.equals(WardrobeStyle.EMPTY)) return;
        var buffer = buffers.getBuffer(RenderType.entityCutout(FABRIC));
        boolean walking = amount > .08f;
        float phase = age / (walking ? 24f : 80f);
        phase -= Mth.floor(phase);
        for (var slot : WardrobeStyle.SLOTS) {
            var ornament = ornaments.get(slot);
            int n = ornament == null ? style.get(slot) : ornament.delivery.variant;
            if (n == 0) continue;
            for (var attachment : models.get(key(slot, n))) {
                pose.pushPose();
                try {
                    anchor(pose, model, attachment.anchor);
                    if (slot == Slot.EARS && (n == 1 || n == 2 || n == 3 || n == 4 || n == 8)) {
                        int hat = style.get(Slot.HAT);
                        if (hat == 3 || hat == 4 || hat == 5 || hat == 16) pose.translate(0, 1.05f/16, 0);
                    }
                    render(attachment.joint, pose, buffer, light, walking, phase, ornament);
                } finally {
                    pose.popPose();
                }
            }
        }
    }

    // Blockbench units are 1/16 block, Y up. Leave clearance for the vanilla outer skin layer.
    private static void anchor(PoseStack pose, PlayerModel<?> model, String name) {
        ModelPart part = switch (name) {
            case "skull" -> model.head;
            case "shoulderR" -> model.rightArm;
            case "shoulderL" -> model.leftArm;
            case "hipR" -> model.rightLeg;
            case "hipL" -> model.leftLeg;
            case "torso" -> model.body;
            default -> throw new IllegalArgumentException("Invalid attachment " + name);
        };
        part.translateAndRotate(pose);
        pose.scale(-1, -1, 1);
        if (part == model.head) {
            pose.translate(0, 4/16f, 0);
            pose.scale(1.14f, 1.14f, 1.14f);
            pose.translate(0, -28/16f, 0);
        } else if (part == model.body) {
            pose.scale(1.055f, 1.01f, 1.15f);
            pose.translate(0, -24/16f, 0);
        } else if (part == model.rightArm || part == model.leftArm) {
            pose.scale(1.13f, 1.03f, 1.14f);
            pose.translate((part == model.rightArm ? -5.15f : 5.15f)/16, -22/16f, 0);
        } else {
            pose.scale(1.12f, 1, 1.14f);
            pose.translate((part == model.rightLeg ? -1.94f : 1.94f)/16, -12/16f, 0);
        }
    }

    // RR finishes reuse a single existing attachment and never change the saved wardrobe draft.
    private static int finish(RrProduct item, int original) {
        int material = original & 0xffffff;
        return switch (item) {
            case HALO -> material == 0xffbc48 ? 0xff80dfff : 0xffebffff;
            case WINGS -> switch (material) {
                case 0x744135 -> 0xff263659;
                case 0xffbc48 -> 0xff549dbb;
                default -> 0xffb5fbff;
            };
            case STAR -> material == 0xffbc48 ? 0xffcd87ff : 0xffffe5fa;
            case GAUGE -> switch (material) {
                case 0x744135 -> 0xff31394a;
                case 0xffbc48 -> 0xffcadde0;
                case 0xffe4b6 -> 0xff267071;
                default -> 0xffa6ffdb;
            };
            default -> original;
        };
    }

    private static void render(Joint joint, PoseStack pose, VertexConsumer buffer, int light, boolean walking,
                               float phase, RrProduct ornament) {
        var frames = walking ? joint.walk : joint.idle;
        if (frames != null) {
            pose.pushPose();
            float time = phase * (frames.length - 1);
            int i = Math.min((int) time, frames.length - 2);
            float f = time-i;
            float[] a = frames[i], b = frames[i+1], p = joint.pivot;
            pose.translate((p[0]+Mth.lerp(f,a[3],b[3]))/16, (p[1]+Mth.lerp(f,a[4],b[4]))/16,
                    (p[2]+Mth.lerp(f,a[5],b[5]))/16);
            pose.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(f,a[2],b[2])));
            pose.mulPose(Axis.YP.rotationDegrees(Mth.lerp(f,a[1],b[1])));
            pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(f,a[0],b[0])));
            pose.scale(Mth.lerp(f,a[6],b[6]), Mth.lerp(f,a[7],b[7]), Mth.lerp(f,a[8],b[8]));
            pose.translate(-p[0]/16, -p[1]/16, -p[2]/16);
        }
        for (var box : joint.boxes) {
            int tint = ornament == null ? box.color : finish(ornament, box.color);
            box.cube.compile(pose.last(), buffer, light, OverlayTexture.NO_OVERLAY, tint);
        }
        for (var child : joint.children) render(child, pose, buffer, light, walking, phase, ornament);
        if (frames != null) pose.popPose();
    }
}
