package dev.createserver.backend.support;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.account.Secrets;
import dev.createserver.backend.bridge.BridgeService;
import dev.createserver.backend.report.ReportSettings;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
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
public class SupportService {
   private final JdbcTemplate db;
   private final Clock clock;
   private final BridgeService bridge;
   private final ReportSettings admins;

   public SupportService(JdbcTemplate db, Clock clock, BridgeService bridge, ReportSettings admins) {
      this.db = db;
      this.clock = clock;
      this.bridge = bridge;
      this.admins = admins;
   }

   private static Timestamp ts(Instant t) {
      return Timestamp.from(t);
   }

   private static AccountFailure fail(int status, String code) {
      return new AccountFailure(status, code);
   }

   private SupportService.Owner owner(long actor, boolean lock) {
      List<SupportService.Owner> rows = this.db
         .query(
            "SELECT u.id,a.username FROM telegram_identity t JOIN platform_user u ON u.id=t.platform_user_id JOIN account_credentials a ON a.platform_user_id=u.id WHERE t.telegram_user_id=? AND u.status='ACTIVE'"
               + (lock ? " FOR UPDATE" : ""),
            (r, n) -> new SupportService.Owner(r.getObject(1, UUID.class), r.getString(2)),
            new Object[]{actor}
         );
      if (rows.isEmpty()) {
         throw fail(403, "ACCOUNT_UNAVAILABLE");
      } else {
         return rows.getFirst();
      }
   }

