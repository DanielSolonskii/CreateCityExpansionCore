package dev.createserver.backend.miniapp;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GazetteController {
    public record Edition(boolean current, @JsonInclude(JsonInclude.Include.ALWAYS) Long observedAt,
                          List<GazetteStory> stories) {}

    private final CompanionService companion;

    public GazetteController(CompanionService companion) {
        this.companion = companion;
    }

    @GetMapping("/api/website/gazette")
    public ResponseEntity<Edition> read() {
        var world = companion.cityDirectory();
        var snapshot = world.snapshot();
        // A missing edition means an older bridge. An explicit [] is a fresh, empty newspaper.
        var edition = snapshot == null || snapshot.gazette() == null
                ? new Edition(false, null, List.of())
                : new Edition("CURRENT".equals(world.cityState()), snapshot.observedAt().toEpochMilli(), snapshot.gazette());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(edition);
    }
}
