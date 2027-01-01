package com.example.examplemod.client.screen;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.auth.PlayerDisplayNames;
import com.example.examplemod.client.LauncherGoal;
import com.example.examplemod.client.MenuProfile;
import com.example.examplemod.client.OnboardingKeys;
import com.example.examplemod.client.journey.JourneyClient;
import net.minecraft.Util;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID, value = Dist.CLIENT)
public final class CityTitleScreen extends TitleScreen {
    private static final ResourceLocation CITY = ResourceLocation.fromNamespaceAndPath(
            CreateCityExpansionCore.MODID, "textures/gui/industrial_city.png");
    private static final int GOLD = 0xffffb568;
    private final long start = Util.getMillis();
    private int left, top, center;
    private MenuProfile.Summary profile;
    private String playerLabel;
    private final List<FormattedCharSequence> shortcuts = new ArrayList<>();

    @SubscribeEvent
    public static void open(net.neoforged.neoforge.client.event.ScreenEvent.Opening event) {
        if (event.getNewScreen() instanceof TitleScreen title && title.getClass() == TitleScreen.class
                && !Minecraft.getInstance().isDemo()) {
            event.setNewScreen(new CityTitleScreen());
        }
    }

    @Override
    protected void init() {
        left = Math.max(128, width / 4);
        center = Math.min(88, left / 2 - 5);
        profile = MenuProfile.summary();
        var user = minecraft.getUser();
        playerLabel = PlayerDisplayNames.orElse(user.getProfileId(), user.getName(),
                Component.translatable("gui.createcityexpansioncore.menu.welcome").getString());
        shortcuts.clear();
        int textWidth = Math.min(76, center - 5) * 2 - 6;
        var goal = LauncherGoal.SELECTED;
        if (goal != null) {
            shortcuts.addAll(font.split(goal.title(), textWidth));
            shortcuts.addAll(font.split(goal.instruction(true), textWidth));
        } else if (profile.residents().isEmpty()) {
            if (!OnboardingKeys.HELP.isUnbound()) shortcuts.addAll(font.split(Component.translatable(
                    "gui.createcityexpansioncore.menu.first_steps", OnboardingKeys.HELP.getTranslatedKeyMessage()), textWidth));
            if (!JourneyClient.JOURNAL.isUnbound()) shortcuts.addAll(font.split(Component.translatable(
                    "gui.createcityexpansioncore.menu.journal", JourneyClient.JOURNAL.getTranslatedKeyMessage()), textWidth));
        }
        int size = Math.min(108, height / 3);
        var player = new PlayerSkinWidget(80, size, minecraft.getEntityModels(), MenuProfile.skin());
        player.setPosition(center - 40, 45);
        addRenderableWidget(player);
        top = height / 2 - 37;
        row(0, Component.translatable("gui.createcityexpansioncore.menu.join"), b -> joinServer()).active = minecraft.allowsMultiplayer();
        row(1, Component.translatable("menu.singleplayer"), b -> minecraft.setScreen(new SelectWorldScreen(this)));
        row(2, Component.translatable("menu.multiplayer"), b -> minecraft.setScreen(
                minecraft.options.skipMultiplayerWarning ? new JoinMultiplayerScreen(this) : new SafetyScreen(this)))
                .active = minecraft.allowsMultiplayer();
        row(3, Component.translatable("menu.options"), b -> minecraft.setScreen(new OptionsScreen(this, minecraft.options)));
        row(4, Component.translatable("menu.quit"), b -> minecraft.stop());
    }

    private void joinServer() {
        String host = System.getProperty("recreated.game.tlsHost", "");
        int port = Integer.getInteger("recreated.game.tlsPort", 0);
        if (host.isBlank() || port < 1 || port > 65535) {
            minecraft.setScreen(new net.minecraft.client.gui.screens.AlertScreen(
                    () -> minecraft.setScreen(this), Component.literal("RE:CREATED"),
                    Component.translatable("gui.createcityexpansioncore.menu.launcher_required")));
            return;
        }
        var server = new ServerData("RE:CREATED", host + ":" + port, ServerData.Type.OTHER);
        ConnectScreen.startConnecting(this, minecraft, ServerAddress.parseString(server.ip), server, false, null);
    }

