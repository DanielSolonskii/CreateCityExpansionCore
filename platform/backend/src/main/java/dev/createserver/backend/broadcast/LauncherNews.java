package dev.createserver.backend.broadcast;

import dev.createserver.backend.publication.PublicationMarkdown;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LauncherNews {
   private static final Pattern RELEASE = Pattern.compile(
      "^(?:#update|обновление)\\s+v?(\\d{1,5}\\.\\d{1,5}(?:\\.\\d{1,5}){1,2}(?:-[A-Za-z0-9.-]{1,32})?)\\s*$", 66
   );
   private final JdbcTemplate db;

   public LauncherNews(JdbcTemplate db) {
      this.db = db;
   }

   static LauncherNews.Item project(UUID id, String text, Instant publishedAt, boolean photo) {
      String normalized = text.replace("\r\n", "\n").strip();
      String[] lines = normalized.split("\n", 2);
      Matcher match = RELEASE.matcher(lines[0].strip());
      String version = match.matches() ? match.group(1) : null;
      String body = version == null ? normalized : (lines.length == 2 ? lines[1].strip() : "");
      String title = version == null ? normalized.lines().findFirst().orElse("Новости RE:CREATED") : "Обновление " + version;
      if (title.isBlank()) {
         title = "Новости RE:CREATED";
      }

      return new LauncherNews.Item(id, title.substring(0, Math.min(120, title.length())), body, version, publishedAt, photo);
   }

   @Transactional(readOnly = true)
   public List<LauncherNews.Item> list() {
      return this.list(false);
   }

   @Transactional(readOnly = true)
   public List<LauncherNews.Item> list(boolean includeMarkdown) {
      return this.db
         .query(
            "SELECT p.*,c.title AS corrected_title,c.body AS corrected_body,c.content_format AS corrected_format FROM broadcast_post p LEFT JOIN publication_correction c ON c.post_id=p.id WHERE p.status IN ('QUEUED','COMPLETED') AND p.confirmed_at IS NOT NULL AND p.show_launcher=TRUE AND p.hidden=FALSE ORDER BY p.confirmed_at DESC,p.id DESC LIMIT 50",
            (rs, n) -> {
               LauncherNews.Item legacy = project(
                  rs.getObject("id", UUID.class), rs.getString("text"), rs.getTimestamp("confirmed_at").toInstant(), rs.getString("photo_file_id") != null
               );
               String title = rs.getString("title");
               String body = title == null ? legacy.body() : rs.getString("text").substring(Math.min(rs.getString("text").length(), title.length() + 2));
               String format = rs.getString("content_format");
               if (rs.getString("corrected_title") != null) {
                  title = rs.getString("corrected_title");
                  body = rs.getString("corrected_body");
                  format = rs.getString("corrected_format");
               }

               if (title == null) {
                  title = legacy.title();
               }

               boolean markdown = "MARKDOWN".equals(format);
               return new LauncherNews.Item(
                  legacy.id(),
                  title,
                  markdown ? PublicationMarkdown.body(body).plain() : body,
                  rs.getString("title") == null ? legacy.releaseVersion() : (rs.getBoolean("show_changelog") ? rs.getString("release_version") : null),
                  legacy.publishedAt(),
                  legacy.hasPhoto(),
                  legacy.imageUrl(),
                  format,
                  markdown && includeMarkdown ? body : null
               );
            }
         );
   }

   public record Item(
      UUID id, String title, String body, String releaseVersion, Instant publishedAt, boolean hasPhoto, String imageUrl, String format, String markdownBody
   ) {
      public Item(UUID id, String title, String body, String releaseVersion, Instant publishedAt, boolean hasPhoto) {
         this(id, title, body, releaseVersion, publishedAt, hasPhoto, hasPhoto ? "/api/launcher/news/" + id + "/image" : null, "PLAIN", null);
      }

      public Item(UUID id, String title, String body, String releaseVersion, Instant publishedAt, boolean hasPhoto, String imageUrl) {
         this(id, title, body, releaseVersion, publishedAt, hasPhoto, imageUrl, "PLAIN", null);
      }
   }
}
