package com.example.examplemod.client.journey;

import com.example.examplemod.client.CommunityFeedbackSettings;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.map.MinimapClient;
import com.example.examplemod.client.map.MinimapLayout;
import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import com.example.examplemod.journey.JourneyModel.Marker;
import com.mojang.math.Axis;
import java.util.List;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import static com.example.examplemod.client.journey.JourneyAtlasStyle.*;
import static com.example.examplemod.client.journey.JourneyClient.tr;

/** One steady instruction card for the real walk and the editor's test walk. */
public final class JourneyHud {
    private JourneyHud() {}

    public static void render(RenderGuiEvent.Post event, String completed, long completedAt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.options.hideGui || JourneyRouteEditorScreen.placing() || mc.player.hurtTime > 0
                || mc.player.getHealth() <= 6 || mc.player.isOnFire() || !mc.player.isAlive()) return;

        GuiGraphics g = event.getGuiGraphics();
        long now = Util.getMillis();
        boolean testing = JourneyPlaytest.running();
        if (testing && (JourneyPlaytest.waiting() || JourneyPlaytest.completed())) {
            Component title = tr(JourneyPlaytest.waiting() ? "trial_waiting" : "trial_complete");
            drawCard(g, mc, title, tr("trial_exit"), "", null, 0, 0, true, now);
            return;
        }
        if (testing) {
            var last = JourneyPlaytest.completionMarker();
            if (last != null && now - JourneyPlaytest.completionAt() < 1400)
                toast(g, mc, Component.literal(last.title), now - JourneyPlaytest.completionAt());
        } else if (!completed.isEmpty() && now - completedAt < 1700) {
            toast(g, mc, Component.literal(completed), now - completedAt);
        }

        Marker marker = JourneyClient.displayTarget();
        var focused = JourneyWaypointHint.current(mc, now);
        if (focused != null && !focused.turn() && !focused.isGoal(marker)) {
            JourneyWaypointHint.draw(g, mc, focused, now);
        }
        var player = mc.player;
        var cue = marker == null ? null : JourneyGuide.cue(JourneyClient.displayPath(marker),
                player.level().dimension().location().toString(), player.getX(), player.getY(), player.getZ(), player.getYRot());
        if (testing) {
            var step = JourneyPlaytest.step();
            if (step == null || marker == null) return;
            drawCard(g, mc, Component.literal(step.title()),
                    action(mc, marker, step.type().name(), step.item(), step.count(), true, cue),
                    step.description(), cue, JourneyPlaytest.stepNumber(), JourneyPlaytest.totalSteps(), true, now);
            return;
        }

