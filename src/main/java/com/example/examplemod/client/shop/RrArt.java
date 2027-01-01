package com.example.examplemod.client.shop;

import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import com.example.examplemod.shop.RrProduct;
import java.util.EnumMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

final class RrArt {
    static final int PANEL = 0xff26282c, WELL = 0xff191b1f, RAISED = 0xff32353b, EDGE = 0xff4d5158;
    static final int SILVER = 0xffdae2eb, MUTED = 0xffb3bbc4, TEXT = LogisticsCommunityChrome.TEXT;
    static final int GOLD = LogisticsCommunityChrome.ACCENT;
    private static final ResourceLocation TOKEN = texture("token");
    private static final EnumMap<RrProduct, ResourceLocation> ICONS = new EnumMap<>(RrProduct.class);
    static {
        for (var item : RrProduct.CATALOG) ICONS.put(item, texture(item.key));
    }

    private static ResourceLocation texture(String key) {
        return ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "textures/gui/rr/" + key + ".png");
    }

    static void tile(GuiGraphics g, int x, int y, int w, int h, int border, int fill) {
        LogisticsCommunityChrome.badge(g, x, y, w, h, border);
        LogisticsCommunityChrome.badge(g, x+1, y+1, w-2, h-2, fill);
    }

    static void token(GuiGraphics g, int x, int y) { g.blit(TOKEN, x, y, 0, 0, 16, 16, 16, 16); }

    static void icon(GuiGraphics g, RrProduct item, int cx, int cy, int size) {
        g.blit(ICONS.get(item), cx-size/2, cy-size/2, size, size, 0, 0, 16, 16, 16, 16);
    }

    static int tint(RrProduct item) {
        return switch (item) {
            case BEETLE, SPARKS -> 0xffffbd62;
            case MOTH -> 0xffbaa1f6;
            case FROST -> 0xff8adcef;
            case CONFETTI -> 0xffffda80;
            case HEARTS -> 0xffff8c99;
            case WINGS, HALO, STEAM -> 0xff9edaf1;
            case CLOCK -> 0xffffaf57;
            case GAUGE, RAINBOW -> 0xff7ee8b7;
            case STAR, HELIX -> 0xffd294fe;
            case ORBIT -> 0xff76eaff;
            case FIREFLIES -> 0xffedee86;
            case BLOSSOM -> 0xffffa7bc;
        };
    }

    static void stage(GuiGraphics g, int x, int y, int w, int h, RrProduct item) {
        int color = tint(item) & 0xffffff;
        g.fillGradient(x, y, x+w, y+h, 0xff1d2025, 0xff30343b);
        for (int i = x+7; i < x+w-5; i+=10) {
            for (int j = y+6; j < y+h-5; j+=10) g.fill(i, j, i+1, j+1, 0x30657079);
        }
        int cx = x+w/2, cy = y+h/2;
        for (int i = Math.min(w,h)/2; i > 0; i-=5) {
            LogisticsCommunityChrome.badge(g,cx-i,cy-i,i*2,i*2,0x04000000 | color);
        }
        int half = Math.min(w/3, h/3);
        LogisticsCommunityChrome.badge(g,cx-half,y+h-10,half*2,5,0x60202327);
        g.hLine(cx-half+6, cx+half-6, y+h-10, 0x70000000 | color);
    }
}