   private void text(String text, int min, int max) {
      if (text == null
         || text.codePointCount(0, text.length()) < min
         || text.length() > max
         || !text.equals(text.strip())
         || text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != 10 && c != 9)) {
         throw fail(400, "INVALID_SUPPORT_TEXT");
      }
   }

   private SupportService.Ticket ticket(ResultSet r, int n) throws SQLException {
      String first = (String)this.db
         .queryForObject(
            "SELECT text FROM support_message WHERE ticket_id=? ORDER BY ordinal LIMIT 1", String.class, new Object[]{r.getObject("id", UUID.class)}
         );
      return new SupportService.Ticket(
         r.getObject("id", UUID.class),
         r.getString("username"),
         r.getString("status"),
         r.getString("category"),
         r.getTimestamp("created_at").toInstant(),
         r.getTimestamp("updated_at").toInstant(),
         first.length() > 100 ? first.substring(0, 100) + "…" : first
      );
   }

   private UUID ticketOwner(UUID id, boolean lock) {
      List<UUID> rows = this.db
         .query("SELECT platform_user_id FROM support_ticket WHERE id=?" + (lock ? " FOR UPDATE" : ""), (r, n) -> r.getObject(1, UUID.class), new Object[]{id});
      if (rows.isEmpty()) {
         throw fail(404, "SUPPORT_NOT_FOUND");
      } else {
         return rows.getFirst();
      }
   }

   private SupportService.Detail read(UUID id) {
      SupportService.Ticket ticket = (SupportService.Ticket)this.db.queryForObject("SELECT * FROM support_ticket WHERE id=?", this::ticket, new Object[]{id});
      List<SupportService.Message> messages = this.db
         .query(
            "SELECT id,author_role,text,created_at,photo_id FROM support_message WHERE ticket_id=? ORDER BY ordinal LIMIT 30",
            (r, n) -> new SupportService.Message(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getTimestamp(4).toInstant(),r.getString(5)),
            new Object[]{id}
         );
      return new SupportService.Detail(ticket, messages);
   }

   private boolean replay(UUID command, UUID ticket, long actor, String role, String body, boolean close) {
      if (command == null) {
         throw fail(400, "INVALID_SUPPORT_COMMAND");
      } else {
         String hash = Secrets.hash(ticket + ":" + actor + ":" + role + ":" + body + ":" + close);
         List<String> rows = this.db.query("SELECT request_hash FROM support_message WHERE id=?", (r, n) -> r.getString(1), new Object[]{command});
         if (rows.isEmpty()) {
            return false;
         } else if (!rows.getFirst().equals(hash)) {
            throw fail(409, "SUPPORT_COMMAND_CONFLICT");
         } else {
            return true;
         }
      }
   }

   private void message(UUID command, UUID ticket, long actor, String role, String body, boolean close) {
      this.db
         .update(
            "INSERT INTO support_message(id,ticket_id,ordinal,author_role,author_id,text,created_at,request_hash) VALUES(?,?,?,?,?,?,?,?)",
            new Object[]{
               command,
               ticket,
               this.db.queryForObject("SELECT COUNT(*)+1 FROM support_message WHERE ticket_id=?", Integer.class, new Object[]{ticket}),
               role,
               actor,
               body,
               ts(this.clock.instant()),
               Secrets.hash(ticket + ":" + actor + ":" + role + ":" + body + ":" + close)
            }
         );
   }

   private void notice(UUID owner, long recipient, String kind, UUID ticket, String body) {
      this.db
         .update(
            "INSERT INTO support_notice(id,platform_user_id,telegram_user_id,kind,ticket_id,text,state,created_at,next_attempt_at) VALUES(?,?,?,?,?,?,'PENDING',?,?)",
            new Object[]{UUID.randomUUID(), owner, recipient, kind, ticket, body, ts(this.clock.instant()), ts(this.clock.instant())}
         );
   }

   public List<SupportService.Ticket> list(long actor) {
      return db.query("SELECT * FROM support_ticket WHERE telegram_owner=? ORDER BY updated_at DESC,id LIMIT 10", this::ticket, actor);
   }

   private void requireTicket(long actor, UUID id, boolean lock) {
      String sql = "SELECT telegram_owner FROM support_ticket WHERE id=?" + (lock ? " FOR UPDATE" : "");
      if (!db.query(sql, (row,n) -> row.getLong(1), id).contains(actor)) throw fail(404, "SUPPORT_NOT_FOUND");
   }

   public SupportService.Detail get(long actor, UUID id) {
      requireTicket(actor,id,false);
      return read(id);
   }

   private void validatePhoto(String photo) {
      if (photo != null && (!photo.matches("[A-Za-z0-9_-]{1,512}") || photo.startsWith("upload_"))) throw fail(400,"INVALID_PHOTO");
   }

   public SupportService.Detail create(long actor, UUID command, String body) {
      return create(actor,command,body,"Игрок Telegram","general",null);
   }

   public SupportService.Detail create(long actor, UUID command, String body, String display, String category, String photo) {
      if (actor <= 0) throw fail(400,"INVALID_ACTOR");
      validatePhoto(photo);
      if (category == null) category = "general";
      if (!Set.of("general","login","code","start","game","access","install").contains(category)) throw fail(400,"INVALID_CATEGORY");
      if (display == null || display.isBlank()) display = "Игрок Telegram";
      display = display.replaceAll("[\\p{C}\\p{Zl}\\p{Zp}]", "").strip();
      if (display.length() > 99) display = display.substring(0,display.offsetByCodePoints(0,Math.min(49,display.codePointCount(0,display.length()))));
      this.text(body, 5, 1000);
      if (command == null) {
         throw fail(400, "INVALID_SUPPORT_COMMAND");
      } else {
         db.query("SELECT pg_advisory_xact_lock(?)", rs -> {}, actor);
         List<Owner> linked = db.query("SELECT u.id,a.username FROM telegram_identity t JOIN platform_user u ON u.id=t.platform_user_id JOIN account_credentials a ON a.platform_user_id=u.id WHERE t.telegram_user_id=? AND u.status='ACTIVE'",
            (row,n) -> new Owner(row.getObject(1,UUID.class),row.getString(2)),actor);
         Owner owner = linked.isEmpty() ? new Owner(null,display) : linked.getFirst();
         String hash = Secrets.hash(actor + ":" + category + ":" + photo + ":" + body);
         List<String> old = db.query("SELECT request_hash FROM support_ticket WHERE id=? AND telegram_owner=?", (row,n) -> row.getString(1),command,actor);
         if (!old.isEmpty()) {
            boolean legacy = owner.id()!=null && photo==null && category.equals("general") && old.getFirst().equals(Secrets.hash(owner.id()+":"+body));
            if (!old.getFirst().equals(hash) && !legacy) throw fail(409,"SUPPORT_COMMAND_CONFLICT");
            return read(command);
         } else if ((Integer)this.db
                  .queryForObject(
                     "SELECT COUNT(*) FROM support_ticket WHERE telegram_owner=? AND created_at>?",
                     Integer.class,
                     new Object[]{actor, ts(this.clock.instant().minusSeconds(60L))}
                  )
               <= 0
            && (Integer)this.db
                  .queryForObject(
                     "SELECT COUNT(*) FROM support_ticket WHERE telegram_owner=? AND created_at>?",
                     Integer.class,
                     new Object[]{actor, ts(this.clock.instant().minusSeconds(3600L))}
                  )
               < 5) {
            this.db
               .update(
                  "INSERT INTO support_ticket(id,platform_user_id,telegram_owner,category,username,status,created_at,updated_at,request_hash) VALUES(?,?,?,?,?,'OPEN',?,?,?)",
                  new Object[]{command, owner.id(), actor, category, owner.username(), ts(this.clock.instant()), ts(this.clock.instant()), hash}
               );
            this.message(command, command, actor, "PLAYER", body, false);
            db.update("UPDATE support_message SET photo_id=? WHERE id=?",photo,command);

            for (long admin : this.admins.admins()) {
               this.notice(
                  null,
                  admin,
                  "SUPPORT_ADMIN",
                  command,
                  "\ud83d\udcec Новое обращение · " + command.toString().substring(0, 8) + "\nИгрок: " + owner.username() + "\n\n" + body
               );
            }

            return this.read(command);
         } else {
            throw fail(429, "SUPPORT_COOLDOWN");
         }
      }
   }

   public SupportService.Detail followup(long actor, UUID id, UUID command, String body) {
      return followup(actor,id,command,body,null);
   }

   public SupportService.Detail followup(long actor, UUID id, UUID command, String body,String photo) {
      validatePhoto(photo);
      this.text(body, 1, 1000);
      requireTicket(actor,id,true);
      if (this.replay(command, id, actor, "PLAYER", body, false)) {
         String saved = db.queryForObject("SELECT photo_id FROM support_message WHERE id=?",String.class,command);
         if (!Objects.equals(photo,saved)) throw fail(409,"SUPPORT_COMMAND_CONFLICT");
         return this.read(id);
      } else if (((String)this.db.queryForObject("SELECT status FROM support_ticket WHERE id=?", String.class, new Object[]{id})).equals("CLOSED")) {
         throw fail(409, "SUPPORT_CLOSED");
      } else if ((Integer)this.db.queryForObject("SELECT COUNT(*) FROM support_message WHERE ticket_id=?", Integer.class, new Object[]{id}) >= 30) {
         throw fail(429, "SUPPORT_THREAD_LIMIT");
      } else if ((Integer)this.db
            .queryForObject(
               "SELECT COUNT(*) FROM support_message WHERE ticket_id=? AND author_role='PLAYER' AND created_at>?",
               Integer.class,
               new Object[]{id, ts(this.clock.instant().minusSeconds(10L))}
            )
         > 0) {
         throw fail(429, "SUPPORT_COOLDOWN");
      } else {
         this.message(command, id, actor, "PLAYER", body, false);
         db.update("UPDATE support_message SET photo_id=? WHERE id=?",photo,command);
         this.db.update("UPDATE support_ticket SET updated_at=? WHERE id=?", new Object[]{ts(this.clock.instant()), id});

         for (long admin : this.admins.admins()) {
            this.notice(
               null,
               admin,
               "SUPPORT_ADMIN",
               id,
               "\ud83d\udcec Дополнение к обращению · " + id.toString().substring(0, 8) + "\nИгрок: " + this.read(id).ticket().username() + "\n\n" + body
            );
         }

         return this.read(id);
      }
   }

   public List<SupportService.Ticket> adminList(long actor) {
      this.admins.require(actor);
      return this.db.query("SELECT * FROM support_ticket WHERE status<>'CLOSED' ORDER BY updated_at DESC,id LIMIT 20", this::ticket);
   }

   public SupportService.Detail adminGet(long actor, UUID id) {
      this.admins.require(actor);
      this.ticketOwner(id, false);
      return this.read(id);
   }

   public SupportService.Detail reply(long actor, UUID id, UUID command, String body, boolean close) {
      this.admins.require(actor);
      this.text(body, 1, 2000);
      UUID owner = this.ticketOwner(id, true);
      if (this.replay(command, id, actor, "ADMIN", body, close)) {
         return this.read(id);
      } else if (((String)this.db.queryForObject("SELECT status FROM support_ticket WHERE id=?", String.class, new Object[]{id})).equals("CLOSED")) {
         throw fail(409, "SUPPORT_CLOSED");
      } else if ((Integer)this.db.queryForObject("SELECT COUNT(*) FROM support_message WHERE ticket_id=?", Integer.class, new Object[]{id}) >= 30) {
         throw fail(429, "SUPPORT_THREAD_LIMIT");
      } else {
         this.message(command, id, actor, "ADMIN", body, close);
         this.db
            .update("UPDATE support_ticket SET status=?,updated_at=? WHERE id=?", new Object[]{close ? "CLOSED" : "IN_PROGRESS", ts(this.clock.instant()), id});

         for (long recipient : this.db
            .query(
               "SELECT telegram_owner FROM support_ticket WHERE id=?",
               (r, n) -> r.getLong(1),
               new Object[]{id}
            )) {
            this.notice(
               owner,
               recipient,
               "SUPPORT_REPLY",
               id,
               "\ud83d\udcec Ответ поддержки · "
                  + id.toString().substring(0, 8)
                  + "\n\n"
                  + body
                  + (close ? "\n\nОбращение закрыто." : "\n\nМожно дополнить обращение в разделе поддержки.")
            );
         }

         return this.read(id);
      }
   }

   private void watchLock() {
      this.db.queryForObject("SELECT id FROM support_availability_watch WHERE id=1 FOR UPDATE", Integer.class);
   }

   private void observe() {
      this.watchLock();
      BridgeService.Status status = this.bridge.status();
      String current = status.state();
      Object[] state = (Object[])this.db
         .queryForObject(
            "SELECT state,ever_online,unknown_since FROM support_availability_watch WHERE id=1",
            (r, n) -> new Object[]{r.getString(1), r.getBoolean(2), r.getTimestamp(3)}
         );
      String previous = (String)state[0];
      boolean ever = (Boolean)state[1];
      Timestamp unknown = (Timestamp)state[2];
      if (current.equals("OFFLINE")) {
         this.db.update("UPDATE support_availability_subscription SET armed=TRUE WHERE enabled=TRUE");
         unknown = null;
      } else if (current.equals("ONLINE")) {
         for (Entry<UUID, Long> owner : this.db
            .query(
               "SELECT s.platform_user_id,t.telegram_user_id FROM support_availability_subscription s JOIN telegram_identity t ON t.platform_user_id=s.platform_user_id JOIN platform_user u ON u.id=s.platform_user_id WHERE s.enabled=TRUE AND s.armed=TRUE AND u.status='ACTIVE'",
               (r, n) -> Map.entry(r.getObject(1, UUID.class), r.getLong(2))
            )) {
            UUID id = UUID.randomUUID();
            this.db
               .update(
                  "INSERT INTO support_notice(id,platform_user_id,telegram_user_id,kind,text,state,created_at,next_attempt_at) VALUES(?,?,?,'AVAILABILITY',?,'PENDING',?,?)",
                  new Object[]{
                     id,
                     owner.getKey(),
                     owner.getValue(),
                     "\ud83d\udfe2 RE:CREATED снова доступен\n\nСервер в сети. Откройте лаунчер и нажмите «Играть».\n\nОднократная подписка выполнена. Новую можно включить в разделе сервера.",
                     ts(this.clock.instant()),
                     ts(this.clock.instant())
                  }
               );
            this.db
               .update(
                  "UPDATE support_availability_subscription SET enabled=FALSE,armed=FALSE,notice_id=?,updated_at=? WHERE platform_user_id=?",
                  new Object[]{id, ts(this.clock.instant()), owner.getKey()}
               );
         }

         ever = true;
         unknown = null;
      }

      this.db.update("UPDATE support_availability_watch SET state=?,ever_online=?,unknown_since=? WHERE id=1", new Object[]{current, ever, unknown});
   }

   private SupportService.Availability availability(SupportService.Owner owner) {
      List<Object[]> rows = this.db
         .query(
            "SELECT enabled,armed,notice_id FROM support_availability_subscription WHERE platform_user_id=?",
            (r, n) -> new Object[]{r.getBoolean(1), r.getBoolean(2), r.getObject(3, UUID.class)},
            new Object[]{owner.id()}
         );
      boolean enabled = !rows.isEmpty() && (Boolean)rows.getFirst()[0];
      boolean armed = !rows.isEmpty() && (Boolean)rows.getFirst()[1];
      UUID notice = rows.isEmpty() ? null : (UUID)rows.getFirst()[2];
      boolean queued = notice != null
         && (Integer)this.db
               .queryForObject("SELECT COUNT(*) FROM support_notice WHERE id=? AND state IN ('PENDING','SENDING','RETRY')", Integer.class, new Object[]{notice})
            > 0;
      return new SupportService.Availability(enabled, this.bridge.status().state(), armed, queued);
   }

   public SupportService.Availability availability(long actor) {
      SupportService.Owner owner = this.owner(actor, false);
      this.observe();
      return this.availability(owner);
   }

   public SupportService.Availability subscribe(long actor, Boolean enabled) {
      if (enabled == null) {
         throw fail(400, "INVALID_AVAILABILITY");
      } else {
         SupportService.Owner owner = this.owner(actor, true);
         this.observe();
         if (enabled
            && (Integer)this.db
                  .queryForObject(
                     "SELECT COUNT(*) FROM support_availability_subscription WHERE platform_user_id=? AND enabled=TRUE",
                     Integer.class,
                     new Object[]{owner.id()}
                  )
               > 0) {
            return this.availability(owner);
         } else {
            String observed = db.queryForObject("SELECT state FROM support_availability_watch WHERE id=1",String.class);
            if (enabled && !"OFFLINE".equals(observed)) return this.availability(owner);
            List<UUID> rows = this.db
               .query(
                  "SELECT notice_id FROM support_availability_subscription WHERE platform_user_id=?",
                  (r, n) -> r.getObject(1, UUID.class),
                  new Object[]{owner.id()}
               );
            if (!rows.isEmpty() && rows.getFirst() != null) {
               this.db.update("UPDATE support_notice SET state='CANCELLED' WHERE id=? AND state IN ('PENDING','RETRY')", new Object[]{rows.getFirst()});
            }

            this.db.update("DELETE FROM support_availability_subscription WHERE platform_user_id=?", new Object[]{owner.id()});
            this.db
               .update(
                  "INSERT INTO support_availability_subscription(platform_user_id,enabled,armed,updated_at) VALUES(?,?,?,?)",
                  new Object[]{owner.id(), enabled, enabled, ts(this.clock.instant())}
               );
            return this.availability(owner);
         }
      }
   }

   public List<SupportService.Notice> claim(long actor) {
      this.admins.require(actor);
      this.observe();
      this.db
         .update(
            "UPDATE support_notice SET state='UNCERTAIN' WHERE state='SENDING' AND started_at<?", new Object[]{ts(this.clock.instant().minusSeconds(120L))}
         );
      List<Object[]> pending = this.db
         .query(
            "SELECT id,platform_user_id,telegram_user_id,kind,ticket_id,text FROM support_notice WHERE state IN ('PENDING','RETRY') AND next_attempt_at<=? ORDER BY created_at,id LIMIT 3 FOR UPDATE",
            (r, n) -> new Object[]{
               r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getLong(3), r.getString(4), r.getObject(5, UUID.class), r.getString(6)
            },
            new Object[]{ts(this.clock.instant())}
         );
      List<SupportService.Notice> result = new ArrayList<>();

      for (Object[] row : pending) {
         UUID id = (UUID)row[0];
         UUID owner = (UUID)row[1];
         long recipient = (Long)row[2];
         String kind = (String)row[3];
         boolean eligible = kind.equals("SUPPORT_ADMIN")
            ? this.admins.admins().contains(recipient)
            : kind.equals("SUPPORT_REPLY") ? db.queryForObject("SELECT COUNT(*) FROM support_ticket WHERE id=? AND telegram_owner=?",Integer.class,row[4],recipient)>0
            : (Integer)this.db
                  .queryForObject(
                     "SELECT COUNT(*) FROM telegram_identity t JOIN platform_user u ON u.id=t.platform_user_id WHERE t.telegram_user_id=? AND u.id=? AND u.status='ACTIVE'",
                     Integer.class,
                     new Object[]{recipient, owner}
                  )
               > 0;
         if (!eligible) {
            this.db.update("UPDATE support_notice SET state='CANCELLED' WHERE id=?", new Object[]{id});
         } else {
            UUID token = UUID.randomUUID();
            this.db
               .update("UPDATE support_notice SET state='SENDING',attempt_token=?,started_at=? WHERE id=?", new Object[]{token, ts(this.clock.instant()), id});
            result.add(new SupportService.Notice(id, recipient, token, kind, (UUID)row[4], (String)row[5]));
         }
      }

      return result;
   }

   public void acknowledge(long actor, UUID id, UUID token, String outcome, int retryAfter) {
      this.admins.require(actor);
      if (token != null && Set.of("SENT", "FAILED", "UNCERTAIN", "RETRY").contains(Objects.toString(outcome, "")) && retryAfter >= 1 && retryAfter <= 86400) {
         this.watchLock();
         int changed = this.db
            .update(
               "UPDATE support_notice SET state=?,next_attempt_at=? WHERE id=? AND attempt_token=? AND state='SENDING'",
               new Object[]{outcome, ts(this.clock.instant().plusSeconds(retryAfter)), id, token}
            );
         if (changed == 0
            && (Integer)this.db
                  .queryForObject(
                     "SELECT COUNT(*) FROM support_notice WHERE id=? AND attempt_token=? AND state=?", Integer.class, new Object[]{id, token, outcome}
                  )
               == 0) {
            throw fail(409, "SUPPORT_DELIVERY_CONFLICT");
         }
      } else {
         throw fail(400, "INVALID_SUPPORT_ACK");
      }
   }

   public record Availability(boolean enabled, String serverState, boolean armed, boolean queued) {
   }

   public record Detail(SupportService.Ticket ticket, List<SupportService.Message> messages) {
   }

   public record Message(UUID id, String authorRole, String text, Instant createdAt,String photoId) {
   }

   public record Notice(UUID id, long telegramUserId, UUID attemptToken, String kind, UUID ticketId, String text) {
   }

   private record Owner(UUID id, String username) {
   }

   public record Ticket(UUID id, String username, String status,String category, Instant createdAt, Instant updatedAt, String preview) {
   }
}
