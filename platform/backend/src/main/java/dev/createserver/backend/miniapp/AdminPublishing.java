package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.broadcast.BroadcastService;
import dev.createserver.backend.report.ReportSettings;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AdminPublishing {
   private final JdbcTemplate db;
   private final ReportSettings admins;
   private final BroadcastService broadcasts;
   private final Clock clock;

   public AdminPublishing(JdbcTemplate db, ReportSettings admins, BroadcastService broadcasts, Clock clock) {
      this.db = db;
      this.admins = admins;
      this.broadcasts = broadcasts;
      this.clock = clock;
   }

   public boolean allowed(long actor) {
      return this.admins.admins().contains(actor);
   }

   public void require(long actor) {
      this.admins.require(actor);
   }

   private void lock(long actor) {
      this.require(actor);
      this.db.queryForObject("SELECT id FROM broadcast_lock WHERE id=1 FOR UPDATE", Integer.class);
   }

   private void audit(long actor, UUID id, String action) {
      this.db
         .update(
            "INSERT INTO publication_audit(id,post_id,admin_id,action,occurred_at) VALUES(?,?,?,?,?)",
            new Object[]{UUID.randomUUID(), id, actor, action, Timestamp.from(this.clock.instant())}
         );
   }

   static AccountFailure invalid() {
      return new AccountFailure(400, "INVALID_PUBLICATION");
   }

   @Transactional(readOnly = true)
   public List<AdminPublishing.Recipient> recipients(long actor) {
      this.require(actor);
      return this.db
         .query(
            "SELECT u.id,c.username FROM platform_user u JOIN telegram_identity t ON t.platform_user_id=u.id JOIN account_credentials c ON c.platform_user_id=u.id WHERE u.status='ACTIVE' ORDER BY c.username LIMIT 500",
            (r, n) -> new AdminPublishing.Recipient(r.getObject(1, UUID.class), r.getString(2))
         );
   }

   @Transactional(readOnly = true)
   public List<AdminPublishing.Post> list(long actor) {
      this.require(actor);
      return this.db
         .query("SELECT id FROM broadcast_post ORDER BY created_at DESC LIMIT 50", (r, n) -> r.getObject(1, UUID.class))
         .stream()
         .map(id -> this.get(actor, id))
         .toList();
   }

   @Transactional(readOnly = true)
   public AdminPublishing.Post get(long actor, UUID id) {
      BroadcastService.Post delivery = this.broadcasts.get(actor, id);
      return (AdminPublishing.Post)this.db
         .query(
            "SELECT * FROM broadcast_post WHERE id=?",
            (r, n) -> {
               String title = r.getString("title");
               String text = r.getString("text");
               boolean legacy = title == null;
               List selected = this.db
                  .query(
                     "SELECT t.platform_user_id FROM publication_recipient p JOIN telegram_identity t ON t.telegram_user_id=p.telegram_user_id WHERE p.post_id=?",
                     (s, k) -> s.getObject(1, UUID.class),
                     new Object[]{id}
                  );
               return new AdminPublishing.Post(
                  id,
                  r.getLong("revision"),
                  legacy ? text.lines().findFirst().orElse("Публикация") : title,
                  legacy ? text : text.substring(Math.min(text.length(), title.length() + 2)),
                  Objects.toString(r.getString("publication_kind"), "NEWS"),
                  r.getString("release_version"),
                  r.getBoolean("send_telegram"),
                  r.getBoolean("show_launcher"),
                  r.getBoolean("show_changelog"),
                  r.getString("audience"),
                  selected,
                  r.getBoolean("hidden"),
                  r.getString("photo_file_id") != null,
                  delivery
               );
            },
            new Object[]{id}
         )
         .getFirst();
   }

   public AdminPublishing.Post save(long actor, AdminPublishing.Edit e) {
      this.lock(actor);
      if (e != null
         && e.id() != null
         && e.title() != null
         && !e.title().isBlank()
         && e.title().length() <= 120
         && e.body() != null
         && e.body().length() <= 3800
         && !e.title().codePoints().anyMatch(Character::isISOControl)
         && !e.body().codePoints().anyMatch(c -> Character.isISOControl(c) && c != 10 && c != 9)
         && Set.of("NEWS", "UPDATE", "MAINTENANCE", "IMPORTANT").contains(Objects.toString(e.kind(), ""))
         && Set.of("ALL", "SELECTED", "SELF").contains(Objects.toString(e.audience(), ""))
         && e.recipients() != null
         && e.recipients().size() <= 100
         && (e.telegram() || e.launcher())
         && (e.audience().equals("ALL") || !e.launcher())
         && (!e.changelog() || e.launcher() && e.kind().equals("UPDATE"))) {
         if (!e.kind().equals("UPDATE")
            || e.releaseVersion() != null && e.releaseVersion().matches("[0-9]{1,5}\\.[0-9]{1,5}\\.[0-9]{1,5}(?:\\.[0-9]{1,5})?(?:-[A-Za-z0-9.-]{1,20})?")) {
            String photo = null;
            if (e.photoSource() != null) {
               List source = this.db
                  .query(
                     "SELECT photo_file_id,status FROM broadcast_post WHERE id=?",
                     (r, n) -> new String[]{r.getString(1), r.getString(2)},
                     new Object[]{e.photoSource()}
                  );
               if (source.isEmpty() || ((String[])source.getFirst())[0] == null) {
                  throw invalid();
               }

               photo = ((String[])source.getFirst())[0];
               if (photo.startsWith("upload_") && !e.photoSource().equals(e.id()) && !Set.of("QUEUED", "COMPLETED").contains(((String[])source.getFirst())[1])) {
                  throw invalid();
               }
            }

            List<String> formats = this.db.query("SELECT content_format FROM broadcast_post WHERE id=?", (r, n) -> r.getString(1), new Object[]{e.id()});
            String body = !formats.isEmpty() && "MARKDOWN".equals(formats.getFirst()) ? e.body() : e.body().strip();
            String text;
            if ((text = e.title().strip() + "\n\n" + body).length() > (photo == null ? 4000 : 1024)) {
               throw invalid();
            } else {
               List old = this.db
                  .query("SELECT status,revision FROM broadcast_post WHERE id=?", (r, n) -> Map.entry(r.getString(1), r.getLong(2)), new Object[]{e.id()});
               if (old.isEmpty()) {
                  if (e.revision() != 0L) {
                     throw new AccountFailure(409, "PUBLICATION_CONFLICT");
                  }

                  this.broadcasts.create(new BroadcastService.Draft(e.id(), actor, text, photo));
               } else {
                  if (!Set.of("DRAFT", "COMPLETED").contains(((Entry)old.getFirst()).getKey()) || (Long)((Entry)old.getFirst()).getValue() != e.revision()) {
                     throw new AccountFailure(409, "PUBLICATION_CONFLICT");
                  }

                  if (((String)((Entry)old.getFirst()).getKey()).equals("COMPLETED")) {
                     AdminPublishing.Post prior = this.get(actor, e.id());
                     if (prior.telegram() == e.telegram()
                        && prior.launcher() == e.launcher()
                        && prior.changelog() == e.changelog()
                        && prior.audience().equals(e.audience())
                        && prior.kind().equals(e.kind())
                        && Objects.equals(prior.releaseVersion(), e.releaseVersion())
                        && Objects.equals(e.photoSource(), prior.hasPhoto() ? e.id() : null)
                        && new HashSet<>(prior.recipients()).equals(new HashSet<>(e.recipients()))) {
                        this.db
                           .update("UPDATE broadcast_post SET text=?,title=?,revision=revision+1 WHERE id=?", new Object[]{text, e.title().strip(), e.id()});
                        this.audit(actor, e.id(), "EDIT_FEED");
                        return this.get(actor, e.id());
                     }

                     throw new AccountFailure(409, "PUBLICATION_CONFLICT");
                  }
               }

               this.db
                  .update(
                     "UPDATE broadcast_post SET text=?,photo_file_id=?,title=?,publication_kind=?,release_version=?,send_telegram=?,show_launcher=?,show_changelog=?,audience=?,revision=revision+1 WHERE id=?",
                     new Object[]{
                        text,
                        photo,
                        e.title().strip(),
                        e.kind(),
                        e.kind().equals("UPDATE") ? e.releaseVersion() : null,
                        e.telegram(),
                        e.launcher(),
                        e.changelog(),
                        e.audience(),
                        e.id()
                     }
                  );
               this.db.update("DELETE FROM publication_recipient WHERE post_id=?", new Object[]{e.id()});
               if (e.audience().equals("SELF")) {
                  this.db.update("INSERT INTO publication_recipient(post_id,telegram_user_id) VALUES(?,?)", new Object[]{e.id(), actor});
               }

               if (e.audience().equals("SELECTED")) {
                  if (e.recipients().isEmpty() || new HashSet<>(e.recipients()).size() != e.recipients().size()) {
                     throw invalid();
                  }

                  for (UUID id : e.recipients()) {
                     List ids = this.db
                        .query(
                           "SELECT t.telegram_user_id FROM telegram_identity t JOIN platform_user u ON u.id=t.platform_user_id WHERE u.id=? AND u.status='ACTIVE'",
                           (r, n) -> r.getLong(1),
                           new Object[]{id}
                        );
                     if (ids.isEmpty()) {
                        throw invalid();
                     }

                     this.db.update("INSERT INTO publication_recipient(post_id,telegram_user_id) VALUES(?,?)", new Object[]{e.id(), ids.getFirst()});
                  }
               }

               this.audit(actor, e.id(), "SAVE");
               return this.get(actor, e.id());
            }
         } else {
            throw invalid();
         }
      } else {
         throw invalid();
      }
   }

   public AdminPublishing.Post publish(long actor, UUID id, long revision) {
      this.lock(actor);
      AdminPublishing.Post post = this.get(actor, id);
      if (post.revision() != revision) {
         throw new AccountFailure(409, "PUBLICATION_CONFLICT");
      } else {
         this.broadcasts.publish(actor, id);
         this.audit(actor, id, "PUBLISH");
         return this.get(actor, id);
      }
   }

   public AdminPublishing.Post hide(long actor, UUID id, boolean hidden) {
      this.lock(actor);
      this.get(actor, id);
      this.db.update("UPDATE broadcast_post SET hidden=? WHERE id=?", new Object[]{hidden, id});
      this.audit(actor, id, hidden ? "HIDE" : "SHOW");
      return this.get(actor, id);
   }

   public void requireDraft(long actor, UUID id) {
      this.lock(actor);
      if (!this.get(actor, id).delivery().status().equals("DRAFT")) {
         throw new AccountFailure(409, "POST_NOT_DRAFT");
      }
   }

   public record Edit(
      UUID id,
      long revision,
      String title,
      String body,
      String kind,
      String releaseVersion,
      boolean telegram,
      boolean launcher,
      boolean changelog,
      String audience,
      List<UUID> recipients,
      UUID photoSource
   ) {
   }

   public record Post(
      UUID id,
      long revision,
      String title,
      String body,
      String kind,
      String releaseVersion,
      boolean telegram,
      boolean launcher,
      boolean changelog,
      String audience,
      List<UUID> recipients,
      boolean hidden,
      boolean hasPhoto,
      BroadcastService.Post delivery
   ) {
   }

   public record Recipient(UUID id, String username) {
   }
}
