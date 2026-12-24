package dev.createserver.backend.account;

import java.util.Locale;

public final class ReferralSource {
    private ReferralSource() {}

    public static String normalize(String value) {
        return value != null && value.matches("[a-zA-Z0-9][a-zA-Z0-9_-]{0,47}")
                ? value.toLowerCase(Locale.ROOT) : null;
    }
}