    private Button row(int index, Component label, Button.OnPress action) {
        return addRenderableWidget(new CityButton(index, label, action));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        double seconds = (Util.getMillis() - start) / 1000.0;
        double scale = Math.max(width / 1672.0, height / 941.0) * 1.06;
        int w = (int)Math.ceil(1672 * scale), h = (int)Math.ceil(941 * scale);
        g.pose().pushPose();
        g.pose().translate((width - w) * .5 + width * .022 * Math.sin(seconds * .16),
                (height - h) * .5 + height * .018 * Math.sin(seconds * .23), 0);
        g.blit(CITY, 0, 0, 0, 0, w, h, w, h);
        g.pose().popPose();
        g.fillGradient(0, 0, width, height, 0x30070910, 0x09070910);
        g.fillGradient(0, height * 2 / 3, width, height, 0, 0xbc070910);
        g.fill(left - 10, top - 56, left + 170, top + 126, 0xc5111012);
        g.fill(left - 10, top - 56, left + 170, top - 55, 0xffb77c45);
        for (int i = 0; i < 32; i++) {
            double phase = (seconds * (.05 + i % 4 * .014) + i * .618) % 1;
            int x = (int)(left + 174 + (width - left - 174) * ((i * .38197) % 1) + 6 * Math.sin(seconds + i));
            int y = (int)(height * (1 - phase));
            int alpha = (int)(190 * Math.sin(Math.PI * phase));
            g.fill(x, y, x + 1, y + 1, alpha << 24 | 0xffb568);
        }
        g.pose().pushPose();
        g.pose().translate(left, top - 43 + 6 * Math.exp(-seconds * 8), 0);
        g.pose().scale(2, 2, 1);
        g.drawString(font, "RE", 0, 0, 0xfff9eee0);
        g.drawString(font, ":", font.width("RE"), 0, GOLD);
        g.drawString(font, "CREATED", font.width("RE:"), 0, 0xfff9eee0);
        g.pose().popPose();
        int half = Math.min(76, center - 5);
        g.fill(center - half, 12, center + half, 40, 0xc5111012);
        g.drawCenteredString(font, font.plainSubstrByWidth(playerLabel, half * 2 - 6), center,
                profile.city().isEmpty() ? 22 : 16, 0xfffff1df);
        if (!profile.city().isEmpty())
            g.drawCenteredString(font, font.plainSubstrByWidth(profile.city(), half * 2 - 6), center, 28, GOLD);
        int statsY = 49 + Math.min(108, height / 3);
        if (!profile.residents().isEmpty()) {
            g.fill(center - half, statsY, center + half, statsY + 18, 0xc5111012);
            g.drawCenteredString(font, Component.translatable("gui.createcityexpansioncore.menu.residents", profile.residents()),
                    center, statsY + 5, 0xffffe2bf);
            statsY += 22;
        }
        if (!shortcuts.isEmpty()) {
            g.fill(center - half, statsY, center + half, statsY + 18 + shortcuts.size() * 12, 0xc5111012);
            g.drawCenteredString(font, Component.translatable("gui.createcityexpansioncore.menu.in_game"), center, statsY + 5, GOLD);
            for (int i = 0; i < shortcuts.size(); i++)
                g.drawCenteredString(font, shortcuts.get(i), center, statsY + 17 + 12 * i, 0xffffe2bf);
        }

        if (!profile.balance().isEmpty()) {
            int right = width - 12;
            int balanceWidth = Math.max(84, font.width(profile.balance()) + 20);
            boolean compact = top - 56 < 44 && right - balanceWidth < left + 174;
            int y = compact ? 4 : 12;
            int bottom = compact ? 22 : 40;
            g.fill(right - balanceWidth, y, right, bottom, 0xe0111012);
            g.fill(right - 2, y, right, bottom, GOLD);
            if (!compact) g.drawString(font, Component.translatable("gui.createcityexpansioncore.menu.balance"), right - balanceWidth + 8, 16, 0xffe6d5be);
            g.drawString(font, profile.balance(), right - font.width(profile.balance()) - 9, bottom - 12, GOLD);
        }
        g.fill(left, top - 13, left + 160, top - 12, 0x88936343);
        for (var widget : renderables) widget.render(g, mx, my, partialTick);
    }

    private final class CityButton extends Button {
        private final int index;
        private long last = Util.getMillis();
        private float hover;

        CityButton(int index, Component text, OnPress action) {
            super(left, top + index * 24, 160, 20, text, action, DEFAULT_NARRATION);
            this.index = index;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float partialTick) {
            long now = Util.getMillis();
            float target = active && isHoveredOrFocused() ? 1 : 0;
            hover += (target - hover) * (1 - (float)Math.exp((last - now) / 75.0));
            last = now;
            int x = getX(), y = getY();
            boolean primary = index == 0 && active;
            g.fill(x, y, x + width, y + height, primary ? GOLD : 0xff302a28);
            g.fill(x, y, x + width, y + height, (int)(hover * 52) << 24 | 0xffd091);
            g.fill(x, y, x + 2, y + height, primary ? 0xffffdfaa : 0xff936343);
            int ink = !active ? 0xff99928d : primary ? 0xff261709 : 0xfffff1df;
            var font = CityTitleScreen.this.font;
            g.drawString(font, font.plainSubstrByWidth(getMessage().getString(), width - 32), x + 9 + (int)(hover * 4), y + 6, ink, false);
            if (primary || hover > .2f) g.drawString(font, ">", x + width - 13, y + 6, ink, false);
        }
    }
}
