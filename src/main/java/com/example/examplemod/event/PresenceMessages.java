package com.example.examplemod.event;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

public enum PresenceMessages {
    FIRST("first", "✦ ", 0xC5A264, 0x74E1C0, "%s впервые прибыл в мир RE:CREATED. Встречайте!"),
    RETURN("return", "→ ", 0x82C8E5, 0x82C8E5, "%s вернулся в мир."),
    LEAVE("leave", "← ", 0x89969F, 0x89969F, "%s покинул мир.");

    private final String key, icon, fallback;
    private final int iconColor, textColor;

    PresenceMessages(String key, String icon, int iconColor, int textColor, String fallback) {
        this.key = "message.createcityexpansioncore.presence." + key;
        this.icon = icon;
        this.iconColor = iconColor;
        this.textColor = textColor;
        this.fallback = fallback;
    }

    public Component replace(Component original) {
        if (!(original.getContents() instanceof TranslatableContents text)
                || text.getArgs().length == 0 || !(text.getArgs()[0] instanceof Component name)) return original;
        boolean matches = this == LEAVE ? text.getKey().equals("multiplayer.player.left")
                : text.getKey().equals("multiplayer.player.joined") || text.getKey().equals("multiplayer.player.joined.renamed");
        if (!matches) return original;
        return Component.empty().append(Component.literal(icon).withColor(iconColor))
                .append(Component.translatableWithFallback(key, fallback, name.copy().withColor(0xFFFFFF)).withColor(textColor));
    }
}
