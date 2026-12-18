package com.example.examplemod.projectboard;

/** Unmarked saves predate public commissions and remain privately controlled. */
public enum BoardScope {
    PRIVATE, CITY, SERVER;

    public static BoardScope read(String value) {
        return switch (value) {
            case "CITY" -> CITY;
            case "SERVER" -> SERVER;
            default -> PRIVATE;
        };
    }

    public String label() {
        return "board.ccec.scope." + name().toLowerCase(java.util.Locale.ROOT);
    }
}
