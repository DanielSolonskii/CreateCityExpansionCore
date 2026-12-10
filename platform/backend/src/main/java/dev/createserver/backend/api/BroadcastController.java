package dev.createserver.backend.api;

import dev.createserver.backend.broadcast.BroadcastService;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/broadcasts")
public class BroadcastController {
   private final BroadcastService service;

   public BroadcastController(BroadcastService service) {
      this.service = service;
   }

   @GetMapping
   public List<BroadcastService.Post> list(@RequestParam long telegramUserId) {
      return this.service.list(telegramUserId);
   }

   @PostMapping
   public BroadcastService.Post create(@RequestBody BroadcastService.Draft body) {
      return this.service.create(body);
   }

   @GetMapping("/{id}")
   public BroadcastService.Post get(@PathVariable UUID id, @RequestParam long telegramUserId) {
      return this.service.get(telegramUserId, id);
   }

   @PostMapping("/{id}/publish")
   public BroadcastService.Post publish(@PathVariable UUID id, @RequestBody BroadcastController.Admin body) {
      return this.service.publishLegacy(body.telegramUserId(), id);
   }

   @PostMapping("/{id}/cancel")
   public BroadcastService.Post cancel(@PathVariable UUID id, @RequestBody BroadcastController.Admin body) {
      return this.service.cancelLegacy(body.telegramUserId(), id);
   }

   @PostMapping("/claim")
   public List<BroadcastService.Delivery> claim(@RequestBody BroadcastController.Admin body) {
      return this.service.claim(body.telegramUserId());
   }

   @PostMapping("/{id}/ack")
   public ResponseEntity<Void> ack(@PathVariable UUID id, @RequestBody BroadcastService.Ack body) {
      this.service.acknowledge(id, body);
      return ResponseEntity.noContent().build();
   }

   public record Admin(long telegramUserId) {
   }
}
