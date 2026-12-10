package dev.createserver.backend.newsroom;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.account.RateLimits;
import dev.createserver.backend.account.Secrets;
import dev.createserver.backend.report.ReportSettings;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class NewsroomAccess {
   private final JdbcTemplate db;
   private final Clock clock;
   private final ReportSettings admins;
   private final RateLimits limits;

   public NewsroomAccess(JdbcTemplate db, Clock clock, ReportSettings admins, RateLimits limits) {
      this.db = db;
      this.clock = clock;
      this.admins = admins;
      this.limits = limits;
   }

   private AccountFailure fail(int status, String code) {
      return new AccountFailure(status, code);
   }

   void require(long admin) {
      this.admins.require(admin);
      if ((Integer)this.db
            .queryForObject(
               "SELECT COUNT(*) FROM telegram_identity t JOIN platform_user u ON u.id=t.platform_user_id WHERE t.telegram_user_id=? AND u.status='ACTIVE'",
               Integer.class,
               new Object[]{admin}
            )
         != 1) {
         throw this.fail(403, "ACTIVE_ADMIN_REQUIRED");
      }
   }

   public NewsroomAccess.Link link(long admin) {
      this.require(admin);
      if (!this.limits.allow("newsroom:link:" + admin, 10, Duration.ofHours(1L))) {
         throw this.fail(429, "NEWSROOM_LIMIT");
      } else {
         this.db
            .update(
               "DELETE FROM newsroom_credential WHERE expires_at<=? OR (admin_id=? AND kind='LINK')", new Object[]{Timestamp.from(this.clock.instant()), admin}
            );
         String token = Secrets.token();
         Instant expiry = this.clock.instant().plusSeconds(600L);
         this.store(token, admin, "LINK", expiry);
         return new NewsroomAccess.Link("https://api.recreated.ru/newsroom/#ticket=" + token, expiry);
      }
   }

   public NewsroomAccess.Session exchange(String ticket) {
      if (!Secrets.isToken(ticket)) {
         throw this.fail(401, "NEWSROOM_LINK_EXPIRED");
      } else {
         List<Object[]> rows = this.db
            .query(
               "SELECT admin_id,expires_at,consumed FROM newsroom_credential WHERE token_hash=? AND kind='LINK' FOR UPDATE",
               (r, n) -> new Object[]{r.getLong(1), r.getTimestamp(2).toInstant(), r.getBoolean(3)},
               new Object[]{Secrets.hash(ticket)}
            );
         if (!rows.isEmpty() && !(Boolean)rows.getFirst()[2] && this.clock.instant().isBefore((Instant)rows.getFirst()[1])) {
            long admin = (Long)rows.getFirst()[0];
            this.require(admin);
            this.db.update("UPDATE newsroom_credential SET consumed=TRUE WHERE token_hash=?", new Object[]{Secrets.hash(ticket)});
            this.db.update("DELETE FROM newsroom_credential WHERE expires_at<=?", new Object[]{Timestamp.from(this.clock.instant())});
            List<String> sessions = this.db
               .query(
                  "SELECT token_hash FROM newsroom_credential WHERE admin_id=? AND kind='SESSION' ORDER BY created_at DESC",
                  (r, n) -> r.getString(1),
                  new Object[]{admin}
               );

            for (int i = 4; i < sessions.size(); i++) {
               this.db.update("DELETE FROM newsroom_credential WHERE token_hash=?", new Object[]{sessions.get(i)});
            }

            String token = Secrets.token();
            Instant expiry = this.clock.instant().plusSeconds(1800L);
            this.store(token, admin, "SESSION", expiry);
            return new NewsroomAccess.Session(token, expiry);
         } else {
            throw this.fail(401, "NEWSROOM_LINK_EXPIRED");
         }
      }
   }

   private void store(String token, long admin, String kind, Instant expiry) {
      this.db
         .update(
            "INSERT INTO newsroom_credential(token_hash,admin_id,kind,created_at,expires_at,consumed) VALUES(?,?,?,?,?,FALSE)",
            new Object[]{Secrets.hash(token), admin, kind, Timestamp.from(this.clock.instant()), Timestamp.from(expiry)}
         );
   }

   public NewsroomAccess.Actor authorize(String token) {
      if (!Secrets.isToken(token)) {
         throw this.fail(401, "NEWSROOM_SESSION_EXPIRED");
      } else {
         List<NewsroomAccess.Actor> rows = this.db
            .query(
               "SELECT admin_id,expires_at FROM newsroom_credential WHERE token_hash=? AND kind='SESSION' AND consumed=FALSE",
               (r, n) -> new NewsroomAccess.Actor(r.getLong(1), r.getTimestamp(2).toInstant()),
               new Object[]{Secrets.hash(token)}
            );
         if (!rows.isEmpty() && this.clock.instant().isBefore(rows.getFirst().expiresAt())) {
            this.require(rows.getFirst().telegramUserId());
            return rows.getFirst();
         } else {
            throw this.fail(401, "NEWSROOM_SESSION_EXPIRED");
         }
      }
   }

   public void logout(String token) {
      this.authorize(token);
      this.db.update("DELETE FROM newsroom_credential WHERE token_hash=?", new Object[]{Secrets.hash(token)});
   }

   public record Actor(long telegramUserId, Instant expiresAt) {
   }

   public record Link(String url, Instant expiresAt) {
   }

   public record Session(String token, Instant expiresAt) {
   }
}
