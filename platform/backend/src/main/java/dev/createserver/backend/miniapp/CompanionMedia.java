package dev.createserver.backend.miniapp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ResponseEntity.BodyBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CompanionMedia {
   private final JdbcTemplate db;
   private final Path root;

   public CompanionMedia(JdbcTemplate db, @Value("${COMPANION_MEDIA_DIR:}") String root) {
      this.db = db;
      this.root = root.isBlank() ? null : Path.of(root).toAbsolutePath().normalize();
   }

   @GetMapping("/api/internal/companion/media")
   public List<CompanionMedia.Photo> photos() {
      return this.db
         .query(
            "SELECT id,photo_file_id FROM broadcast_post WHERE status IN ('QUEUED','COMPLETED') AND confirmed_at IS NOT NULL AND photo_file_id IS NOT NULL AND photo_file_id NOT LIKE 'upload_%' ORDER BY confirmed_at DESC LIMIT 50",
            (r, n) -> new CompanionMedia.Photo(r.getObject(1, UUID.class), r.getString(2))
         );
   }

   @GetMapping({"/api/mini-app/media/{id}", "/api/launcher/news/{id}/image"})
   public ResponseEntity<byte[]> photo(@PathVariable UUID id) throws IOException {
      List<String> photos = this.db
         .query(
            "SELECT photo_file_id FROM broadcast_post WHERE id=? AND status IN ('QUEUED','COMPLETED') AND confirmed_at IS NOT NULL AND photo_file_id IS NOT NULL AND show_launcher=TRUE AND hidden=FALSE",
            (r, n) -> r.getString(1),
            new Object[]{id}
         );
      if (this.root != null && !photos.isEmpty()) {
         UUID source;
         try {
            source = photos.getFirst().startsWith("upload_") ? UUID.fromString(photos.getFirst().substring(7)) : id;
         } catch (IllegalArgumentException var7) {
            return ResponseEntity.notFound().build();
         }

         Path path = this.root.resolve(source + ".img");
         if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && Files.size(path) <= 8388608L) {
            byte[] bytes = Files.readAllBytes(path);
            String type = type(bytes);
            return type == null
               ? ResponseEntity.notFound().build()
               : ((BodyBuilder)((BodyBuilder)ResponseEntity.ok().contentType(MediaType.parseMediaType(type)).cacheControl(CacheControl.noStore()))
                     .header("X-Content-Type-Options", new String[]{"nosniff"}))
                  .body(bytes);
         } else {
            return ResponseEntity.notFound().build();
         }
      } else {
         return ResponseEntity.notFound().build();
      }
   }

   static String type(byte[] b) {
      if (b.length >= 3 && (b[0] & 255) == 255 && (b[1] & 255) == 216 && (b[2] & 255) == 255) {
         return "image/jpeg";
      } else {
         return b.length >= 8 && b[0] == -119 && b[1] == 80 && b[2] == 78 && b[3] == 71 && b[4] == 13 && b[5] == 10 && b[6] == 26 && b[7] == 10
            ? "image/png"
            : null;
      }
   }

   public record Photo(UUID id, String fileId) {
   }
}