        if (JourneyClient.hasAtlasGoal()) {
            drawCard(g, mc, marker == null ? tr("navigation_check") : Component.literal(marker.title),
                    marker == null ? Component.empty() : JourneyClient.navigationDetail(marker),
                    "", cue, 0, 0, false, now);
            return;
        }
        if (JourneyClient.paused || JourneyClient.serverGuidanceHidden()) return;
        var quest = currentQuest();
        if (marker == null && quest == null) return;
        CompoundTag objective = currentObjective(quest);
        String name = quest == null ? marker.title : quest.getString("Title");
        String description = quest == null ? "" : quest.getString("Description");
        if (description.isBlank() && marker != null) description = marker.description;
        Component hint = objective == null ? direction(marker, cue)
                : action(mc, marker, objective.getString("Kind"), objective.getString("Target"),
                         objective.getInt("Count"), false, cue);
        int index = 0, total = 0;
        if (quest != null) {
            for (var chain : JourneyClient.chains) {
                if (!chain.getString("Id").equals(JourneyClient.chain)) continue;
                var steps = chain.getList("Steps", Tag.TAG_STRING);
                for (int i = 0; i < steps.size(); i++) {
                    if (steps.getString(i).equals(JourneyClient.activeQuest)) {
                        index = i + 1;
                        total = steps.size();
                        break;
                    }
                }
                break;
            }
        }
        drawCard(g, mc, Component.literal(name), hint, description, cue, index, total, false, now);
    }

    static CompoundTag currentQuest() {
        return JourneyClient.quests.stream().filter(q -> q.getString("Id").equals(JourneyClient.activeQuest))
                .findFirst().orElse(null);
    }

    private static CompoundTag currentObjective(CompoundTag quest) {
        if (quest == null) return null;
        for (var raw : quest.getList("Objectives", Tag.TAG_COMPOUND)) {
            var value = (CompoundTag) raw;
            if (!value.getBoolean("Met")) return value;
        }
        return null;
    }

    static boolean isBlockAction(Marker marker) {
        if (marker == null || marker != JourneyClient.displayTarget()) return false;
        if (JourneyPlaytest.running()) {
            var step = JourneyPlaytest.step();
            return step != null && switch (step.type()) {
                case INTERACT, OPEN_PYLON -> true;
                default -> false;
            };
        }
        if (JourneyClient.hasAtlasGoal()) return false;
        var objective = currentObjective(currentQuest());
        return objective != null && marker.id.equals(objective.getString("Target"))
                && switch (objective.getString("Kind")) {
                    case "INTERACT", "OPEN_PYLON" -> true;
                    default -> false;
                };
    }

    private static Component action(Minecraft mc, Marker marker, String kind, String target, int count,
                                    boolean testing, JourneyGuide.Cue cue) {
        boolean nearby = marker != null && JourneyClient.distance(marker.point) <= marker.radius;
        if (marker != null && cue == null) return direction(marker, null);
        if (kind.equals("ITEM")) {
            if (testing && nearby) return tr("trial_item", itemName(target), count);
            return tr("hud_item", itemName(target), count);
        }
        if (kind.equals("INTERACT") || kind.equals("OPEN_PYLON")) {
            if (nearby && aimingAt(mc, marker)) {
                return tr(kind.equals("OPEN_PYLON") ? "hud_open" : "hud_use", mc.options.keyUse.getTranslatedKeyMessage());
            }
            if (nearby && Math.abs(cue.bearing()) >= 55) return direction(marker, cue);
            if (nearby && cue.meters() <= 5) return tr("hud_aim");
            if (cue != null && !cue.intermediate() && cue.meters() <= 9 && Math.abs(cue.bearing()) < 50)
                return tr(kind.equals("OPEN_PYLON") ? "waypoint_approach_pylon" : "waypoint_approach_block");
        }
        return switch (kind) {
            case "CITY_MEMBER", "SHIPMENT_DELIVERED", "PROJECT_COMPLETED", "ADVANCEMENT" ->
                    tr("objective." + kind.toLowerCase(Locale.ROOT), target, count);
            default -> direction(marker, cue);
        };
    }

    static Component itemName(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key != null && BuiltInRegistries.ITEM.containsKey(key)
                ? BuiltInRegistries.ITEM.get(key).getDescription() : Component.literal(id);
    }

    private static boolean aimingAt(Minecraft mc, Marker marker) {
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return false;
        var pos = hit.getBlockPos();
        return marker.point.x() == pos.getX() && marker.point.y() == pos.getY() && marker.point.z() == pos.getZ();
    }

    private static Component direction(Marker marker, JourneyGuide.Cue cue) {
        if (marker == null) return tr("hud_journal", JourneyClient.JOURNAL.getTranslatedKeyMessage());
        if (cue == null) return tr("dimension", marker.point.dimension());
        if (Math.abs(cue.elevation()) >= 4 && cue.meters() < Math.abs(cue.elevation()) + 8)
            return tr(cue.elevation() > 0 ? "guide.up" : "guide.down");
        var turn = JourneyGuide.classify(cue.bearing());
        if (turn != JourneyGuide.Turn.STRAIGHT) return tr("guide.face." + turn.name().toLowerCase(Locale.ROOT));
        if (cue.intermediate()) return tr("guide.turn." + cue.turn().name().toLowerCase(Locale.ROOT), cue.meters());
        return tr(cue.meters() > 7 ? "guide.ahead" : "waypoint_arrive");
    }

    private static void drawCard(GuiGraphics g, Minecraft mc, Component title, Component hint, String description,
                                 JourneyGuide.Cue cue, int step, int total, boolean testing, long now) {
        var bounds = besideMinimap(g, mc, 258, 8, 84, false);
        int x = bounds.x(), width = bounds.width();
        int inset = cue == null ? 10 : 52;
        int textWidth = width - inset - 10;
        if (textWidth < 40) return;
        var font = mc.font;
        var lines = description.isBlank() ? List.<net.minecraft.util.FormattedCharSequence>of()
                : font.split(Component.literal(description), width - 20);
        int count = Math.min(2, lines.size());
        int height = 55 + (count > 0 ? 4 + count * 11 : 0);
        boolean reduced = JourneyClient.reduced();
        double eased = reveal(now - JourneyClient.displayTargetAt(), reduced);
        int y = 8 - (int) Math.round((1 - eased) * 6);
        panel(g, x, y, width, height);
        if (cue != null) bearing(g, mc, cue, x + 26, y + 20, now, reduced);
        Component key = JourneyClient.JOURNAL.getTranslatedKeyMessage();
        if (textWidth >= 170) key = tr("hud_journal", key);
        Component header = total > 0 ? tr(testing ? "guide.trial" : "guide.step", step, total)
                : tr(testing ? "trial_label" : "guide.destination");
        int tx = x + inset;
        int keyWidth = Math.min(font.width(key) + 10, textWidth / 2);
        int keyX = x + width - 10 - keyWidth;
        drawLine(g, mc, header, tx, y + 8, textWidth - keyWidth - 4, BRASS);
        LogisticsCommunityChrome.badge(g, keyX, y + 6, keyWidth, 13, RAISED);
        drawLine(g, mc, key, keyX + 5, y + 8, keyWidth - 8, TEXT);
        drawLine(g, mc, title, tx, y + 22, textWidth, TEXT);
        drawLine(g, mc, hint, tx, y + 35, textWidth, BRASS);
        if (count > 0) {
            g.fill(x + 10, y + 49, x + width - 10, y + 50, EDGE);
            for (int i = 0; i < count; i++) {
                int row = y + 55 + i * 11;
                if (i == count - 1 && count < lines.size()) {
                    g.enableScissor(x + 10, row, x + width - 20, row + 11);
                    g.drawString(font, lines.get(i), x + 10, row, MUTED, false);
                    g.disableScissor();
                    g.drawString(font, "…", x + width - 18, row, MUTED, false);
                } else g.drawString(font, lines.get(i), x + 10, row, MUTED, false);
            }
        }
        if (total > 0) {
            int length = width - 20;
            int base = y + height - 5;
            for (int i = 0; i < total; i++) {
                int start = x + 10 + length * i / total;
                int end = x + 10 + length * (i + 1) / total - 2;
                g.fill(start, base, end, base + 2, i < step - 1 ? 0xffafcc90 : EDGE);
                if (i == step - 1) g.fill(start, base, start + (int) ((end - start) * eased), base + 2, BRASS);
            }
        }
    }

    private static void bearing(GuiGraphics g, Minecraft mc, JourneyGuide.Cue cue, int x, int y, long now, boolean reduced) {
        LogisticsCommunityChrome.badge(g, x - 15, y - 14, 30, 28, LogisticsCommunityChrome.SIDEBAR);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.mulPose(Axis.ZP.rotationDegrees((float) cue.bearing()));
        if (!reduced) pose.translate(0, -Math.sin(now * .005) * .8, 0);
        for (int row = 0; row <= 13; row++) {
            int edge = row / 2;
            int notch = Math.max(0, row - 9);
            g.fill(-edge, row - 7, 1 - notch, row - 6, BRASS);
            g.fill(notch, row - 7, edge + 1, row - 6, 0xffe7a245);
        }
        pose.popPose();
        var meters = tr("guide.meters", cue.meters());
        int width = mc.font.width(meters);
        g.drawString(mc.font, meters, x - width / 2, y + 16, TEXT, false);
    }

    private static void toast(GuiGraphics g, Minecraft mc, Component title, long age) {
        CommunityFx.load();
        if (CommunityFx.feedback.enabled(CommunityFeedbackSettings.Option.DO_NOT_DISTURB)
                || CommunityFx.feedback.snoozed(System.currentTimeMillis())) return;
        boolean guiding = JourneyClient.showingGuidance();
        int y = (guiding ? 96 : 12) - (int) ((1 - reveal(age, JourneyClient.reduced())) * 4);
        int preferred = guiding && g.guiHeight() < 285 ? g.guiWidth() / 2 - 26 : 244;
        var bounds = besideMinimap(g, mc, preferred, y, 30, false);
        int x = bounds.x(), width = bounds.width();
        panel(g, x, y, width, 30);
        for (var segment : glyph(7)) {
            line(g, x + 15 + segment[0], y + 15 + segment[1], x + 15 + segment[2], y + 15 + segment[3], 0xffafcc90);
        }
        drawLine(g, mc, title, x + 27, y + 11, width - 35, TEXT);
    }

    record Bounds(int x, int width) {}

    static Bounds besideMinimap(GuiGraphics graphics, Minecraft client, int preferredWidth,
                                        int top, int height, boolean centered) {
        int left = 12, right = graphics.guiWidth() - 12;
        var settings = MinimapClient.settings();
        if (settings.enabled && !client.getDebugOverlay().showDebugScreen()) {
            var view = MinimapLayout.view(graphics.guiWidth(), graphics.guiHeight(), settings.size, settings.corner);
            if (view.size() >= 64 && top < view.frameY() + view.frameHeight() && top + height > view.frameY()) {
                if (settings.corner == 0) right = Math.min(right, view.frameX() - 4);
                else left = Math.max(left, view.frameX() + view.frameWidth() + 4);
            }
        }
        int width = Math.min(preferredWidth, Math.max(1, right - left));
        return new Bounds(centered ? left + (right - left - width) / 2 : left, width);
    }

    private static void drawLine(GuiGraphics g, Minecraft mc, Component text, int x, int y, int width, int color) {
        String value = text.getString();
        if (mc.font.width(value) > width)
            value = mc.font.plainSubstrByWidth(value, Math.max(1, width - mc.font.width("…"))) + "…";
        g.drawString(mc.font, value, x, y, color, false);
    }
}
