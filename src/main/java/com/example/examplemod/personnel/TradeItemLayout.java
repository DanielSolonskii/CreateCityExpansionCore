package com.example.examplemod.personnel;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Fits the submitted item geometry in tray-local coordinates. Positive Z points out of the tray. */
record TradeItemLayout(Quaternionf orientation, Vector3f center, float halfThickness, float scale) {
    static TradeItemLayout measure(ItemRenderer renderer, ItemStack item, BakedModel model, boolean market,
                                   net.minecraft.core.Direction displayFront, int turns) {
        Bounds bounds = new Bounds();
        // Separate consumers per render layer also allow enchanted models to submit their foil pass.
        try {
            renderer.render(item, ItemDisplayContext.NONE, false, new PoseStack(),
                    layer -> new Probe(bounds), 0xf000f0, OverlayTexture.NO_OVERLAY, model);
        } catch (ClassCastException | UnsupportedOperationException unsupportedBuffer) {
            // Some custom item renderers require their own concrete buffer implementation.
            bounds.resetToUnitCube();
        }
        if (!Float.isFinite(bounds.low.x)) bounds.resetToUnitCube();
        Vector3f size = new Vector3f(bounds.high).sub(bounds.low);
        Vector3f center = new Vector3f(bounds.low).add(bounds.high).mul(.5f);
        var front = displayFront != null ? displayFront : TradeBlockFront.find(item, model);
        return fit(size, center, market, front, turns);
    }

    static TradeItemLayout fit(Vector3f size, Vector3f center, boolean market) {
        return fit(size, center, market, null);
    }

    static TradeItemLayout fit(Vector3f size, Vector3f center, boolean market, net.minecraft.core.Direction front) {
        return fit(size, center, market, front, 0);
    }

    static TradeItemLayout fit(Vector3f size, Vector3f center, boolean market, net.minecraft.core.Direction front, int turns) {
        float quarterTurn = (float)(Math.PI / 2);
        Quaternionf rotation = new Quaternionf();
        float width = size.x, length = size.y, thickness = size.z;
        // Keep front-facing sprites and roughly cubical models in their native orientation.
        if (front != null) {
            switch (front) {
                case NORTH -> rotation.rotateY((float)Math.PI);
                case EAST, WEST -> {
                    rotation.rotateY(front == net.minecraft.core.Direction.EAST ? -quarterTurn : quarterTurn);
                    width = size.z;
                    thickness = size.x;
                }
                case UP, DOWN -> {
                    rotation.rotateX(front == net.minecraft.core.Direction.UP ? quarterTurn : -quarterTurn);
                    length = size.z;
                    thickness = size.y;
                }
                case SOUTH -> { }
            }
        } else if (size.x < .95f * size.z && size.x <= size.y) {
            rotation.rotateY(-quarterTurn);
            width = size.z;
            thickness = size.x;
        } else if (size.y < .95f * size.z && size.y < size.x) {
            rotation.rotateX(quarterTurn);
            length = size.z;
            thickness = size.y;
        }
        float maxWidth = (market ? 7.2f : 9f) / 16;
        float maxLength = (market ? 8.5f : 4.05f) / 16;
        float maxThickness = (market ? 3.8f : 2.85f) / 16;
        float naturalScale = market ? .42f : .29f;
        float cap = Math.min(naturalScale, maxThickness / Math.max(.001f, thickness));
        float straight = footprintScale(width, length, maxWidth, maxLength, cap);
        float sideways = footprintScale(length, width, maxWidth, maxLength, cap);
        int trayTurns = turns + (front == null && sideways > straight * 1.05f ? 1 : 0);
        rotation.premul(new Quaternionf().rotateZ(quarterTurn * Math.floorMod(trayTurns, 4)));
        float scale = (trayTurns & 1) == 0 ? straight : sideways;
        return new TradeItemLayout(rotation, center, thickness * .5f, scale);
    }

    private static float footprintScale(float width, float length, float maxWidth, float maxLength, float cap) {
        return Math.min(cap, Math.min(maxWidth / Math.max(.001f, width), maxLength / Math.max(.001f, length)));
    }

    void apply(PoseStack pose) {
        pose.scale(scale, scale, scale);
        pose.translate(0, 0, halfThickness);
        pose.mulPose(orientation);
        pose.translate(-center.x, -center.y, -center.z);
    }

    private static final class Bounds {
        final Vector3f low = new Vector3f(Float.POSITIVE_INFINITY);
        final Vector3f high = new Vector3f(Float.NEGATIVE_INFINITY);

        void resetToUnitCube() { low.set(-.5f); high.set(.5f); }
    }

    private record Probe(Bounds bounds) implements VertexConsumer {
        @Override public VertexConsumer addVertex(float x, float y, float z) {
            if (Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z)) {
                var lo = bounds.low;
                var hi = bounds.high;
                lo.set(Math.min(lo.x,x), Math.min(lo.y,y), Math.min(lo.z,z));
                hi.set(Math.max(hi.x,x), Math.max(hi.y,y), Math.max(hi.z,z));
            }
            return this;
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }
}
