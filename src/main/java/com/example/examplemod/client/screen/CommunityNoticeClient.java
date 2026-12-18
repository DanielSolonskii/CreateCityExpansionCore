package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.network.CommunityNoticePayload;
import com.mojang.math.Axis;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import static com.example.examplemod.client.screen.WorldMapChrome.*;

@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class CommunityNoticeClient {
    private static final String HUB = "gui.createcityexpansioncore.hub.";
    private static final int GOLD = 0xffffce83, BLUE = 0xff92d9ea;
    private static final NotificationQueue<Notice> queue = new NotificationQueue<>();
    private static long lastBell = -1000;
    private record Notice(Component title, Component detail, int color, boolean project, boolean bank) {}
    private CommunityNoticeClient() {}

    private static void post(String key, Notice notice, String sound) {
        CommunityFx.load();
        if (Minecraft.getInstance().player == null) return;
        SocialHubScreen.noticeReceived();
        if (!CommunityFx.feedback.banners(notice.project, System.currentTimeMillis())) return;
        lastBell = Util.getMillis();
        if (queue.offer(key, notice, lastBell) && sound != null) CommunityFx.sound(sound);
    }

    static void bank(Component title, String detail, int color, String sound) {
        post(null, new Notice(title, Component.literal(detail), color, false, true), sound);
    }

    static void clearBank() { queue.removeIf(Notice::bank); }

    public static void city(Component title, Component detail) {
        post(null, new Notice(title, detail, GOLD, false, false), "invite");
    }

    public static void board(net.minecraft.nbt.CompoundTag data) {
        var id = net.minecraft.resources.ResourceLocation.tryParse(data.getString("Item"));
        if (id == null) return;
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id);
        var name = data.getString("BoardReminder");
        var title = name.isBlank() ? Component.translatable("block.createcityexpansioncore.project_board") : Component.literal(name);
        post("board:" + name + ":" + id, new Notice(Component.translatable("board.ccec.supply_notice", title),
                Component.translatable("board.ccec.supply_line", item.getDescription(), data.getInt("Payable"),
                        data.getLong("Price")), GOLD, true, false), "map_event");
    }

    public static void accept(CommunityNoticePayload packet) {
        String kind = switch (packet.kind()) {
            case "new_message" -> "message";
            case "new_request" -> "friend_request";
            case "accepted" -> "friend_accepted";
            default -> packet.kind();
        };
        UUID id = packet.peer();
        if (kind.equals("login")) {
            post("login", new Notice(Component.translatable(HUB + "section.inbox"),
                    Component.translatable(HUB + "social_pending", packet.name()), GOLD, false, false), "invite");
            return;
        }
        boolean room = kind.equals("group_message") || kind.equals("alliance_message");
        boolean message = room || kind.equals("message");
        boolean person = kind.startsWith("friend_") || kind.equals("message");
        if (person && CommunityFx.muted(id) || kind.equals("message") && SocialScreen.reading(id)
                || room && SocialScreen.readingRoom(id, kind.equals("alliance_message"))) return;
        var detail = Component.literal(person ? ClientPlayerNames.display(id, packet.name()) : packet.name());
        post(message ? kind + ":" + id : null,
                new Notice(Component.translatable(HUB + "event." + kind), detail, message ? BLUE : GOLD, false, false),
                message ? "message" : "invite");
    }

    public static void project(UUID event, boolean attention) {
        CommunityFx.load();
        if (Minecraft.getInstance().player == null || !CommunityFx.feedback.projectNotice(event, System.currentTimeMillis())) return;
        post(null, new Notice(Component.translatable(HUB + (attention ? "project_attention" : "project_notice")),
                Component.translatable(HUB + "inbox_group.projects"), attention ? GOLD : BLUE, true, false),
                attention ? "map_warning" : "map_event");
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        queue.clear();
        lastBell = -1000;
        CommunityFx.feedback.resetSession();
    }

    @SubscribeEvent public static void render(RenderGuiEvent.Post event) {
        if (Minecraft.getInstance().screen == null) draw(event.getGuiGraphics());
    }

    @SubscribeEvent public static void screen(ScreenEvent.Render.Post event) {
        draw(event.getGuiGraphics());
    }

    static float swing(long age) {
        if (CommunityFx.reduced || age < 0 || age >= 800) return 0;
        return (float) (28 * Math.sin(age * Math.PI / 120) * Math.pow(1 - age / 800.0, 2));
    }

    static float bellAngle() { return swing(Util.getMillis() - lastBell); }

    private static void draw(GuiGraphics g) {
        if (queue.size() == 0) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null) { queue.clear(); return; }
        long now = Util.getMillis(), wall = System.currentTimeMillis();
        queue.advance(now, n -> CommunityFx.feedback.banners(n.project, wall));
        if (mc.options.hideGui) return;
        int right = mc.getWindow().getGuiScaledWidth() - 8;
        int width = Math.min(244, right - 8);
        if (width < 90) return;
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, 500);
            for (int i = 0; i < queue.size(); i++) {
                var card = queue.get(i);
                long age = now - card.shown();
                float t = CommunityFx.ease(Math.min(age, NotificationQueue.LIFE - age) / 240.0);
                int x = right - width + Math.round((1 - t) * (width + 9));
                int y = (mc.screen == null ? 40 : 7) + i * 49;
                drawCard(g, card, x, y, width, age, now);
            }
        } finally { g.pose().popPose(); }
    }

    private static void drawCard(GuiGraphics g, NotificationQueue.Card<Notice> card, int x, int y, int w, long age, long now) {
        var n = card.value();
        var font = Minecraft.getInstance().font;
        rounded(g, x, y + 3, w, 44, 6, 0x66000000);
        rounded(g, x, y, w, 44, 6, 0xff635541);
        rounded(g, x + 1, y + 1, w - 2, 42, 5, 0xff25231f);
        rounded(g, x + 8, y + 8, 27, 27, 7, 0xff413629);
        g.pose().pushPose();
        try {
            g.pose().translate(x + 21, y + 16, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(swing(now - card.pulse())));
            SocialHubIcons.Icon.NOTIFICATIONS.draw(g, -8, -3, true, 0);
        } finally { g.pose().popPose(); }
        rounded(g, x + 28, y + 8, 5, 5, 2, n.color);
        int reserve = 0;
        if (card.count() > 1) {
            String count = card.count() > 99 ? "99+" : "×" + card.count();
            reserve = font.width(count) + 13;
            rounded(g, x + w - reserve - 5, y + 6, reserve - 3, 14, 4, 0xff493d2d);
            g.drawString(font, count, x + w - reserve, y + 9, GOLD, false);
        }
        g.drawString(font, fit(font, n.title, w - 51 - reserve), x + 42, y + 9, TEXT, false);
        g.drawString(font, fit(font, n.detail, w - 51), x + 42, y + 24, n.color, false);
        if (!CommunityFx.reduced) {
            int length = (int) ((w - 16) * (1 - age / (double) NotificationQueue.LIFE));
            g.fill(x + 8, y + 41, x + 8 + length, y + 43, n.color);
        }
    }
}
