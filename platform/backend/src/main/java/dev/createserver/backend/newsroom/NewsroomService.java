package dev.createserver.backend.newsroom;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.broadcast.BroadcastService;
import dev.createserver.backend.miniapp.AdminPublishing;
import dev.createserver.backend.publication.PublicationMarkdown;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class NewsroomService {
   private final JdbcTemplate db;
   private final Clock clock;
   private final NewsroomAccess access;
   private final AdminPublishing publishing;
   private final BroadcastService broadcasts;
   private final NewsroomMedia media;

   public NewsroomService(JdbcTemplate db, Clock clock, NewsroomAccess access, AdminPublishing publishing, BroadcastService broadcasts, NewsroomMedia media) {
      this.db = db;
      this.clock = clock;
      this.access = access;
      this.publishing = publishing;
      this.broadcasts = broadcasts;
      this.media = media;
   }

   private void lock() {
      this.db.queryForObject("SELECT id FROM broadcast_lock WHERE id=1 FOR UPDATE", Integer.class);
   }

   private static AccountFailure fail(int status, String code) {
      return new AccountFailure(status, code);
   }

   private long actor(String token) {
      return this.access.authorize(token).telegramUserId();
   }

   public List<NewsroomService.Post> list(String token) {
      long actor = this.actor(token);
      return this.publishing.list(actor).stream().map(p -> this.view(actor, p.id())).toList();
   }

   public List<AdminPublishing.Recipient> recipients(String token) {
      return this.publishing.recipients(this.actor(token));
   }

   public NewsroomService.Post get(String token, UUID id) {
      return this.view(this.actor(token), id);
   }

   public NewsroomService.Post create(String token, NewsroomService.Edit edit) {
      long actor = this.actor(token);
      this.lock();
      if (edit != null && edit.commandId() != null) {
         boolean existing = (Integer)this.db.queryForObject("SELECT COUNT(*) FROM broadcast_post WHERE id=?", Integer.class, new Object[]{edit.commandId()})
            != 0;
         if (existing) {
            NewsroomService.Post post = this.view(actor, edit.commandId());
            if (!this.same(actor, post, edit)) {
               throw fail(409, "POST_CONFLICT");
            } else {
               return post;
            }
         } else {
            return this.save(actor, edit.commandId(), edit, null);
         }
      } else {
         throw fail(400, "INVALID_PUBLICATION");
      }
   }

   private boolean same(long actor, NewsroomService.Post p, NewsroomService.Edit e) {
      String version = e.releaseVersion() != null && e.releaseVersion().startsWith("v") ? e.releaseVersion().substring(1) : e.releaseVersion();
      String audience = e.audience() == null ? "ALL" : e.audience();
      boolean changelog = e.changelog() != null ? e.changelog() : "UPDATE".equals(e.kind()) && e.publishLauncher();
      Set<UUID> recipients = (Set<UUID>)(audience.equals("SELF")
         ? Set.of((UUID)this.db.queryForObject("SELECT platform_user_id FROM telegram_identity WHERE telegram_user_id=?", UUID.class, new Object[]{actor}))
         : new HashSet<>(audience.equals("ALL") ? List.of() : (e.recipients() == null ? List.of() : e.recipients())));
      String format = PublicationMarkdown.format(e.format(), p.format());
      return Objects.equals(p.title(), e.title() == null ? null : e.title().strip())
         && Objects.equals(p.body(), e.body() == null ? null : (format.equals("MARKDOWN") ? e.body() : e.body().strip()))
         && Objects.equals(p.kind(), e.kind())
         && Objects.equals(p.releaseVersion(), "UPDATE".equals(e.kind()) ? version : null)
         && Objects.equals(p.photoFileId(), e.photoFileId())
         && p.publishTelegram() == e.publishTelegram()
         && p.publishLauncher() == e.publishLauncher()
         && Objects.equals(p.audience(), audience)
         && p.changelog() == changelog
         && new HashSet<>(p.recipients()).equals(recipients)
         && p.format().equals(PublicationMarkdown.format(e.format(), p.format()));
   }

   public NewsroomService.Post update(String token, UUID id, NewsroomService.Edit edit) {
      long actor = this.actor(token);
      this.lock();
      NewsroomService.Post prior = this.view(actor, id);
      if (edit == null || !prior.status().equals("DRAFT")) {
         throw fail(409, "POST_NOT_DRAFT");
      } else if (prior.revision() != edit.revision()) {
         throw fail(409, "STALE_DRAFT");
      } else {
         return this.save(actor, id, edit, prior);
      }
   }

   private NewsroomService.Post save(long actor, UUID id, NewsroomService.Edit e, NewsroomService.Post prior) {
      if (e.title() != null && e.body() != null && !e.title().isBlank() && e.title().length() <= 120 && e.body().length() <= 3800) {
         String format = PublicationMarkdown.format(e.format(), prior == null ? "PLAIN" : prior.format());
         String title = e.title().strip();
         String body = format.equals("MARKDOWN") ? e.body() : e.body().strip();
         String text = title + "\n\n" + body;
         String photo = e.photoFileId();
         if (photo != null && (prior == null || !Objects.equals(photo, prior.photoFileId()))) {
            this.media.requireUpload(photo);
         }

         if (text.length() > (photo == null ? 4000 : 1024)) {
            throw fail(400, "PUBLICATION_TOO_LONG");
         } else {
            if (format.equals("MARKDOWN")) {
               PublicationMarkdown.validate(title, body, photo != null);
            }

            String version = e.releaseVersion();
            if (version != null && version.startsWith("v")) {
               version = version.substring(1);
            }

            if (version != null && version.length() > 40) {
               throw fail(400, "INVALID_PUBLICATION");
            } else {
               String audience = e.audience() != null ? e.audience() : (prior == null ? "ALL" : prior.audience());
               List<UUID> recipients = e.recipients() != null ? e.recipients() : (prior == null ? List.of() : prior.recipients());
               boolean changelog = e.changelog() != null
                  ? e.changelog()
                  : (prior == null ? "UPDATE".equals(e.kind()) && e.publishLauncher() : prior.changelog());
               if (prior == null) {
                  this.broadcasts.create(new BroadcastService.Draft(id, actor, text, photo));
               } else {
                  this.db.update("UPDATE broadcast_post SET photo_file_id=? WHERE id=?", new Object[]{photo, id});
               }

               this.db.update("UPDATE broadcast_post SET content_format=? WHERE id=?", new Object[]{format, id});
               this.publishing
                  .save(
                     actor,
                     new AdminPublishing.Edit(
                        id,
                        prior == null ? 0L : prior.revision(),
                        title,
                        body,
                        e.kind(),
                        version,
                        e.publishTelegram(),
                        e.publishLauncher(),
                        changelog,
                        audience,
                        recipients,
                        photo == null ? null : id
                     )
                  );
               this.db
                  .update(
                     "UPDATE broadcast_post SET content_format=?,newsroom_updated_at=? WHERE id=?",
                     new Object[]{format, Timestamp.from(this.clock.instant()), id}
                  );
               return this.view(actor, id);
            }
         }
      } else {
         throw fail(400, "INVALID_PUBLICATION");
      }
   }

   public NewsroomService.Post publish(String token, UUID id, long revision) {
      long actor = this.actor(token);
      this.lock();
      NewsroomService.Post prior = this.view(actor, id);
      if (Set.of("QUEUED", "COMPLETED").contains(prior.status())) {
         return prior;
      } else if (!prior.status().equals("DRAFT")) {
         throw fail(409, "POST_NOT_DRAFT");
      } else if (prior.revision() != revision) {
         throw fail(409, "STALE_DRAFT");
      } else {
         this.publishing.publish(actor, id, revision);
         this.db.update("UPDATE broadcast_post SET newsroom_updated_at=? WHERE id=?", new Object[]{Timestamp.from(this.clock.instant()), id});
         return this.view(actor, id);
      }
   }

   public NewsroomService.Post cancel(String token, UUID id, long revision) {
      long actor = this.actor(token);
      this.lock();
      NewsroomService.Post prior = this.view(actor, id);
      if (prior.status().equals("CANCELLED")) {
         return prior;
      } else if (!prior.status().equals("DRAFT")) {
         throw fail(409, "POST_NOT_DRAFT");
      } else if (prior.revision() != revision) {
         throw fail(409, "STALE_DRAFT");
      } else {
         this.broadcasts.cancel(actor, id);
         this.db
            .update("UPDATE broadcast_post SET revision=revision+1,newsroom_updated_at=? WHERE id=?", new Object[]{Timestamp.from(this.clock.instant()), id});
         this.audit(actor, id, "CANCEL");
         return this.view(actor, id);
      }
   }

   public NewsroomService.Post visibility(String token, UUID id, long revision, boolean hidden) {
      long actor = this.actor(token);
      this.lock();
      NewsroomService.Post prior = this.view(actor, id);
      if (!Set.of("QUEUED", "COMPLETED").contains(prior.status())) {
         throw fail(409, "POST_NOT_PUBLISHED");
      } else if (prior.revision() != revision) {
         throw fail(409, "STALE_DRAFT");
      } else {
         if (prior.hidden() != hidden) {
            this.publishing.hide(actor, id, hidden);
            this.db
               .update("UPDATE broadcast_post SET revision=revision+1,newsroom_updated_at=? WHERE id=?", new Object[]{Timestamp.from(this.clock.instant()), id});
         }

         return this.view(actor, id);
      }
   }

   public NewsroomService.Post correct(String token, UUID id, NewsroomService.Correction edit) {
      long actor = this.actor(token);
      this.lock();
      NewsroomService.Post prior = this.view(actor, id);
      if (Set.of("QUEUED", "COMPLETED").contains(prior.status()) && prior.publishLauncher()) {
         if (edit == null || edit.revision() != prior.revision()) {
            throw fail(409, "STALE_DRAFT");
         } else if (edit.title() != null
            && !edit.title().isBlank()
            && edit.title().length() <= 120
            && edit.body() != null
            && edit.body().length() <= 3800
            && !edit.title().codePoints().anyMatch(Character::isISOControl)
            && !edit.body().codePoints().anyMatch(c -> Character.isISOControl(c) && c != 10 && c != 9)) {
            String format = PublicationMarkdown.format(edit.format(), prior.format());
            String title = edit.title().strip();
            String body = format.equals("MARKDOWN") ? edit.body() : edit.body().strip();
            if (title.length() + 2 + body.length() > 4000) {
               throw fail(400, "PUBLICATION_TOO_LONG");
            } else if (format.equals("MARKDOWN") && PublicationMarkdown.body(body).plain().length() > 4000) {
               throw fail(400, "MARKDOWN_TOO_LONG");
            } else if (prior.title().equals(title) && prior.body().equals(body) && prior.format().equals(format)) {
               return prior;
            } else {
               this.db.update("DELETE FROM publication_correction WHERE post_id=?", new Object[]{id});
               this.db
                  .update(
                     "INSERT INTO publication_correction(post_id,title,body,content_format,updated_at) VALUES(?,?,?,?,?)",
                     new Object[]{id, title, body, format, Timestamp.from(this.clock.instant())}
                  );
               this.db
                  .update(
                     "UPDATE broadcast_post SET revision=revision+1,newsroom_updated_at=? WHERE id=?", new Object[]{Timestamp.from(this.clock.instant()), id}
                  );
               this.audit(actor, id, "CORRECT");
               return this.view(actor, id);
            }
         } else {
            throw fail(400, "INVALID_PUBLICATION");
         }
      } else {
         throw fail(409, "POST_NOT_CORRECTABLE");
      }
   }

   public ResponseEntity<byte[]> image(String token, UUID id) throws IOException {
      long actor = this.actor(token);
      NewsroomService.Post post = this.view(actor, id);
      if (post.photoFileId() == null) {
         return ResponseEntity.notFound().build();
      } else {
         UUID source;
         try {
            source = post.photoFileId().startsWith("upload_") ? UUID.fromString(post.photoFileId().substring(7)) : id;
         } catch (IllegalArgumentException var8) {
            return ResponseEntity.notFound().build();
         }

         return this.media.file(source);
      }
   }

   private void audit(long actor, UUID id, String action) {
      this.db
         .update(
            "INSERT INTO publication_audit(id,post_id,admin_id,action,occurred_at) VALUES(?,?,?,?,?)",
            new Object[]{UUID.randomUUID(), id, actor, action, Timestamp.from(this.clock.instant())}
         );
   }

   private NewsroomService.Post view(long actor, UUID id) {
      AdminPublishing.Post p = this.publishing.get(actor, id);
      BroadcastService.Post delivery = p.delivery();
      return (NewsroomService.Post)this.db
         .query(
            "SELECT photo_file_id,created_at,confirmed_at,newsroom_updated_at,content_format FROM broadcast_post WHERE id=?",
            (r, n) -> {
               String photo = r.getString(1);
               Instant created = r.getTimestamp(2).toInstant();
               Instant published = r.getTimestamp(3) == null ? null : r.getTimestamp(3).toInstant();
               Instant updated = r.getTimestamp(4) == null ? created : r.getTimestamp(4).toInstant();
               String body = p.body();
               String title = p.title();
               String format = r.getString(5);
               if (this.db.queryForObject("SELECT title FROM broadcast_post WHERE id=?", String.class, new Object[]{id}) == null) {
                  String text = delivery.text().replace("\r\n", "\n").strip();
                  int newline = text.indexOf(10);
                  body = newline < 0 ? "" : text.substring(newline + 1).strip();
               }

               List<String[]> corrections = this.db
                  .query(
                     "SELECT title,body,content_format FROM publication_correction WHERE post_id=?",
                     (c, k) -> new String[]{c.getString(1), c.getString(2), c.getString(3)},
                     new Object[]{id}
                  );
               if (!corrections.isEmpty()) {
                  title = corrections.getFirst()[0];
                  body = corrections.getFirst()[1];
                  format = corrections.getFirst()[2];
               }

               long eligible = p.telegram()
                  ? (p.audience().equals("SELF") ? 1L : (p.audience().equals("SELECTED") ? p.recipients().size() : delivery.eligible()))
                  : 0L;
               return new NewsroomService.Post(
                  id,
                  title,
                  p.kind(),
                  p.releaseVersion(),
                  body,
                  photo,
                  photo == null ? null : "/api/newsroom/posts/" + id + "/image",
                  p.telegram(),
                  p.launcher(),
                  delivery.status(),
                  p.revision(),
                  created,
                  updated,
                  published,
                  eligible,
                  delivery.total(),
                  delivery.sent(),
                  delivery.failed(),
                  delivery.uncertain(),
                  delivery.pending(),
                  p.audience(),
                  p.recipients(),
                  p.hidden(),
                  p.changelog(),
                  format,
                  !corrections.isEmpty()
               );
            },
            new Object[]{id}
         )
         .getFirst();
   }

   public record Correction(String title, String body, String format, long revision) {
   }

   public record Edit(
      UUID commandId,
      String title,
      String kind,
      String releaseVersion,
      String body,
      String photoFileId,
      boolean publishTelegram,
      boolean publishLauncher,
      long revision,
      String audience,
      List<UUID> recipients,
      Boolean changelog,
      String format
   ) {
      public Edit(
         UUID commandId,
         String title,
         String kind,
         String releaseVersion,
         String body,
         String photoFileId,
         boolean publishTelegram,
         boolean publishLauncher,
         long revision,
         String audience,
         List<UUID> recipients,
         Boolean changelog
      ) {
         this(commandId, title, kind, releaseVersion, body, photoFileId, publishTelegram, publishLauncher, revision, audience, recipients, changelog, null);
      }
   }

   public record Post(
      UUID id,
      String title,
      String kind,
      String releaseVersion,
      String body,
      String photoFileId,
      String imageUrl,
      boolean publishTelegram,
      boolean publishLauncher,
      String status,
      long revision,
      Instant createdAt,
      Instant updatedAt,
      Instant publishedAt,
      long eligible,
      long total,
      long sent,
      long failed,
      long uncertain,
      long pending,
      String audience,
      List<UUID> recipients,
      boolean hidden,
      boolean changelog,
      String format,
      boolean launcherCorrected
   ) {
   }
}
