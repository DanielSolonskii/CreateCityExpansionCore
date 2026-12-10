package dev.createserver.backend.broadcast;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.publication.PublicationMarkdown;
import dev.createserver.backend.report.ReportSettings;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class BroadcastService {
   private final JdbcTemplate db;
   private final Clock clock;
   private final ReportSettings admins;

   public BroadcastService(JdbcTemplate db, Clock clock, ReportSettings admins) {
      this.db = db;
      this.clock = clock;
      this.admins = admins;
   }

   private void lock(long admin) {
      this.admins.require(admin);
      this.db.queryForObject("SELECT id FROM broadcast_lock WHERE id=1 FOR UPDATE", Integer.class);
   }

   private Timestamp now() {
      return Timestamp.from(this.clock.instant());
   }

   private AccountFailure fail(int status, String code) {
      return new AccountFailure(status, code);
   }

   public BroadcastService.Post create(BroadcastService.Draft draft) {
      if (draft == null) {
         throw this.fail(400, "INVALID_POST");
      } else {
         this.lock(draft.telegramUserId());
         String text = draft.text();
         String photo = draft.photoFileId();
         if (draft.commandId() != null
            && text != null
            && text.length() <= (photo == null ? 4000 : 1024)
            && !text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != 10 && c != 9)
            && (photo != null || !text.isBlank())
            && (photo == null || photo.matches("[A-Za-z0-9_-]{1,512}"))) {
            List existing = this.db.queryForList("SELECT id FROM broadcast_post WHERE id=?", new Object[]{draft.commandId()});
            if (!existing.isEmpty()) {
               BroadcastService.Post p = this.read(draft.commandId());
               if (p.creatorAdmin() == draft.telegramUserId() && p.text().equals(text) && Objects.equals(p.photoFileId(), photo)) {
                  return p;
               } else {
                  throw this.fail(409, "POST_CONFLICT");
               }
            } else if ((Long)this.db
                  .queryForObject(
                     "SELECT COUNT(*) FROM broadcast_post WHERE creator_admin=? AND created_at>?",
                     Long.class,
                     new Object[]{draft.telegramUserId(), Timestamp.from(this.clock.instant().minusSeconds(3600L))}
                  )
               >= 10L) {
               throw this.fail(429, "POST_LIMIT");
            } else {
               this.db
                  .update(
                     "INSERT INTO broadcast_post(id,creator_admin,text,photo_file_id,status,created_at) VALUES(?,?,?,?,'DRAFT',?)",
                     new Object[]{draft.commandId(), draft.telegramUserId(), text, photo, this.now()}
                  );
               return this.read(draft.commandId());
            }
         } else {
            throw this.fail(400, "INVALID_POST");
         }
      }
   }

   public BroadcastService.Post publish(long admin, UUID id) {
      this.lock(admin);
      BroadcastService.Post p = this.read(id);
      if (p.status().equals("QUEUED") || p.status().equals("COMPLETED")) {
         return p;
      } else if (!p.status().equals("DRAFT")) {
         throw this.fail(409, "POST_NOT_DRAFT");
      } else {
         Map options = this.db
            .queryForMap("SELECT publication_kind,send_telegram,audience,title,content_format FROM broadcast_post WHERE id=?", new Object[]{id});
         if ("MARKDOWN".equals(options.get("content_format"))) {
            String title = Objects.toString(options.get("title"), "");
            String body = title.isEmpty() ? p.text() : p.text().substring(Math.min(p.text().length(), title.length() + 2));
            PublicationMarkdown.validate(title, body, p.photoFileId() != null);
         }

         boolean maintenance = "MAINTENANCE".equals(options.get("publication_kind"))
            || p.text().strip().toLowerCase(Locale.ROOT).startsWith("#maintenance")
            || p.text().strip().toLowerCase(Locale.ROOT).startsWith("технические работы");
         if (Boolean.TRUE.equals(options.get("send_telegram"))) {
            if ("SELF".equals(options.get("audience"))) {
               this.db
                  .update(
                     "INSERT INTO broadcast_delivery(post_id,telegram_user_id,state,next_attempt_at) SELECT post_id,telegram_user_id,'PENDING',? FROM publication_recipient WHERE post_id=?",
                     new Object[]{this.now(), id}
                  );
            } else {
               String string = "INSERT INTO broadcast_delivery(post_id,telegram_user_id,state,next_attempt_at) SELECT ?,t.telegram_user_id,'PENDING',? FROM telegram_identity t JOIN platform_user u ON u.id=t.platform_user_id LEFT JOIN companion_preferences pref ON pref.platform_user_id=u.id WHERE u.status='ACTIVE' AND COALESCE("
                  + (maintenance ? "pref.maintenance" : "pref.news")
                  + ",TRUE)=TRUE"
                  + (
                     "SELECTED".equals(options.get("audience"))
                        ? " AND EXISTS (SELECT 1 FROM publication_recipient r WHERE r.post_id=? AND r.telegram_user_id=t.telegram_user_id)"
                        : ""
                  );
               Object[] objectArray;
               if ("SELECTED".equals(options.get("audience"))) {
                  Object[] objectArray2 = new Object[]{id, this.now(), null};
                  objectArray = objectArray2;
                  objectArray2[2] = id;
               } else {
                  Object[] objectArray3 = new Object[]{id, null};
                  objectArray = objectArray3;
                  objectArray3[1] = this.now();
               }

               this.db.update(string, objectArray);
            }
         }

         this.db.update("UPDATE broadcast_post SET status='QUEUED',confirmed_at=? WHERE id=?", new Object[]{this.now(), id});
         this.complete();
         return this.read(id);
      }
   }

   private void requireLegacyDraft(long admin, UUID id) {
      this.lock(admin);
      List<Boolean> rows = this.db
         .query("SELECT title,revision FROM broadcast_post WHERE id=?", (r, n) -> r.getString(1) != null || r.getLong(2) > 0L, new Object[]{id});
      if (rows.isEmpty()) {
         throw this.fail(404, "POST_NOT_FOUND");
      } else if (rows.getFirst()) {
         throw this.fail(409, "USE_NEWSROOM");
      }
   }

   public BroadcastService.Post publishLegacy(long admin, UUID id) {
      this.requireLegacyDraft(admin, id);
      return this.publish(admin, id);
   }

   public BroadcastService.Post cancelLegacy(long admin, UUID id) {
      this.requireLegacyDraft(admin, id);
      return this.cancel(admin, id);
   }

   public BroadcastService.Post cancel(long admin, UUID id) {
      this.lock(admin);
      BroadcastService.Post p = this.read(id);
      if (!Set.of("DRAFT", "CANCELLED").contains(p.status())) {
         throw this.fail(409, "POST_NOT_DRAFT");
      } else {
         this.db.update("UPDATE broadcast_post SET status='CANCELLED' WHERE id=?", new Object[]{id});
         return this.read(id);
      }
   }

   public BroadcastService.Post get(long admin, UUID id) {
      this.admins.require(admin);
      return this.read(id);
   }

   public List<BroadcastService.Post> list(long admin) {
      this.admins.require(admin);
      return this.db
         .query("SELECT id FROM broadcast_post ORDER BY created_at DESC LIMIT 10", (rs, n) -> rs.getObject(1, UUID.class))
         .stream()
         .map(this::read)
         .toList();
   }

   private long count(UUID id, String state) {
      String string = "SELECT COUNT(*) FROM broadcast_delivery WHERE post_id=?" + (state == null ? "" : " AND state=?");
      Object[] objectArray;
      if (state == null) {
         Object[] objectArray2 = new Object[1];
         objectArray = objectArray2;
         objectArray2[0] = id;
      } else {
         Object[] objectArray3 = new Object[2];
         objectArray3[0] = id;
         objectArray = objectArray3;
         objectArray3[1] = state;
      }

      return (Long)this.db.queryForObject(string, Long.class, objectArray);
   }

   private BroadcastService.Post read(UUID id) {
      List rows = this.db
         .query(
            "SELECT * FROM broadcast_post WHERE id=?",
            (rs, n) -> new BroadcastService.Post(
               rs.getObject("id", UUID.class),
               rs.getLong("creator_admin"),
               rs.getString("text"),
               rs.getString("photo_file_id"),
               rs.getString("status"),
               rs.getTimestamp("created_at").toInstant(),
               0L,
               0L,
               0L,
               0L,
               0L,
               0L
            ),
            new Object[]{id}
         );
      if (rows.isEmpty()) {
         throw this.fail(404, "POST_NOT_FOUND");
      } else {
         BroadcastService.Post p = (BroadcastService.Post)rows.getFirst();
         long eligible = (Long)this.db
            .queryForObject("SELECT COUNT(*) FROM telegram_identity t JOIN platform_user u ON u.id=t.platform_user_id WHERE u.status='ACTIVE'", Long.class);
         return new BroadcastService.Post(
            p.id(),
            p.creatorAdmin(),
            p.text(),
            p.photoFileId(),
            p.status(),
            p.createdAt(),
            eligible,
            this.count(id, null),
            this.count(id, "SENT"),
            this.count(id, "FAILED"),
            this.count(id, "UNCERTAIN"),
            this.count(id, "PENDING") + this.count(id, "SENDING")
         );
      }
   }

   private void complete() {
      this.db
         .update(
            "UPDATE broadcast_post SET status='COMPLETED' WHERE status='QUEUED' AND NOT EXISTS (SELECT 1 FROM broadcast_delivery d WHERE d.post_id=broadcast_post.id AND d.state IN ('PENDING','SENDING'))"
         );
   }

   public List<BroadcastService.Delivery> claim(long admin) {
      this.lock(admin);
      this.db
         .update(
            "UPDATE broadcast_delivery SET state='UNCERTAIN',failure_code='LEASE_EXPIRED' WHERE state='SENDING' AND started_at<?",
            new Object[]{Timestamp.from(this.clock.instant().minusSeconds(120L))}
         );
      this.complete();
      List<BroadcastService.Delivery> rows = this.db
         .query(
            "SELECT d.post_id,d.telegram_user_id,p.text,p.photo_file_id,p.title,p.content_format FROM broadcast_delivery d JOIN broadcast_post p ON p.id=d.post_id WHERE p.status='QUEUED' AND d.state='PENDING' AND d.next_attempt_at<=? ORDER BY p.created_at,d.telegram_user_id LIMIT 3",
            (rs, n) -> {
               String text = rs.getString(3);
               String html = null;
               if ("MARKDOWN".equals(rs.getString(6))) {
                  String title = Objects.toString(rs.getString(5), "");
                  String body = title.isEmpty() ? text : text.substring(Math.min(text.length(), title.length() + 2));
                  PublicationMarkdown.Rendered rendered = PublicationMarkdown.validate(title, body, rs.getString(4) != null);
                  text = rendered.plain();
                  html = rendered.html();
               }

               return new BroadcastService.Delivery(rs.getObject(1, UUID.class), rs.getLong(2), UUID.randomUUID(), text, rs.getString(4), html);
            },
            new Object[]{this.now()}
         );

      for (BroadcastService.Delivery d : rows) {
         this.db
            .update(
               "UPDATE broadcast_delivery SET state='SENDING',attempt_token=?,started_at=? WHERE post_id=? AND telegram_user_id=?",
               new Object[]{d.attemptToken(), this.now(), d.postId(), d.telegramUserId()}
            );
      }

      return rows;
   }

   public void acknowledge(UUID id, BroadcastService.Ack ack) {
      if (ack == null) {
         throw this.fail(400, "INVALID_ACK");
      } else {
         this.lock(ack.telegramUserId());
         if (ack.attemptToken() != null
            && Set.of("SENT", "FAILED", "UNCERTAIN", "RETRY").contains(Objects.toString(ack.outcome(), ""))
            && (!ack.outcome().equals("SENT") || ack.messageId() > 0L)
            && ack.retryAfter() >= 0
            && ack.retryAfter() <= 86400) {
            List rows = this.db
               .queryForList("SELECT state,attempt_token FROM broadcast_delivery WHERE post_id=? AND telegram_user_id=?", new Object[]{id, ack.recipientId()});
            if (!rows.isEmpty() && ack.attemptToken().equals(((Map)rows.getFirst()).get("attempt_token"))) {
               String state = ((Map)rows.getFirst()).get("state").toString();
               if (state.equals("SENDING")) {
                  this.db
                     .update(
                        "UPDATE broadcast_delivery SET state=?,telegram_message_id=?,failure_code=?,next_attempt_at=? WHERE post_id=? AND telegram_user_id=?",
                        new Object[]{
                           ack.outcome().equals("RETRY") ? "PENDING" : ack.outcome(),
                           ack.outcome().equals("SENT") ? ack.messageId() : null,
                           ack.outcome().equals("SENT") ? null : ack.outcome(),
                           Timestamp.from(this.clock.instant().plusSeconds(Math.max(1, ack.retryAfter()))),
                           id,
                           ack.recipientId()
                        }
                     );
                  this.complete();
               } else if (!state.equals(ack.outcome()) && (!state.equals("PENDING") || !ack.outcome().equals("RETRY"))) {
                  throw this.fail(409, "DELIVERY_CONFLICT");
               }
            } else {
               throw this.fail(409, "DELIVERY_CONFLICT");
            }
         } else {
            throw this.fail(400, "INVALID_ACK");
         }
      }
   }

   public record Ack(long telegramUserId, long recipientId, UUID attemptToken, String outcome, long messageId, int retryAfter) {
   }

   public record Delivery(UUID postId, long telegramUserId, UUID attemptToken, String text, String photoFileId, String telegramHtml) {
      public Delivery(UUID postId, long telegramUserId, UUID attemptToken, String text, String photoFileId) {
         this(postId, telegramUserId, attemptToken, text, photoFileId, null);
      }
   }

   public record Draft(UUID commandId, long telegramUserId, String text, String photoFileId) {
   }

   public record Post(
      UUID id,
      long creatorAdmin,
      String text,
      String photoFileId,
      String status,
      Instant createdAt,
      long eligible,
      long total,
      long sent,
      long failed,
      long uncertain,
      long pending
   ) {
   }
}
