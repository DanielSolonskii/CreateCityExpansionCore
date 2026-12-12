package dev.createserver.backend.support;

import dev.createserver.backend.account.AccountFailure;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ResponseEntity.BodyBuilder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/support")
public class SupportController {
   private final SupportService service;

   public SupportController(SupportService service) {
      this.service = service;
   }

   private static <T> T required(T value) {
      if (value == null) {
         throw new AccountFailure(400, "INVALID_SUPPORT_REQUEST");
      } else {
         return value;
      }
   }

   @GetMapping("/{actor}/tickets")
   public List<SupportService.Ticket> list(@PathVariable long actor) {
      return this.service.list(actor);
   }

   @PostMapping("/{actor}/tickets")
   public SupportService.Detail create(@PathVariable long actor, @RequestBody SupportController.Submission value) {
      return this.service.create(actor, required(value).commandId(), value.text(),value.display(),value.category(),value.photoId());
   }

   @GetMapping("/{actor}/tickets/{id}")
   public SupportService.Detail get(@PathVariable long actor, @PathVariable UUID id) {
      return this.service.get(actor, id);
   }

   @PostMapping("/{actor}/tickets/{id}/messages")
   public SupportService.Detail message(@PathVariable long actor, @PathVariable UUID id, @RequestBody SupportController.Submission value) {
      return this.service.followup(actor, id, required(value).commandId(), value.text(),value.photoId());
   }

   @GetMapping("/admin")
   public List<SupportService.Ticket> inbox(@RequestParam long telegramUserId) {
      return this.service.adminList(telegramUserId);
   }

   @GetMapping("/admin/{id}")
   public SupportService.Detail admin(@PathVariable UUID id, @RequestParam long telegramUserId) {
      return this.service.adminGet(telegramUserId, id);
   }

   @PostMapping("/admin/{id}/reply")
   public SupportService.Detail reply(@PathVariable UUID id, @RequestBody SupportController.Reply value) {
      return this.service.reply(required(value).telegramUserId(), id, value.commandId(), value.text(), value.close());
   }

   @GetMapping("/{actor}/availability")
   public SupportService.Availability availability(@PathVariable long actor) {
      return this.service.availability(actor);
   }

   @PostMapping("/{actor}/availability")
   public SupportService.Availability preference(@PathVariable long actor, @RequestBody SupportController.Preference value) {
      return this.service.subscribe(actor, required(value).enabled());
   }

   @PostMapping("/notices/claim")
   public List<SupportService.Notice> claim(@RequestBody SupportController.Actor value) {
      return this.service.claim(required(value).telegramUserId());
   }

   @PostMapping("/notices/{id}/ack")
   public Map<String, Boolean> ack(@PathVariable UUID id, @RequestBody SupportController.Ack value) {
      this.service.acknowledge(required(value).telegramUserId(), id, value.attemptToken(), value.outcome(), value.retryAfter());
      return Map.of("accepted", true);
   }

   @ExceptionHandler(AccountFailure.class)
   public ResponseEntity<Map<String, String>> failure(AccountFailure failure) {
      return ((BodyBuilder)ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore())).body(Map.of("code", failure.getMessage()));
   }

   public record Ack(long telegramUserId, UUID attemptToken, String outcome, int retryAfter) {
   }

   public record Actor(long telegramUserId) {
   }

   public record Preference(Boolean enabled) {
   }

   public record Reply(long telegramUserId, UUID commandId, String text, boolean close) {
   }

   public record Submission(UUID commandId, String text,String display,String category,String photoId) {
   }
}
