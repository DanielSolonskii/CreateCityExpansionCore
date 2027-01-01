package dev.createserver.backend.newsroom;

import dev.createserver.backend.account.AccountFailure;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/** Structured plain text shared by the draft and the published snapshot. */
public record ArticleContent(String title, String topic, String summary, String image,
                             List<List<String>> sections, List<String> action) {
    private static final Set<String> COVERS = Set.of(
            "assets/viaduct.jpg", "assets/opening-day.jpg", "assets/workshop.jpg", "assets/moonrise.jpg",
            "assets/depot.jpg", "assets/sunset.jpg", "assets/post-rail.png", "assets/post-community.png",
            "assets/post-industry.png", "assets/post-build.png");
    private static final Pattern UPLOAD = Pattern.compile(
            "upload_[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}");
    private static final Pattern LINK = Pattern.compile(
            "/(?:atlas\\.html|studio\\.html|(?:guide\\.html|news\\.html|rules\\.html)?#[a-zA-Z0-9][a-zA-Z0-9_-]*)");

    static ArticleContent draft(JsonNode input, NewsroomMedia media) {
        if (input == null || !input.isObject()) throw invalid();
        String title = text(input.get("title"), 120);
        if (title.isBlank()) throw invalid();
        String topic = text(input.get("topic"), 48);
        String summary = text(input.get("summary"), 420);
        String image = text(input.get("image"), 80);
        if (!image.isEmpty() && !COVERS.contains(image)) {
            if (!UPLOAD.matcher(image).matches()) throw new AccountFailure(400, "INVALID_IMAGE");
            media.requireUpload(image);
        }

        int length = title.length() + topic.length() + summary.length();
        List<String> action = null;
        JsonNode button = input.get("action");
        if (button != null && !button.isNull()) {
            if (!button.isArray() || button.size() != 2) throw invalid();
            String label = text(button.get(0), 64);
            String link = text(button.get(1), 160);
            if (!link.isEmpty() && !LINK.matcher(link).matches()) throw invalid();
            action = List.of(label, link);
            length += label.length();
        }

        List<List<String>> sections = new ArrayList<>();
        JsonNode groups = input.get("sections");
        if (groups != null) {
            if (!groups.isArray() || groups.size() > 16) throw invalid();
            for (JsonNode group : groups) {
                if (!group.isArray() || group.isEmpty() || group.size() > 21) throw invalid();
                List<String> section = new ArrayList<>();
                for (JsonNode line : group) {
                    String value = text(line, section.isEmpty() ? 120 : 3000);
                    length += value.length();
                    if (length > 30_000) throw invalid();
                    section.add(value);
                }
                sections.add(List.copyOf(section));
            }
        }
        return new ArticleContent(title, topic, summary, image, List.copyOf(sections), action);
    }

    void requireComplete(NewsroomMedia media) {
        if (title.isBlank() || topic.isBlank() || summary.isBlank() || image.isBlank() || sections.isEmpty()
                || sections.stream().anyMatch(section -> section.size() < 2 || section.stream().anyMatch(String::isBlank))
                || (action != null && action.stream().anyMatch(String::isBlank))) throw invalid();
        if (image.startsWith("upload_")) media.requireUpload(image);
    }

    private static String text(JsonNode field, int limit) {
        if (field == null) return "";
        if (!field.isString()) throw invalid();
        // Pasted non-breaking spaces and a BOM count as whitespace in the web reader.
        String raw = field.asString();
        int start = 0, end = raw.length();
        while (start < end && padding(raw.charAt(start))) start++;
        while (end > start && padding(raw.charAt(end - 1))) end--;
        String value = raw.substring(start, end);
        if (value.length() > limit || value.indexOf('\0') >= 0
                || value.codePoints().anyMatch(c -> Character.getType(c) == Character.SURROGATE)) throw invalid();
        return value;
    }

    private static boolean padding(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\uFEFF' || c == '\u200B';
    }

    private static AccountFailure invalid() {
        return new AccountFailure(400, "INVALID_ARTICLE");
    }
}
