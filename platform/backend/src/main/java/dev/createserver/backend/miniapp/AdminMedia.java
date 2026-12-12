package dev.createserver.backend.miniapp;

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
import java.util.Iterator;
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
public class AdminMedia {
   private final Path root;
   private final JdbcTemplate db;
   private final AdminPublishing publishing;

   public AdminMedia(@Value("${COMPANION_MEDIA_DIR:}") String directory, JdbcTemplate db, AdminPublishing publishing) {
      this.root = directory.isBlank() ? null : Path.of(directory).toAbsolutePath().normalize();
      this.db = db;
      this.publishing = publishing;
   }

   @Transactional
   public AdminPublishing.Post upload(long actor, UUID id, long revision, InputStream input) throws IOException {
      this.publishing.requireDraft(actor, id);
      AdminPublishing.Post post = this.publishing.get(actor, id);
      if (post.revision() != revision) {
         throw new AccountFailure(409, "PUBLICATION_CONFLICT");
      } else if (this.root != null && Files.isDirectory(this.root, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(this.root)) {
         byte[] bytes = input.readNBytes(8388609);
         if (bytes.length <= 8388608 && CompanionMedia.type(bytes) != null && post.delivery().text().length() <= 1024) {
            try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
               Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
               if (!readers.hasNext()) {
                  throw AdminPublishing.invalid();
               }

               ImageReader reader = readers.next();

               try {
                  reader.setInput(stream);
                  long pixels = (long)reader.getWidth(0) * reader.getHeight(0);
                  if (pixels < 1L || pixels > 20000000L) {
                     throw AdminPublishing.invalid();
                  }
               } finally {
                  reader.dispose();
               }
            }

            Path target = this.root.resolve(id + ".img");
            if (Files.isSymbolicLink(target)) {
               throw AdminPublishing.invalid();
            } else {
               Path temp = Files.createTempFile(this.root, "admin-photo-", ".next");

               try {
                  Files.write(temp, bytes);
                  if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                     Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-r--r--"));
                  }

                  Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
               } finally {
                  Files.deleteIfExists(temp);
               }

               this.db.update("UPDATE broadcast_post SET photo_file_id=?,revision=revision+1 WHERE id=?", new Object[]{"upload_" + id, id});
               return this.publishing.get(actor, id);
            }
         } else {
            throw AdminPublishing.invalid();
         }
      } else {
         throw new AccountFailure(503, "MEDIA_UNAVAILABLE");
      }
   }

   public ResponseEntity<byte[]> preview(long actor, UUID id) throws IOException {
      AdminPublishing.Post post = this.publishing.get(actor, id);
      if (this.root != null && post.hasPhoto()) {
         String photo = (String)this.db.queryForObject("SELECT photo_file_id FROM broadcast_post WHERE id=?", String.class, new Object[]{id});
         UUID source = photo.startsWith("upload_") ? UUID.fromString(photo.substring(7)) : id;
         Path path = this.root.resolve(source + ".img");
         if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && Files.size(path) <= 8388608L) {
            byte[] bytes = Files.readAllBytes(path);
            String type = CompanionMedia.type(bytes);
            return type == null
               ? ResponseEntity.notFound().build()
               : ((BodyBuilder)((BodyBuilder)ResponseEntity.ok().cacheControl(CacheControl.noStore()))
                     .contentType(MediaType.parseMediaType(type))
                     .header("X-Content-Type-Options", new String[]{"nosniff"}))
                  .body(bytes);
         } else {
            return ResponseEntity.notFound().build();
         }
      } else {
         return ResponseEntity.notFound().build();
      }
   }
}
