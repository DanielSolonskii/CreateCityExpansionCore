package dev.createserver.backend.newsroom;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.miniapp.AdminPublishing;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ResponseEntity.BodyBuilder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
public class NewsroomController {
   private final NewsroomAccess access;
   private final NewsroomService service;
   private final NewsroomMedia media;

   public NewsroomController(NewsroomAccess access, NewsroomService service, NewsroomMedia media) {
      this.access = access;
      this.service = service;
      this.media = media;
   }

   @PostMapping("/api/internal/newsroom/link")
   public NewsroomAccess.Link link(@RequestBody NewsroomController.Admin body) {
      return this.access.link(required(body).telegramUserId());
   }

   @PostMapping("/api/newsroom/session")
   public NewsroomAccess.Session session(@RequestBody NewsroomController.Ticket body) {
      return this.access.exchange(required(body).ticket());
   }

   @GetMapping("/api/newsroom/session")
   public NewsroomAccess.Actor session(HttpServletRequest request) {
      return this.access.authorize(token(request));
   }

   @PostMapping("/api/newsroom/logout")
   public ResponseEntity<Void> logout(HttpServletRequest request) {
      this.access.logout(token(request));
      return ResponseEntity.noContent().build();
   }

   @GetMapping("/api/newsroom/posts")
   public List<NewsroomService.Post> list(HttpServletRequest request) {
      return this.service.list(token(request));
   }

   @GetMapping("/api/newsroom/recipients")
   public List<AdminPublishing.Recipient> recipients(HttpServletRequest request) {
      return this.service.recipients(token(request));
   }

   @GetMapping("/api/newsroom/posts/{id}")
   public NewsroomService.Post get(HttpServletRequest request, @PathVariable UUID id) {
      return this.service.get(token(request), id);
   }

   @PostMapping("/api/newsroom/posts")
   public NewsroomService.Post create(HttpServletRequest request, @RequestBody NewsroomService.Edit body) {
      return this.service.create(token(request), required(body));
   }

   @PutMapping("/api/newsroom/posts/{id}")
   public NewsroomService.Post update(HttpServletRequest request, @PathVariable UUID id, @RequestBody NewsroomService.Edit body) {
      return this.service.update(token(request), id, required(body));
   }

   @PutMapping("/api/newsroom/posts/{id}/correction")
   public NewsroomService.Post correct(HttpServletRequest request, @PathVariable UUID id, @RequestBody JsonNode body) {
      if (body != null && body.isObject()) {
         for (String name : body.propertyNames()) {
            if (!Set.of("title", "body", "format", "revision").contains(name)) {
               throw new AccountFailure(400, "CORRECTION_FIELDS_IMMUTABLE");
            }
         }

         if (body.path("title").isTextual()
            && body.path("body").isTextual()
            && body.path("revision").isIntegralNumber()
            && body.path("revision").canConvertToLong()
            && body.path("revision").asLong() >= 0L
            && (body.path("format").isMissingNode() || body.path("format").isNull() || body.path("format").isTextual())) {
            return this.service
               .correct(
                  token(request),
                  id,
                  new NewsroomService.Correction(
                     body.path("title").asText(),
                     body.path("body").asText(),
                     body.path("format").isTextual() ? body.path("format").asText() : null,
                     body.path("revision").asLong()
                  )
               );
         } else {
            throw new AccountFailure(400, "INVALID_CORRECTION");
         }
      } else {
         throw new AccountFailure(400, "INVALID_CORRECTION");
      }
   }

   @PostMapping("/api/newsroom/posts/{id}/publish")
   public NewsroomService.Post publish(HttpServletRequest request, @PathVariable UUID id, @RequestBody NewsroomController.Revision body) {
      return this.service.publish(token(request), id, required(body).revision());
   }

   @PostMapping("/api/newsroom/posts/{id}/cancel")
   public NewsroomService.Post cancel(HttpServletRequest request, @PathVariable UUID id, @RequestBody NewsroomController.Revision body) {
      return this.service.cancel(token(request), id, required(body).revision());
   }

   @PostMapping("/api/newsroom/posts/{id}/visibility")
   public NewsroomService.Post visibility(HttpServletRequest request, @PathVariable UUID id, @RequestBody NewsroomController.Visibility body) {
      return this.service.visibility(token(request), id, required(body).revision(), body.hidden());
   }

   @PostMapping("/api/newsroom/media")
   public NewsroomMedia.Upload upload(HttpServletRequest request) throws IOException {
      return this.media.upload(token(request), request.getContentType(), request.getInputStream());
   }

   @GetMapping("/api/newsroom/media/{id}")
   public ResponseEntity<byte[]> image(HttpServletRequest request, @PathVariable UUID id) throws IOException {
      return this.media.read(token(request), id);
   }

   @GetMapping("/api/newsroom/posts/{id}/image")
   public ResponseEntity<byte[]> postImage(HttpServletRequest request, @PathVariable UUID id) throws IOException {
      return this.service.image(token(request), id);
   }

   @GetMapping("/newsroom")
   public ResponseEntity<Void> directory() {
      return ((BodyBuilder)ResponseEntity.status(308).header("Location", new String[]{"/newsroom/"})).build();
   }

   @GetMapping("/newsroom/")
   public ResponseEntity<Resource> page() {
      return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/html;charset=UTF-8")).body(new ClassPathResource("static/newsroom/index.html"));
   }

   private static String token(HttpServletRequest request) {
      String value = request.getHeader("Authorization");
      if (value != null && value.startsWith("Bearer ")) {
         return value.substring(7);
      } else {
         throw new AccountFailure(401, "NEWSROOM_SESSION_EXPIRED");
      }
   }

   private static <T> T required(T body) {
      if (body == null) {
         throw new AccountFailure(400, "INVALID_REQUEST");
      } else {
         return body;
      }
   }

   @ExceptionHandler(AccountFailure.class)
   public ResponseEntity<Map<String, String>> failure(AccountFailure failure) {
      return ((BodyBuilder)ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore())).body(Map.of("code", failure.getMessage()));
   }

   @ExceptionHandler(IOException.class)
   public ResponseEntity<Map<String, String>> mediaUnavailable() {
      return ((BodyBuilder)ResponseEntity.status(503).cacheControl(CacheControl.noStore())).body(Map.of("code", "MEDIA_UNAVAILABLE"));
   }

   public record Admin(long telegramUserId) {
   }

   public record Revision(long revision) {
   }

   public record Ticket(String ticket) {
   }

   public record Visibility(long revision, boolean hidden) {
   }
}
