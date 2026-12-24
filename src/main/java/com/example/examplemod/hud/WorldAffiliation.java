package com.example.examplemod.hud;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import java.util.Optional;

/** Public identity only. Display components never carry membership lists, votes or chat history. */
public final class WorldAffiliation {
    private static final String KEY = "gui.createcityexpansioncore.tab.alliance";
    private WorldAffiliation() {}

    public static String shorten(String text, int limit) {
        return text.codePointCount(0,text.length()) <= limit ? text
                : text.substring(0,text.offsetByCodePoints(0,limit-1)) + "…";
    }

    public static Component badge(String name, int rgb) {
        return Component.translatableWithFallback(KEY, "[%s]", shorten(name,16)).withColor(rgb & 0xffffff);
    }

    private static Component findBadge(Component text) {
        if (text.getContents() instanceof TranslatableContents contents && KEY.equals(contents.getKey()))
            return text;
        for (var child : text.getSiblings()) {
            var badge = findBadge(child);
            if (badge != null) return badge;
        }
        return null;
    }

    /** Keep vanilla team decorations and the original visibility/distance rules. */
    public static Component overhead(Component original, Component tab, String profile, String account) {
        var city = TabCityLabel.read(tab);
        if (city == null || original.getString().isBlank()) return original;
        var result = Component.empty();
        original.visit((style, part) -> {
            if (part.equals(profile) || part.equals(account))
                result.append(Component.literal(account).setStyle(style.withColor(city.rgb())));
            else result.append(Component.literal(part).setStyle(style));
            return Optional.empty();
        }, Style.EMPTY);
        var badge = findBadge(tab);
        if (badge != null) result.append(" ").append(badge);
        return result;
    }

    public static final String ESTATE = "gui.createcityexpansioncore.territory.estate";
    public static final String STATE_ESTATE = "gui.createcityexpansioncore.territory.state_estate";

    /** Keep each name intact on the wire. Only the client knows the available pixel width. */
    public static Component estateTerritory(String estate, String city, int rgb, String state, int stateColor) {
        var land=Component.literal(estate).withColor(0xFFCE83);
        var owner=Component.literal(city).withColor(rgb & 0xFFFFFF);
        return (state.isEmpty()
                ? Component.translatableWithFallback(ESTATE,"Estate %s  ·  City %s",land,owner)
                : Component.translatableWithFallback(STATE_ESTATE,"Estate %s  ·  City %s  ·  State %s",
                        land,owner,Component.literal(state).withColor(stateColor & 0xFFFFFF))).withColor(0xE2D9CA);
    }

    public static Component territory(String city, int rgb, String alliance, int allianceColor) {
        var title = Component.literal(shorten(city,alliance.isEmpty()?32:20)).withColor(rgb);
        if (!alliance.isEmpty()) title.append(Component.literal("  ·  ").withColor(0xB9BDBE))
                .append(Component.translatableWithFallback("gui.createcityexpansioncore.alliance.territory",
                        "State of %s",shorten(alliance,20)).withColor(allianceColor));
        return title;
    }
}
