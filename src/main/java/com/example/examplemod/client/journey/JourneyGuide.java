package com.example.examplemod.client.journey;

import com.example.examplemod.journey.JourneyModel.Marker;
import com.example.examplemod.journey.JourneyModel.Point;
import java.util.List;

/** Client-side directions. Waypoints are navigation aids, never completion conditions. */
public final class JourneyGuide {
    private JourneyGuide() {}

    public enum Turn { STRAIGHT, LEFT, RIGHT, BACK }
    public record Cue(double bearing, int meters, int elevation, boolean intermediate, Turn turn) {}

    /** Keep the author's order. Rejoin a later leg after a missed corner or reconnect only when
     * actually on it, including height. Prefer the earliest matching leg on crossing streets. */
    public static int advance(Marker marker, int current, String dimension, double x, double y, double z) {
        var route = marker.route;
        int end = route.size();
        int at = Math.clamp(current, 0, end);
        if (at == end || !marker.point.dimension().equals(dimension)) return at;
        if (marker.point.distance(dimension, x, y, z) <= Math.min(marker.radius, 3)) return end;
        for (int i = at; i < end; i++) {
            Point a = route.get(i);
            Point b = i + 1 == end ? marker.point : route.get(i + 1);
            if (!a.dimension().equals(dimension) || !b.dimension().equals(dimension)) break;
            if (a.distance(dimension, x, y, z) <= 3) {
                at = i + 1;
                continue;
            }
            double dx = b.x() - a.x(), dy = b.y() - a.y(), dz = b.z() - a.z();
            double lengthSquared = dx * dx + dy * dy + dz * dz;
            if (lengthSquared < 1) continue;
            double px = x - a.x() - .5, py = y - a.y(), pz = z - a.z() - .5;
            double t = (px * dx + py * dy + pz * dz) / lengthSquared;
            if (t <= 0 || t >= 1) continue;
            double lateral = Math.hypot(px - t * dx, pz - t * dz);
            if (lateral <= 2 && Math.abs(py - t * dy) <= 1.5) {
                return b.distance(dimension, x, y, z) <= 3 ? Math.min(i + 2, end) : i + 1;
            }
        }
        return at;
    }

    /** Positive angles are clockwise, in Minecraft yaw coordinates. */
    public static Cue cue(List<Point> path, String dimension, double x, double y, double z, float yaw) {
        if (path.isEmpty()) return null;
        Point first = path.getFirst();
        if (!first.dimension().equals(dimension)) return null;
        double dx = first.x() + .5 - x, dz = first.z() + .5 - z;
        double heading = Math.toDegrees(Math.atan2(-dx, dz));
        double bearing = Math.hypot(dx, dz) < .3 ? 0 : wrap(heading - yaw);
        Turn turn = Turn.STRAIGHT;
        if (path.size() > 1) {
            var next = path.get(1);
            double forwardX = next.x() - first.x(), forwardZ = next.z() - first.z();
            if (Math.hypot(forwardX, forwardZ) >= 1) {
                turn = classify(wrap(Math.toDegrees(Math.atan2(-forwardX, forwardZ)) - heading));
            }
        }
        return new Cue(bearing, (int) Math.ceil(first.distance(dimension, x, y, z)),
                first.y() - (int) Math.floor(y), path.size() > 1, turn);
    }

    public static Turn classify(double degrees) {
        if (Math.abs(degrees) < 28) return Turn.STRAIGHT;
        if (Math.abs(degrees) >= 150) return Turn.BACK;
        return degrees > 0 ? Turn.RIGHT : Turn.LEFT;
    }

    private static double wrap(double angle) {
        return angle - 360 * Math.floor((angle + 180) / 360);
    }
}
