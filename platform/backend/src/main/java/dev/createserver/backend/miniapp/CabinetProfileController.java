package dev.createserver.backend.miniapp;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CabinetProfileController {
    private final TelegramCompanionService profiles;

    public CabinetProfileController(TelegramCompanionService profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/api/mini-app/player-profile")
    public TelegramCompanionService.Profile profile(@RequestAttribute(MiniAppGuard.ACTOR) long actor) {
        return profiles.profile(actor);
    }
}
