package ru.recreated.companion;

import com.example.examplemod.city.CityGazette;
import com.example.examplemod.city.CityGazette.Kind;
import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Run with gradlew -I tools/companion-bridge/build.gradle checkCompanionGazette. */
public final class PublicGazetteCheck {
    public static void main(String[] args) {
        var paper = new CityGazette();
        var actor = UUID.randomUUID();
        var city = UUID.randomUUID();
        if (!CompanionBridge.publicGazette(paper).isEmpty()) throw new AssertionError("empty edition");
        long start = 1_798_665_000_000L;
        paper.publish(Kind.FOUNDED, city, actor, "Alex", "Гавань", "private", start);
        paper.newcomer(actor, "Sam", start + 1);
        paper.publish(Kind.ALLIANCE, city, actor, "Союз", "Гавань", start + 2);
        paper.publish(Kind.ALLY, city, actor, "Порт", "Союз", "3", start + 3);
        paper.publish(Kind.FIRST_SERVICE, null, actor, "Береговая", "Порт", "Гавань", start + 4);
        for (var kind : List.of(Kind.JOINED, Kind.LEFT, Kind.LEVEL, Kind.LEADER, Kind.ANNOUNCE, Kind.CITY_REGISTER))
            paper.publish(kind, city, actor, "private", "Гавань", "private", start + 5);
        // Even a malformed public record cannot bypass the website allowlist.
        paper.publish(Kind.ANNOUNCE, null, actor, "private", "Гавань", "private", start + 6);
        paper.publish(Kind.FIRST_SERVICE, null, actor, "Линия", "Порт", "Станция " + actor, start + 7);
        paper.publish(Kind.ALLY, city, actor, "Порт", "Союз", "private", start + 8);
        paper.newcomer(actor, actor.toString(), start + 9);
        paper.publish(Kind.ALLIANCE, city, actor, "§x", "Гавань", start + 10);
        paper.publish(Kind.ALLY, city, actor, "<a>", "Союз", "1", start + 10);
        paper.newcomer(actor, "cs00000000000000", start + 10);
        var exported = CompanionBridge.publicGazette(paper);
        if (!exported.stream().map(row -> row.get("kind")).toList().equals(
                List.of("FIRST_SERVICE", "ALLY", "ALLIANCE", "NEWCOMER", "FOUNDED")))
            throw new AssertionError("public kinds and order");
        if (!exported.getFirst().equals(Map.of("kind", "FIRST_SERVICE", "subject", "Береговая",
                "place", "Порт", "detail", "Гавань", "time", start + 4)))
            throw new AssertionError("first service");
        for (var row : exported)
            if (!row.keySet().equals(Set.of("kind","subject","place","detail","time")))
                throw new AssertionError("unexpected wire fields");
        var json = new Gson().toJson(exported);
        if (json.contains("private") || json.contains(city.toString()) || json.contains(actor.toString()))
            throw new AssertionError("private content in JSON");
        for (int i = 0; i < 30; i++) paper.newcomer(actor, "Guest" + i, start + 11 + i);
        var full = CompanionBridge.publicGazette(paper);
        if (full.size() != 24 || !"Guest29".equals(full.getFirst().get("subject"))
                || !"Guest6".equals(full.getLast().get("subject"))) throw new AssertionError("edition bounds");
    }
}
