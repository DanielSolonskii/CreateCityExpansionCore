package com.example.examplemod.client.journey;

import com.example.examplemod.journey.JourneyModel.Marker;
import com.example.examplemod.journey.JourneyModel.Point;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.FastColor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import static com.example.examplemod.client.journey.JourneyAtlasStyle.*;

/** Depth-tested enamel signs, a single nameplate and the next stretch of the walk. */
@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class JourneyWorldRenderer {
    private static final int SUCCESS = 0xffb3d598;
    private static final int INK = 0xff191815;
    private static final int MAX_SIGNS = 8;
    private static final double TRAIL_LENGTH = 26;
    private static final double SPACING = 2.8;

    private JourneyWorldRenderer() {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.screen != null || JourneyRouteEditorScreen.placing()) return;
        if (mc.player.hurtTime > 0 || mc.player.getHealth() <= 6 || mc.player.isOnFire()) return;

        Marker target = JourneyClient.displayTarget();
        Marker done = JourneyClient.displayCompletion();
        long now = Util.getMillis();
        long elapsed = now - JourneyClient.displayCompletionAt();
        boolean completing = done != null && elapsed < 950 && visible(mc, done)
                && (target == null || !target.point.equals(done.point));
        List<Marker> shown = markersForView(mc, target);
        List<Point> path = target != null && target.inWorld && !mc.player.isPassenger()
                && Double.isFinite(JourneyClient.distance(target.point)) ? JourneyClient.displayPath(target) : List.of();
        Turn turn = nextTurn(mc, path);
        var focused = JourneyWaypointHint.capture(mc, event, shown, target, turn);
        if (completing && shown.stream().noneMatch(marker -> marker.id.equals(done.id))) {
            shown = new ArrayList<>(shown);
            if (shown.size() == MAX_SIGNS) shown.removeLast();
            shown.add(done);
        }
        if (shown.isEmpty() && path.isEmpty()) return;

        var poses = event.getPoseStack();
        var source = mc.renderBuffers().bufferSource();
        boolean reduced = JourneyClient.reduced();
        double phase = reduced ? 0 : (now % 2800) / 2800d;
        double reveal = reveal(now - JourneyClient.displayTargetAt(), reduced);
        VertexConsumer quads = source.getBuffer(RenderType.debugQuads());
        if (!path.isEmpty()) {
            drawTrail(event, mc, quads, path, target.route.isEmpty(), reduced, phase, (float) reveal);
            if (turn != null) drawTurn(event, quads, turn, (float) reveal);
        }
        Label label = null;
        for (Marker marker : shown) {
            boolean active = marker == target;
            boolean finished = !active && completing && done.id.equals(marker.id);
            double distance = JourneyClient.distance(marker.point);
            Vec3 offset = signPosition(marker.point).subtract(event.getCamera().getPosition());
            double depth = offset.length();
            float alpha = (float) Math.clamp(Math.min((marker.range - distance) / 8, (depth - .55) / .8), 0, 1);
            if (finished && !reduced) alpha *= 1 - elapsed / 950f;
            if (active) alpha *= reveal;
            if (active && path.size() == 1 && distance < 8 && JourneyHud.isBlockAction(marker)) {
                float fade = (float) Math.clamp((8 - distance) / 2, 0, 1);
                drawBlockFocus(event, mc, quads, marker.point, fade * (float) reveal,
                        focused != null && focused.isGoal(marker) ? TEXT : BRASS);
            }
            if (alpha < .02f) continue;

            // Preserve a legible silhouette at street distance without covering a block up close.
            double radius = marker.size * (active ? .028 : .021) * Math.clamp(depth / 17, 1, 4);
            radius = Math.min(radius, depth * .078) * (active ? .76 + .24 * reveal : 1);
            double lift = active ? .045 * Math.sin(2 * Math.PI * phase) - (1 - reveal) * .14 : 0;
            if (focused == null && label == null && !finished && depth > 2 && depth < 34
                    && (active || mc.player.getLookAngle().dot(offset.normalize()) > .986)) {
                float fade = (float) Math.clamp(Math.min(depth - 2, (34 - depth) / 5), 0, 1);
                if (fade * alpha > .04f) label = new Label(marker.title, offset.add(0, lift - radius, 0),
                        (float) Math.min(.07, depth * .0032), alpha * fade);
            }
            poses.pushPose();
            poses.translate(offset.x, offset.y + lift, offset.z);
            poses.mulPose(event.getCamera().rotation());
            poses.scale((float) radius, (float) radius, (float) radius);
            badge(poses, quads, marker, active, finished, alpha, phase);
            poses.popPose();
        }
        source.endBatch(RenderType.debugQuads());
        if (label != null) label.draw(event, mc);
    }

    private record Label(String text, Vec3 offset, float scale, float alpha) {
        void draw(RenderLevelStageEvent event, Minecraft mc) {
            var poses = event.getPoseStack();
            var source = mc.renderBuffers().bufferSource();
            poses.pushPose();
            poses.translate(offset.x, offset.y, offset.z);
            poses.mulPose(event.getCamera().rotation());
            poses.scale(scale, -scale, scale);
            String title = mc.font.width(text) <= 146 ? text : mc.font.plainSubstrByWidth(text, 136) + "…";
            int foreground = (int) (alpha * 255) << 24 | TEXT & 0xffffff;
            float half = mc.font.width(title) / 2f;
            // Separate the enamel plate and the glyphs in depth. The font's built-in
            // background can otherwise cover its own text in the translucent world pass.
            var plate = source.getBuffer(RenderType.debugQuads());
            vertex(poses, plate, -half - 4, 2, -1, SURFACE, alpha * .9f);
            vertex(poses, plate, half + 4, 2, -1, SURFACE, alpha * .9f);
            vertex(poses, plate, half + 4, 15, -1, SURFACE, alpha * .9f);
            vertex(poses, plate, -half - 4, 15, -1, SURFACE, alpha * .9f);
            source.endBatch(RenderType.debugQuads());
            mc.font.drawInBatch(title, -half, 4, foreground, false,
                    poses.last().pose(), source, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
            source.endLastBatch();
            poses.popPose();
        }
    }

    static List<Marker> markersForView(Minecraft mc, Marker target) {
        if (JourneyPlaytest.running() || !JourneyClient.chain.isEmpty() && !JourneyClient.paused) {
            return target != null && visible(mc, target) ? List.of(target) : List.of();
        }
        return JourneyClient.markers.values().stream().filter(marker -> visible(mc, marker))
                .sorted(Comparator.comparingDouble(marker -> marker == target ? -1 : JourneyClient.distance(marker.point)))
                .limit(MAX_SIGNS).toList();
    }

    static Vec3 signPosition(Point point) {
        return new Vec3(point.x() + .5, point.y() + 1.95, point.z() + .5);
    }

    private static boolean visible(Minecraft mc, Marker marker) {
        Point p = marker.point;
        return marker.inWorld && JourneyClient.distance(p) < marker.range
                && mc.level.isLoaded(new BlockPos(p.x(), p.y(), p.z()));
    }

    static Turn nextTurn(Minecraft mc, List<Point> path) {
        if (path.size() < 2) return null;
        Point point = path.get(0);
        Point next = path.get(1);
        double dx = next.x() - point.x();
        double dz = next.z() - point.z();
        double length = Math.hypot(dx, dz);
        if (length < 1 || !point.dimension().equals(next.dimension()) || JourneyClient.distance(point) > TRAIL_LENGTH
                || !mc.level.isLoaded(new BlockPos(point.x(), point.y(), point.z()))) return null;
        return new Turn(point, dx / length, dz / length);
    }

    record Turn(Point point, double dx, double dz) {
        Vec3 position() { return new Vec3(point.x() + .5, point.y() + .18, point.z() + .5); }
    }

    /** Bracket the interactable block itself. The centre of each face stays clear for aiming. */
    private static void drawBlockFocus(RenderLevelStageEvent event, Minecraft mc, VertexConsumer out, Point point,
                                       float alpha, int tint) {
        if (alpha < .02f) return;
        var pos = new BlockPos(point.x(), point.y(), point.z());
        var shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
        if (shape.isEmpty()) return;
        var bounds = shape.bounds();
        Vec3 offset = bounds.getCenter().add(point.x(), point.y(), point.z()).subtract(event.getCamera().getPosition());
        double x = bounds.getXsize() / 2, y = bounds.getYsize() / 2, z = bounds.getZsize() / 2;
        var poses = event.getPoseStack();
        poses.pushPose();
        poses.translate(offset.x, offset.y, offset.z);
        if (Math.abs(offset.z) > z) frame(poses, out, Axis.YP, offset.z < 0 ? 0 : 180, z, x, y, tint, alpha);
        if (Math.abs(offset.x) > x) frame(poses, out, Axis.YP, offset.x < 0 ? 90 : -90, x, z, y, tint, alpha);
        if (Math.abs(offset.y) > y) frame(poses, out, Axis.XP, offset.y < 0 ? -90 : 90, y, x, z, tint, alpha);
        poses.popPose();
    }

    private static void frame(PoseStack poses, VertexConsumer out, Axis axis, float angle, double depth,
                              double halfWidth, double halfHeight, int tint, float alpha) {
        float scale = (float) Math.min(.38, Math.min(halfWidth, halfHeight));
        if (scale <= 0) return;
        poses.pushPose();
        poses.mulPose(axis.rotationDegrees(angle));
        poses.translate(0, 0, depth);
        poses.scale(scale, scale, scale);
        double x = halfWidth / scale - .06, y = halfHeight / scale - .06;
        for (int i = -1; i <= 1; i += 2) {
            for (int j = -1; j <= 1; j += 2) {
                line(poses, out, i * x, j * y, i * (x - .48), j * y, tint, alpha);
                line(poses, out, i * x, j * y, i * x, j * (y - .48), tint, alpha);
            }
        }
        poses.popPose();
    }

    private static void drawTrail(RenderLevelStageEvent event, Minecraft mc, VertexConsumer out, List<Point> path,
                                  boolean direct, boolean reduced, double phase, float alpha) {
        if (alpha < .02f) return;
        var camera = event.getCamera().getPosition();
        Vec3 start = mc.player.getPosition(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        var poses = event.getPoseStack();
        // A direct bearing is only a local cue. It doesn't promise a walkable route through buildings.
        double limit = direct ? 10 : TRAIL_LENGTH;
        double walked = 0;
        String dimension = mc.level.dimension().location().toString();
        for (Point point : path) {
            if (walked >= limit || !dimension.equals(point.dimension())) break;
            Vec3 end = new Vec3(point.x() + .5, point.y(), point.z() + .5);
            Vec3 delta = end.subtract(start);
            double length = delta.horizontalDistance();
            if (length > 2.5) {
                // Anchor the spacing at each turn, so the arrows stay on the street as the player walks.
                double first = (length - 1.4) % SPACING;
                if (first < 1.1) first += SPACING;
                for (double d = first; d < length - 1.3 && walked + d < limit; d += SPACING) {
                    Vec3 at = start.lerp(end, d / length);
                    BlockPos base = BlockPos.containing(at);
                    if (!mc.level.isLoaded(base)) return;
                    double floor = mc.level.getBlockFloorHeight(base);
                    if (!Double.isFinite(floor)) {
                        base = base.below();
                        floor = mc.level.getBlockFloorHeight(base);
                    }
                    if (!Double.isFinite(floor)) continue;
                    double offset = walked + d;
                    double wave = reduced ? .55 : .5 + .5 * Math.cos(2 * Math.PI * (phase - offset / 12));
                    float glow = (float) (wave * wave);
                    float fade = (float) Math.clamp(Math.min(offset - 1, (limit - offset) / 4), 0, 1);
                    if (fade < .02f) continue;
                    poses.pushPose();
                    poses.translate(at.x - camera.x, base.getY() + floor + .065 - camera.y, at.z - camera.z);
                    poses.mulPose(Axis.YP.rotation((float) Math.atan2(delta.x, delta.z)));
                    float size = (float) ((.77 + .016 * offset) * Math.clamp(offset / 3.2, .5, 1));
                    poses.scale(size, size, size);
                    chevron(poses, out, FastColor.ARGB32.lerp(glow, BRASS, TEXT), alpha * fade * (.68f + glow * .3f));
                    poses.popPose();
                }
            }
            walked += delta.length();
            start = end;
        }
    }

    private static void drawTurn(RenderLevelStageEvent event, VertexConsumer out, Turn turn, float alpha) {
        if (alpha < .02f) return;
        var poses = event.getPoseStack();
        Vec3 position = turn.position().subtract(event.getCamera().getPosition());
        poses.pushPose();
        poses.translate(position.x, position.y, position.z);
        poses.mulPose(Axis.YP.rotation((float) Math.atan2(turn.dx(), turn.dz())));
        poses.scale(1.25f, 1.25f, 1.25f);
        chevron(poses, out, TEXT, alpha);
        poses.translate(0, 0, -.49);
        chevron(poses, out, BRASS, alpha);
        poses.popPose();
    }

    /** Two filled wings with a dark keyline remain readable on both light stone and dark wood. */
    private static void chevron(PoseStack poses, VertexConsumer out, int tint, float alpha) {
        for (int side = -1; side <= 1; side += 2) {
            vertex(poses, out, 0, 0, .39, INK, alpha);
            vertex(poses, out, side * .49, 0, -.09, INK, alpha);
            vertex(poses, out, side * .34, 0, -.27, INK, alpha);
            vertex(poses, out, 0, 0, .06, INK, alpha);
            vertex(poses, out, 0, .009, .33, tint, alpha);
            vertex(poses, out, side * .43, .009, -.09, tint, alpha);
            vertex(poses, out, side * .34, .009, -.20, tint, alpha);
            vertex(poses, out, 0, .009, .13, tint, alpha);
        }
    }

    private static void badge(PoseStack poses, VertexConsumer out, Marker marker, boolean active, boolean finished,
                              float alpha, double phase) {
        int[][] shape = silhouette(marker.kind);
        int rim = finished ? SUCCESS : active ? BRASS : color(marker);
        int enamel = active ? FastColor.ARGB32.lerp(.14f, INK, color(marker)) : SURFACE;
        for (int i = 0; i < shape.length; i++) {
            int[] a = shape[i];
            int[] b = shape[(i + 1) % shape.length];
            double ax = a[0] * .1, ay = -a[1] * .1, bx = b[0] * .1, by = -b[1] * .1;
            double shine = active ? Math.max(0, Math.cos(2 * Math.PI * (phase - (double) i / shape.length))) : 0;
            int bevel = FastColor.ARGB32.lerp((float) (.65 * shine * shine), rim, TEXT);
            vertex(poses, out, 0, 0, 0, enamel, alpha);
            vertex(poses, out, ax, ay, 0, enamel, alpha);
            vertex(poses, out, bx, by, 0, enamel, alpha);
            vertex(poses, out, 0, 0, 0, enamel, alpha);
            vertex(poses, out, ax * 1.07, ay * 1.07, 0, INK, alpha);
            vertex(poses, out, bx * 1.07, by * 1.07, 0, INK, alpha);
            vertex(poses, out, bx * .79, by * .79, .025, INK, alpha);
            vertex(poses, out, ax * .79, ay * .79, .025, INK, alpha);
            vertex(poses, out, ax, ay, .04, bevel, alpha);
            vertex(poses, out, bx, by, .04, bevel, alpha);
            vertex(poses, out, bx * .84, by * .84, .04, rim, alpha);
            vertex(poses, out, ax * .84, ay * .84, .04, rim, alpha);
        }
        for (var stroke : glyph(finished ? 7 : marker.icon)) {
            line(poses, out, stroke[0] * .1, -stroke[1] * .1, stroke[2] * .1, -stroke[3] * .1,
                    finished ? SUCCESS : TEXT, alpha);
        }
    }

    private static void vertex(PoseStack poses, VertexConsumer out, double x, double y, double z, int color, float alpha) {
        out.addVertex(poses.last(), (float) x, (float) y, (float) z).setColor(
                (color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, alpha);
    }

    private static void line(PoseStack poses, VertexConsumer out, double ax, double ay,
                             double bx, double by, int color, float alpha) {
        double length = Math.hypot(bx - ax, by - ay);
        double ux = length == 0 ? .06 : (bx - ax) * .06 / length;
        double uy = length == 0 ? 0 : (by - ay) * .06 / length;
        vertex(poses, out, ax - ux - uy, ay - uy + ux, .055, color, alpha);
        vertex(poses, out, ax - ux + uy, ay - uy - ux, .055, color, alpha);
        vertex(poses, out, bx + ux + uy, by + uy - ux, .055, color, alpha);
        vertex(poses, out, bx + ux - uy, by + uy + ux, .055, color, alpha);
    }
}
