package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class MayorController {
    private static final String CITY = "/api/mini-app/mayor/{city}";
    private final MayorService service;
    private final MayorExchange exchange;
    private final MayorNotifications notices;

    public MayorController(MayorService service, MayorExchange exchange, MayorNotifications notices) {
        this.service = service;
        this.exchange = exchange;
        this.notices = notices;
    }

    @GetMapping("/api/mini-app/mayor/cities")
    public List<MayorService.Listing> cities(@RequestAttribute(MiniAppGuard.ACTOR) long telegram) {
        return service.cities(telegram);
    }

    public record Application(String text) {}

    @PostMapping(CITY + "/apply")
    public Map<String,String> apply(@RequestAttribute(MiniAppGuard.ACTOR) long telegram, @PathVariable UUID city,
                                    @RequestBody Application application) {
        service.apply(telegram, city, application.text());
        return Map.of("status", "OK");
    }

    @GetMapping(CITY + "/announcements")
    public List<MayorService.Article> announcements(@RequestAttribute(MiniAppGuard.ACTOR) long telegram,
                                                    @PathVariable UUID city) {
        return service.announcements(telegram, city);
    }

    @GetMapping(CITY)
    public MayorService.View desk(@RequestAttribute(MiniAppGuard.ACTOR) long telegram, @PathVariable UUID city) {
        return service.desk(telegram,city);
    }

    @GetMapping(CITY + "/office")
    public MayorService.Office office(@RequestAttribute(MiniAppGuard.ACTOR) long telegram, @PathVariable UUID city) {
        return service.office(telegram,city);
    }

    @PostMapping(CITY + "/preferences")
    public MayorNotifications.Preferences preferences(@RequestAttribute(MiniAppGuard.ACTOR) long telegram,
                             @PathVariable UUID city, @RequestBody MayorNotifications.Preferences preferences) {
        return service.preferences(telegram,city,preferences);
    }

    @PostMapping(CITY + "/actions")
    public MayorService.Entry action(@RequestAttribute(MiniAppGuard.ACTOR) long telegram, @PathVariable UUID city,
                                     @RequestBody MayorActions.Request request) {
        return service.action(telegram,city,request);
    }

    @GetMapping(CITY + "/actions/{request}")
    public MayorService.Entry result(@RequestAttribute(MiniAppGuard.ACTOR) long telegram, @PathVariable UUID city,
                                     @PathVariable UUID request) {
        return service.result(telegram,city,request);
    }

    // AccountGuard authenticates game and bot traffic with separate service secrets.
    @PostMapping("/api/internal/game/mayor")
    public MayorExchange.Reply exchange(@RequestBody MayorExchange.Batch batch) {
        return exchange.exchange(batch);
    }

    @PostMapping("/api/internal/telegram/mayor/claim")
    public List<MayorNotifications.Delivery> claim() {
        return notices.claim();
    }

    @PostMapping("/api/internal/telegram/mayor/ack")
    public Map<String,Boolean> acknowledge(@RequestBody MayorNotifications.Receipt receipt) {
        notices.acknowledge(receipt);
        return Map.of("accepted",true);
    }

    @ExceptionHandler(AccountFailure.class)
    public ResponseEntity<Map<String,String>> failure(AccountFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore())
                .body(Map.of("code",failure.getMessage()));
    }
}
