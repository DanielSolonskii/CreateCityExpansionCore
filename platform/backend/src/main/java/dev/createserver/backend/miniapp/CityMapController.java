package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
public class CityMapController {
    private final CompanionService companion;
    private final JsonMapper json;

    private final Path directory;

    public CityMapController(CompanionService companion, JsonMapper json,
        @org.springframework.beans.factory.annotation.Value("${platform.map-dir:/var/lib/recreated-city-maps}") Path directory) {
        this.companion = companion;
        this.json = json;
        this.directory = directory;
    }

    @GetMapping("/api/mini-app/city-map/{id}")
    public JsonNode map(@RequestAttribute(MiniAppGuard.ACTOR) long actor, @PathVariable UUID id) {
        var account = companion.account(actor);
        var city = account.cities().stream().filter(c -> id.equals(c.id())).findFirst()
            .orElseThrow(() -> new AccountFailure(404,"CITY_MAP_NOT_FOUND"));
        if (!"CURRENT".equals(account.cityState())) throw unavailable();
        Path file = directory.resolve(id+".json");
        try {
            if (Files.getLastModifiedTime(file).toInstant().isBefore(Instant.now().minusSeconds(180))) throw unavailable();
            var data = json.readTree(Files.readAllBytes(file));
            if (!id.toString().equals(data.path("id").asText()) || city.plots()!=data.path("plots").size()) throw unavailable();
            return data;
        } catch (IOException e) {
            throw unavailable();
        }
    }

    private static AccountFailure unavailable() {
        return new AccountFailure(503,"CITY_MAP_UNAVAILABLE");
    }
}
