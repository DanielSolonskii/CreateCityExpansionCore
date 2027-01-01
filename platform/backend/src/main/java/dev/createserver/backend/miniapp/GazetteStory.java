package dev.createserver.backend.miniapp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.util.StdConverter;

/** Only the five public columns of the city centre's paper can cross the website boundary. */
public record GazetteStory(String kind, String subject, String place, String detail, long time) {
    private static final int EDITION = 24;
    private static final Pattern TECHNICAL = Pattern.compile(
            "(?i)[a-f0-9]{8}(?:-?[a-f0-9]{4}){3}-?[a-f0-9]{12}|^cs[a-z0-9]{14}$");
    private static final Pattern PLAYER = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final Pattern COUNT = Pattern.compile("[1-9][0-9]{0,5}");

    // A broken optional column must not interrupt delivery of memberships, profiles or invitations.
    // In particular, do not coerce nested objects, numbers or booleans to display names.
    public static final class Reader extends StdConverter<JsonNode, List<GazetteStory>> {
        @Override public List<GazetteStory> convert(JsonNode input) {
            if (input == null || !input.isArray() || input.size() > EDITION) return null;
            var stories = new ArrayList<GazetteStory>();
            for (var row : input) {
                var time = row.path("time");
                if (!time.isIntegralNumber() || !time.canConvertToLong()) continue;
                stories.add(new GazetteStory(row.path("kind").stringValue(null), row.path("subject").stringValue(null),
                        row.path("place").stringValue(null), row.path("detail").stringValue(null), time.longValue()));
            }
            return stories;
        }
    }

    // Apply the same rules on ingestion and when reading a previously stored snapshot.
    static List<GazetteStory> publicEdition(List<GazetteStory> stories, Instant observedAt) {
        if (stories == null || stories.size() > EDITION || observedAt == null) return null;
        return stories.stream().filter(Objects::nonNull)
                .filter(s -> s.time > 0 && !Instant.ofEpochMilli(s.time).isAfter(observedAt) && s.displayable())
                .toList();
    }

    private boolean displayable() {
        if (kind == null || place == null || detail == null || !name(subject)) return false;
        return switch (kind) {
            case "NEWCOMER" -> PLAYER.matcher(subject).matches() && place.isEmpty() && detail.isEmpty();
            case "FOUNDED" -> (PLAYER.matcher(subject).matches() || subject.equals("Игрок"))
                    && name(place) && detail.isEmpty();
            case "ALLIANCE" -> name(place) && detail.isEmpty();
            case "ALLY" -> name(place) && COUNT.matcher(detail).matches();
            case "FIRST_SERVICE" -> name(place) && name(detail);
            default -> false;
        };
    }

    private static boolean name(String value) {
        return value != null && value.length() <= 128 && value.codePoints().anyMatch(c -> !Character.isSpaceChar(c))
                && !TECHNICAL.matcher(value).find()
                && value.codePoints().noneMatch(c -> Character.isISOControl(c) || c == '§' || c == '<' || c == '>'
                        || Character.getType(c) == Character.FORMAT || Character.getType(c) == Character.SURROGATE);
    }
}
