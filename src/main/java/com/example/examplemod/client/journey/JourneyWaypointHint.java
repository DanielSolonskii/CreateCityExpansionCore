package com.example.examplemod.client.journey;

import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector4f;
import com.example.examplemod.journey.JourneyModel.Marker;
import com.example.examplemod.journey.JourneyModel.Point;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static com.example.examplemod.client.journey.JourneyAtlasStyle.*;

/** Context card for a visible world sign, using the same candidates as the world renderer. */
final class JourneyWaypointHint {
    private static final double LOOK_RANGE = 24;
    private static float anchorX;
    private static float anchorY;
    private static final double LOOK_ALIGNMENT = .994;
    private static WeakReference<ClientLevel> level = new WeakReference<>(null);
    private static Focus focus;
    private static long lastFrame;
    private static long appearedAt;

    private JourneyWaypointHint() {}

    record Focus(Marker marker, Point point, boolean turn, double distance) {
        boolean isGoal(Marker active) { return !turn && marker == active; }
    }

    private record Candidate(Focus focus, Vec3 anchor, double score, boolean hit) {}

    static Focus capture(Minecraft client, RenderLevelStageEvent event, List<Marker> markers,
                         Marker target, JourneyWorldRenderer.Turn turn) {
        var camera = event.getCamera();
        Vec3 eye = camera.getPosition();
        var cameraForward = camera.getLookVector();
        Vec3 forward = new Vec3(cameraForward.x(), cameraForward.y(), cameraForward.z());
        var candidates = new ArrayList<Candidate>();
        for (Marker marker : markers) {
            addCandidate(client, candidates, eye, forward, marker, marker.point,
                    JourneyWorldRenderer.signPosition(marker.point), false, marker == target);
        }
        if (turn != null) {
            addCandidate(client, candidates, eye, forward, target, turn.point(), turn.position(), true, true);
        }
        candidates.sort(Comparator.comparingDouble(Candidate::score).reversed());
        Focus next = null;
        for (Candidate candidate : candidates) {
            if (candidate.hit() || unobstructed(client, eye, candidate)) {
                Vec3 relative = candidate.anchor().subtract(eye);
                var clip = new Vector4f((float) relative.x, (float) relative.y, (float) relative.z, 1)
                        .mul(event.getModelViewMatrix()).mul(event.getProjectionMatrix());
                if (clip.w <= 0 || Math.abs(clip.x) > clip.w || Math.abs(clip.y) > clip.w
                        || Math.abs(clip.z) > clip.w) continue;
                anchorX = (1 + clip.x / clip.w) * .5f;
                anchorY = (1 - clip.y / clip.w) * .5f;
                next = candidate.focus();
                break;
            }
        }
        long now = Util.getMillis();
        if (next != null && (level.get() != client.level || focus == null || !samePoint(focus, next) || now - lastFrame > 250)) {
            appearedAt = now;
        }
        if (level.get() != client.level) level = new WeakReference<>(client.level);
        focus = next;
        lastFrame = now;
        return next;
    }

    static Focus current(Minecraft client, long now) {
        return level.get() == client.level && now - lastFrame <= 250 ? focus : null;
    }

    private static boolean samePoint(Focus previous, Focus next) {
        return previous.turn() == next.turn() && previous.marker().id.equals(next.marker().id)
                && previous.point().equals(next.point());
    }

    private static void addCandidate(Minecraft client, List<Candidate> candidates, Vec3 eye, Vec3 forward,
                                     Marker marker, Point point, Vec3 anchor, boolean turn, boolean current) {
        double distance = JourneyClient.distance(point);
        if (distance > LOOK_RANGE) return;
        Vec3 offset = anchor.subtract(eye);
        double aim = forward.dot(offset.normalize());
        boolean hit = !turn && client.hitResult instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK
                && atPoint(block.getBlockPos(), point);
        if (!hit && aim < LOOK_ALIGNMENT) return;

        // A direct block hit takes precedence. A turn at the same spot as its goal is the next useful cue.
        double score = hit ? 1000 : 100 + aim * 8;
        score += (current ? .25 : 0) + (turn ? .10 : 0) - distance * .10;
        candidates.add(new Candidate(new Focus(marker, point, turn, distance), anchor, score, hit));
    }

    private static boolean unobstructed(Minecraft client, Vec3 eye, Candidate candidate) {
        var ray = client.level.clip(new ClipContext(eye, candidate.anchor(), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, client.player));
        return ray.getType() == HitResult.Type.MISS || atPoint(ray.getBlockPos(), candidate.focus().point());
    }

    private static boolean atPoint(BlockPos pos, Point point) {
        return pos.getX() == point.x() && pos.getY() == point.y() && pos.getZ() == point.z();
    }

    static void draw(GuiGraphics g, Minecraft client, Focus focused, long now) {
        var font = client.font;
        Marker marker = focused.marker();
        Component caption = JourneyClient.tr("waypoint_place", (int) Math.ceil(focused.distance()));
        int anchor = Math.round(anchorY * g.guiHeight());
        var bounds = JourneyHud.besideMinimap(g, client, g.guiWidth(), Math.max(4, anchor - 83), 74, false);
        int width = Math.min(bounds.width(), 204);
        int x = Math.clamp(Math.round(anchorX * g.guiWidth()) - width / 2, bounds.x(), bounds.x() + bounds.width() - width);
        List<FormattedCharSequence> lines = marker.description.isBlank() ? List.of()
                : font.split(Component.literal(marker.description), width - 20);
        int count = Math.min(2, lines.size());
        int height = 35 + count * 11;
        int lift = (int) (4 * (1 - reveal(now - appearedAt, JourneyClient.reduced())));
        int y = Math.max(4, anchor - 17 - height + lift);
        if (JourneyClient.showingGuidance() && y < 94) return;
        panel(g, x, y, width, height);
        for (var stroke : glyph(marker.icon)) {
            line(g, x + 15 + stroke[0], y + 16 + stroke[1], x + 15 + stroke[2], y + 16 + stroke[3], BRASS);
        }
        g.drawString(font, font.plainSubstrByWidth(caption.getString(), width - 35), x + 27, y + 7, BRASS, false);
        g.drawString(font, font.plainSubstrByWidth(marker.title, width - 35), x + 27, y + 19, TEXT, false);
        for (int i = 0; i < count; i++) g.drawString(font, lines.get(i), x + 10, y + 32 + i * 11, MUTED, false);
    }
}
