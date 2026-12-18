package com.example.examplemod.estate;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.UUID;

/** UTC epoch milliseconds. For APPOINT, cost is the authorised ceiling, not a treasury debit. */
public record EstateEvent(long timestamp, UUID actor, String action, UUID subject, int plots, long cost,
                          int powers, long expiresAt) {
    public EstateEvent(long timestamp, UUID actor, String action, UUID subject, int plots, long cost) {
        this(timestamp, actor, action, subject, plots, cost, 0, 0);
    }

    CompoundTag encode() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Time", timestamp);
        tag.putUUID("Actor", actor);
        tag.putString("Action", action);
        if (subject != null) tag.putUUID("Subject", subject);
        tag.putInt("Plots", plots);
        tag.putLong("Cost", cost);
        if ("APPOINT".equals(action)) {
            tag.putInt("Powers", powers);
            tag.putLong("ExpiresAt", expiresAt);
        }
        return tag;
    }

    /** Ignore invalid journal entries independently of land ownership and permissions. */
    static EstateEvent decode(CompoundTag tag) {
        if (!tag.contains("Time", Tag.TAG_LONG) || !tag.hasUUID("Actor") || !tag.contains("Action", Tag.TAG_STRING)
                || !tag.contains("Plots", Tag.TAG_INT) || !tag.contains("Cost", Tag.TAG_LONG)
                || tag.contains("Subject") && !tag.hasUUID("Subject")) return null;
        long time = tag.getLong("Time"), cost = tag.getLong("Cost");
        int plots = tag.getInt("Plots");
        if (time <= 0 || cost < 0 || plots < 0 || plots > EstateLimits.MAX_PLOTS) return null;
        String action = tag.getString("Action");
        UUID subject = tag.hasUUID("Subject") ? tag.getUUID("Subject") : null;
        if ("APPOINT".equals(action)) {
            if (subject == null || plots != 0 || !tag.contains("Powers", Tag.TAG_INT)
                    || !tag.contains("ExpiresAt", Tag.TAG_LONG)) return null;
            int powers = tag.getInt("Powers");
            long expiresAt = tag.getLong("ExpiresAt");
            return EstateGovernment.validMandate(powers, expiresAt, cost)
                    ? new EstateEvent(time, tag.getUUID("Actor"), action, subject, plots, cost, powers, expiresAt)
                    : null;
        }
        boolean valid = switch (action) {
            case "FOUND" -> subject == null && plots == 1;
            case "EXPAND", "GROW" -> subject == null && plots > 0;
            case "RELEASE" -> subject == null && plots == 1 && cost == 0;
            case "BIND", "RENAME" -> subject == null && plots == 0 && cost == 0;
            case "STEWARD", "DISMISS", "BUILD", "REVOKE", "LEAVE", "UNSEAT",
                 "APPROVE", "DENY", "EXPIRE" -> subject != null && plots == 0 && cost == 0;
            default -> false;
        };
        return valid ? new EstateEvent(time, tag.getUUID("Actor"), action, subject, plots, cost) : null;
    }
}
