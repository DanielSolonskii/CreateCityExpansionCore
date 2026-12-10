package com.example.examplemod.client.screen;

import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.CityWorldMapSession;
import com.example.examplemod.client.CommunityFx;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.Util;

public final class OnboardingWelcomeScreen extends Screen {
    private int x, y, w, h;
    private final long opened = Util.getMillis();

    public OnboardingWelcomeScreen() { super(text("welcome_title")); }

    private static Component text(String key) {
        return Component.translatable("gui.createcityexpansioncore.onboarding." + key);
    }

    @Override protected void init() {
        CommunityFx.load();
        w = Math.min(296, width - 20);
        x = (width - w) / 2;
        h = 130 + font.wordWrapHeight(text("welcome_body"), w - 28);
        y = (height - h) / 2;
        int row = y + h - 85;
        addRenderableWidget(new GuideButton(x+12,row,w-24,22,text("open_atlas"),GuideButton.Symbol.MAP,()-> {
            CityPublicDirectory.open(null);
            minecraft.setScreen(new PolishedWorldMapScreen(CityWorldMapSession.INSTANCE));
        }));
        addRenderableWidget(new GuideButton(x+12,row+26,w-24,22,
                Component.translatable("gui.createcityexpansioncore.knowledge.title"),GuideButton.Symbol.BOOK,
                () -> {
                    if (com.example.examplemod.knowledge.KnowledgeSyncClient.allowOpen())
                        minecraft.setScreen(new KnowledgeBaseScreen(this, null, KnowledgeHomeScreen.Topic.FIRST_STEPS));
                }));
        addRenderableWidget(new GuideButton(x+12,row+52,w-24,22,text("play"),GuideButton.Symbol.PLAY,this::onClose));
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0,0,width,height,0x80090e10);
        GuideButton.panel(g,x,y,w,h);
        int lift = Mth.floor(5 * (1 - CommunityFx.ease((Util.getMillis()-opened)/200d)));
        SocialHubIcons.Icon.CITY.draw(g,x+12,y+10+lift,true,0);
        g.drawString(font,title,x+35,y+14+lift,WorldMapChrome.ACCENT,false);
        g.drawWordWrap(font,text("welcome_body"),x+14,y+32+lift,w-28,WorldMapChrome.TEXT);
        for (var widget : renderables) widget.render(g,mx,my,partial);
    }

    @Override public boolean isPauseScreen() { return false; }
}
