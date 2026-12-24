package com.example.examplemod.client.screen;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** One editorial issue bundled with the client. A blank id keeps the draft unpublished. */
record ReleaseNews(String id, Text title, List<Section> sections) {
    record Text(String ru, String en) {
        Text {
            if (ru.isBlank() || en.isBlank()) throw new IllegalArgumentException("Empty news translation");
        }

        String forLanguage(boolean russian) { return russian ? ru : en; }
    }

    record Section(Text heading, Text body) {
        Section {
            if (heading == null || body == null) throw new IllegalArgumentException("Invalid news section");
        }
    }

    ReleaseNews {
        if (!id.matches("[a-z0-9_-]{0,64}") || title == null || sections.isEmpty())
            throw new IllegalArgumentException("Invalid news issue");
        sections = List.copyOf(sections);
    }

    static ReleaseNews load() throws IOException {
        try (var stream = ReleaseNews.class.getResourceAsStream("/assets/createcityexpansioncore/release-news.json")) {
            if (stream == null) throw new IOException("Missing release-news.json");
            return new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), ReleaseNews.class);
        }
    }

    private Path receipt(Path root, UUID player) {
        return root.resolve("config/ccec-news").resolve(player + "-" + id + ".seen");
    }

    boolean unread(Path root, UUID player, boolean singleplayer) {
        return !singleplayer && !id.isEmpty() && !Files.exists(receipt(root, player));
    }

    void acknowledge(Path root, UUID player) throws IOException {
        Path file = receipt(root, player);
        Files.createDirectories(file.getParent());
        Files.writeString(file, id);
    }
}
