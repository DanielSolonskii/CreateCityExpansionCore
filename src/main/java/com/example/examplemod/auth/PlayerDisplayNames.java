package com.example.examplemod.auth;

import java.util.UUID;
import java.util.regex.Pattern;

/** Recognises technical values in display fields only. Never used to authenticate an account. */
public final class PlayerDisplayNames {
    public static final String UNKNOWN = "Игрок";
    private static final Pattern ALIAS = Pattern.compile("cs[a-z0-9]{14}");
    private static final Pattern LEGACY = Pattern.compile("(?iu)(?:игрок|player)\\s+[0-9a-f]{8}");
    private static final Pattern COMPACT = Pattern.compile("[a-fA-F0-9]{32}");
    private static final Pattern DASHED = Pattern.compile("[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}");

    private PlayerDisplayNames() {}

    public static boolean joinAlias(String value) {
        return value != null && value.length() == 16 && ALIAS.matcher(value).matches();
    }

    public static boolean placeholder(UUID player, String displayName) {
        if (displayName == null || displayName.isBlank()) return true;
        String value = displayName.strip();
        if (value.equals(UNKNOWN) || value.equals("?") || value.equals("—")) return true;
        if (joinAlias(value)) return true;
        if (value.length() >= 32) return id(value) != null;
        // A hexadecimal nickname is valid. Only reject a bare short ID if it matches this player.
        if (value.length() == 8 && player != null && player.toString().regionMatches(true, 0, value, 0, 8))
            return true;
        return value.length() >= 14 && LEGACY.matcher(value).matches();
    }

    public static String orElse(UUID player, String displayName, String fallback) {
        return placeholder(player, displayName) ? fallback : displayName.strip();
    }

    /** Returns null for a nickname or partial ID. Never infers an identity from a prefix. */
    public static UUID id(String displayName) {
        if (displayName == null || displayName.length() < 32) return null;
        String value = displayName.strip();
        if (value.regionMatches(true, 0, "UUID:", 0, 5)) value = value.substring(5).strip();
        if (value.regionMatches(true, 0, "Player ", 0, 7)) value = value.substring(7).strip();
        if (value.regionMatches(true, 0, "Игрок ", 0, 6)) value = value.substring(6).strip();
        if (value.startsWith("{") && value.endsWith("}")) value = value.substring(1, value.length() - 1);
        if (value.length() == 36 && DASHED.matcher(value).matches()) return UUID.fromString(value);
        if (value.length() != 32 || !COMPACT.matcher(value).matches()) return null;
        return new UUID(Long.parseUnsignedLong(value, 0, 16, 16), Long.parseUnsignedLong(value, 16, 32, 16));
    }
}
