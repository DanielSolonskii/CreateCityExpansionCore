package com.example.examplemod.client.screen;

import com.example.examplemod.client.OnboardingClient;
import com.example.examplemod.client.WarHud;
import com.example.examplemod.city.CityGazette.Article;
import com.example.examplemod.network.NewsNetwork;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class ReleaseNewsClient {
    private static ReleaseNews pending;
    private static ReleaseNews release;
    private static NewsNetwork.Issue edition;
    private static boolean showAtLogin, opened;

    private ReleaseNewsClient() {}

    @SubscribeEvent
    public static void login(ClientPlayerNetworkEvent.LoggingIn event) {
        reset();
        var mc = Minecraft.getInstance();
        try {
            var issue = ReleaseNews.load();
            if (!issue.id().isEmpty()) release = issue;
            if (issue.unread(mc.gameDirectory.toPath(), event.getPlayer().getUUID(), mc.hasSingleplayerServer()))
                pending = issue;
        } catch (IOException | RuntimeException error) {
            LogUtils.getLogger().warn("Skipping unreadable CCEC release news", error);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    private static void reset() {
        pending = null;
        release = null;
        edition = null;
        opened = false;
        showAtLogin = false;
    }

    public static void receive(NewsNetwork.Issue issue) {
        // Only the first server snapshot is allowed to raise a window. Later issues just change the badge.
        if (edition == null) showAtLogin = shouldOpen(issue, Minecraft.getInstance().hasSingleplayerServer(), pending != null);
        edition = issue;
    }

    static boolean shouldOpen(NewsNetwork.Issue issue, boolean singleplayer, boolean unreadRelease) {
        // Give the one-time patch notes the login slot. The newspaper keeps its unread badge.
        return !singleplayer && !unreadRelease && issue.unread() > 0;
    }

    static boolean available() { return edition != null; }
    static Article manifesto(UUID war) { return edition == null ? null : edition.manifesto(war); }
    static int unread() { return (edition == null ? 0 : edition.unread()) + (pending == null ? 0 : 1); }

    static void openNewspaper(Screen parent) {
        if (edition == null) return;
        showAtLogin = false;
        opened = true;
        Minecraft.getInstance().setScreen(new CommunityNewsScreen(parent,edition,release,pending!=null));
    }

    static void read(NewsNetwork.Issue displayed, boolean readRelease) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null || edition == null) return;
        if (displayed.latest() > edition.read() && displayed.latest() <= edition.latest()
                && mc.getConnection().hasChannel(NewsNetwork.Read.TYPE)) {
            PacketDistributor.sendToServer(new NewsNetwork.Read(displayed.latest()));
            edition = new NewsNetwork.Issue(displayed.latest(),edition.articles());
        }
        if (readRelease && pending != null) {
            acknowledge(pending);
            pending = null;
        }
    }

    private static void acknowledge(ReleaseNews issue) {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return;
        try {
            issue.acknowledge(mc.gameDirectory.toPath(), mc.player.getUUID());
        } catch (IOException | SecurityException error) {
            LogUtils.getLogger().warn("Could not save CCEC news acknowledgement", error);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (opened || pending == null && !showAtLogin) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        // Wait for the CCEC server's initial state. Never replace another login screen or overlay.
        if (player == null || mc.level == null || mc.getConnection() == null || !OnboardingClient.stateReady()
                || player.tickCount < 40 || mc.screen != null || mc.getOverlay() != null
                || mc.getCameraEntity() != player || mc.options.hideGui || player.isSpectator()
                || !player.onGround() || unsafe(mc)) return;

        if (showAtLogin && edition != null && edition.unread() > 0) {
            openNewspaper(null);
            return;
        }
        showAtLogin = false;
        if (pending == null) return;
        if (edition == null && mc.getConnection().hasChannel(NewsNetwork.Issue.TYPE) && player.tickCount < 120) return;
        var issue = pending;
        opened = true;
        mc.setScreen(new ReleaseNewsScreen(issue, () -> {
            acknowledge(issue);
            pending = null;
        }));
    }

    static boolean unsafe(Minecraft mc) {
        var player = mc.player;
        return player == null || player.isDeadOrDying() || player.hurtTime > 0
                || player.isOnFire() || player.getAirSupply() < 250 || WarHud.deferTips();
    }
}
