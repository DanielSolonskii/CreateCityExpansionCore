package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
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
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mini-app/admin")
public class AdminPanelController {
   private final AdminPublishing publishing;
   private final AdminTelemetry telemetry;
   private final AdminMedia media;

   public AdminPanelController(AdminPublishing publishing, AdminTelemetry telemetry, AdminMedia media) {
      this.publishing = publishing;
      this.telemetry = telemetry;
      this.media = media;
   }

   @GetMapping("/access")
   public Map<String, Boolean> access(@RequestAttribute("miniAppTelegramId") long actor) {
      return Map.of("admin", this.publishing.allowed(actor));
   }

   @GetMapping("/posts")
   public List<AdminPublishing.Post> posts(@RequestAttribute("miniAppTelegramId") long actor) {
      return this.publishing.list(actor);
   }

   @GetMapping("/recipients")
   public List<AdminPublishing.Recipient> recipients(@RequestAttribute("miniAppTelegramId") long actor) {
      return this.publishing.recipients(actor);
   }

   @PostMapping("/posts")
   public AdminPublishing.Post save(@RequestAttribute("miniAppTelegramId") long actor, @RequestBody AdminPublishing.Edit request) {
      return this.publishing.save(actor, request);
   }

   @PostMapping("/posts/{id}/publish")
   public AdminPublishing.Post publish(
      @RequestAttribute("miniAppTelegramId") long actor, @PathVariable UUID id, @RequestBody AdminPanelController.Revision request
   ) {
      return this.publishing.publish(actor, id, request.revision());
   }

   @PostMapping("/posts/{id}/visibility")
   public AdminPublishing.Post visibility(
      @RequestAttribute("miniAppTelegramId") long actor, @PathVariable UUID id, @RequestBody AdminPanelController.Visibility request
   ) {
      return this.publishing.hide(actor, id, request.hidden());
   }

   @PostMapping("/posts/{id}/photo")
   public AdminPublishing.Post photo(
      @RequestAttribute("miniAppTelegramId") long actor, @PathVariable UUID id, @RequestParam long revision, HttpServletRequest request
   ) throws IOException {
      return this.media.upload(actor, id, revision, request.getInputStream());
   }

   @GetMapping("/posts/{id}/photo")
   public ResponseEntity<byte[]> preview(@RequestAttribute("miniAppTelegramId") long actor, @PathVariable UUID id) throws IOException {
      return this.media.preview(actor, id);
   }

   @GetMapping("/telemetry")
   public AdminTelemetry.Result stats(@RequestAttribute("miniAppTelegramId") long actor, @RequestParam(defaultValue = "7") int days) {
      return this.telemetry.read(actor, days);
   }

   @ExceptionHandler(AccountFailure.class)
   public ResponseEntity<Map<String, String>> failure(AccountFailure e) {
      return ((BodyBuilder)ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore())).body(Map.of("code", e.getMessage()));
   }

   @ExceptionHandler(IOException.class)
   public ResponseEntity<Map<String, String>> io() {
      return ResponseEntity.status(503).body(Map.of("code", "MEDIA_UNAVAILABLE"));
   }

   public record Revision(long revision) {
   }

   public record Visibility(boolean hidden) {
   }
}
