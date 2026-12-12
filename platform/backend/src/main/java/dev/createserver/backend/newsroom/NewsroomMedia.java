package dev.createserver.backend.newsroom;

import dev.createserver.backend.account.AccountFailure;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Iterator;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ResponseEntity.BodyBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NewsroomMedia {
   private final NewsroomAccess access;
   private final JdbcTemplate db;
   private final Clock clock;
   private final Path root;

   public NewsroomMedia(NewsroomAccess access, JdbcTemplate db, Clock clock, @Value("${COMPANION_MEDIA_DIR:}") String directory) {
      this.access = access;
      this.db = db;
      this.clock = clock;
      this.root = directory.isBlank() ? null : Path.of(directory).toAbsolutePath().normalize();
   }

   @Transactional
   public NewsroomMedia.Upload upload(String token, String declaredType, InputStream input) throws IOException {
      long actor = this.access.authorize(token).telegramUserId();
      this.requireRoot();
      if (!Set.of("image/jpeg", "image/png").contains(Objects.toString(declaredType, ""))) {
         throw invalid();
      } else {
         byte[] bytes = input.readNBytes(8388609);
         if (bytes.length != 0 && bytes.length <= 8388608 && declaredType.equals(type(bytes))) {
            try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
               Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
               if (!readers.hasNext()) {
                  throw invalid();
               }

               ImageReader reader = readers.next();

               try {
                  reader.setInput(stream);
                  long width = reader.getWidth(0);
                  long height = reader.getHeight(0);
                  if (width < 1L || height < 1L || width > 8192L || height > 8192L || width * height > 20000000L) {
                     throw invalid();
                  }
               } finally {
                  reader.dispose();
               }
            }

            this.db.queryForObject("SELECT id FROM broadcast_lock WHERE id=1 FOR UPDATE", Integer.class);
            if ((Integer)this.db
                  .queryForObject(
                     "SELECT COUNT(*) FROM newsroom_media WHERE creator_admin=? AND created_at>?",
                     Integer.class,
                     new Object[]{actor, Timestamp.from(this.clock.instant().minusSeconds(3600L))}
                  )
               >= 20) {
               throw new AccountFailure(429, "MEDIA_LIMIT");
            } else {
               UUID id = UUID.randomUUID();
               Path target = this.root.resolve(id + ".img");
               Path temp = Files.createTempFile(this.root, "newsroom-", ".next");

               try {
                  Files.write(temp, bytes);
                  if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                     Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-r--r--"));
                  }

                  Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
               } finally {
                  Files.deleteIfExists(temp);
               }

               this.db
                  .update(
                     "INSERT INTO newsroom_media(id,creator_admin,created_at,mime_type,byte_size) VALUES(?,?,?,?,?)",
                     new Object[]{id, actor, Timestamp.from(this.clock.instant()), declaredType, bytes.length}
                  );
               return new NewsroomMedia.Upload("upload_" + id, "/api/newsroom/media/" + id);
            }
         } else {
            throw invalid();
         }
      }
   }

   void requireUpload(String photo) {
      UUID id;
      try {
         if (photo == null || !photo.startsWith("upload_")) {
            throw invalid();
         }

         id = UUID.fromString(photo.substring(7));
      } catch (IllegalArgumentException var4) {
         throw invalid();
      }

      if ((Integer)this.db.queryForObject("SELECT COUNT(*) FROM newsroom_media WHERE id=?", Integer.class, new Object[]{id}) != 1) {
         throw invalid();
      }
   }

   public ResponseEntity<byte[]> read(String token, UUID id) throws IOException {
      this.access.authorize(token);
      return this.db.queryForObject("SELECT COUNT(*) FROM newsroom_media WHERE id=?", Integer.class, new Object[]{id}) != 1
         ? ResponseEntity.notFound().build()
         : this.file(id);
   }

   ResponseEntity<byte[]> file(UUID id) throws IOException {
      this.requireRoot();
      Path path = this.root.resolve(id + ".img");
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
   }

   private void requireRoot() {
      if (this.root == null || !Files.isDirectory(this.root, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(this.root)) {
         throw new AccountFailure(503, "MEDIA_UNAVAILABLE");
      }
   }

   private static AccountFailure invalid() {
      return new AccountFailure(400, "INVALID_IMAGE");
   }

   private static String type(byte[] bytes) {
      if (bytes.length >= 3 && (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255) {
         return "image/jpeg";
      } else {
         return bytes.length >= 8
               && bytes[0] == -119
               && bytes[1] == 80
               && bytes[2] == 78
               && bytes[3] == 71
               && bytes[4] == 13
               && bytes[5] == 10
               && bytes[6] == 26
               && bytes[7] == 10
            ? "image/png"
            : null;
      }
   }

   public record Upload(String photoFileId, String imageUrl) {
   }
}
