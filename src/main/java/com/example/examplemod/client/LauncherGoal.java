package com.example.examplemod.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import java.util.UUID;

/** A local hint for this launch. It never selects a server destination or sends a request. */
public enum LauncherGoal {
    EXPLORE("explore", "journal"),
    CITY("city", "first_steps"),
    COMMUNITY("community", "open_player_profile");

    private static final String ROOT = "gui.createcityexpansioncore.first_goal.";
    public static final LauncherGoal SELECTED = parse(System.getenv("CCEC_FIRST_GOAL"));
    public static final UUID INVITE_CITY = inviteCity(System.getenv("CCEC_INVITE_CITY"));
    private final String id;
    private final String binding;

    LauncherGoal(String id, String binding) {
        this.id = id;
        this.binding = "key.createcityexpansioncore." + binding;
    }

    public static LauncherGoal parse(String value) {
        for (var goal : values()) if (goal.id.equals(value)) return goal;
        return null;
    }

    public static UUID inviteCity(String value) {
        if (value == null || value.length() != 36) return null;
        try {
            UUID id = UUID.fromString(value);
            return id.toString().equalsIgnoreCase(value) ? id : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public MutableComponent title() {
        return Component.translatable(ROOT + id);
    }

    public Component instruction(boolean compact) {
        for (var key : Minecraft.getInstance().options.keyMappings) {
            if (!key.getName().equals(binding)) continue;
            if (key.isUnbound()) break;
            return Component.translatable(ROOT + id + (compact ? ".shortcut" : ".hint"),
                    key.getTranslatedKeyMessage().copy().withColor(0xFFCA78));
        }
        return Component.translatable(ROOT + "assign", Component.translatable(binding));
    }
}
