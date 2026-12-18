package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.game.GameSettings;
import java.time.Clock;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import static dev.createserver.backend.miniapp.MayorService.*;

/** Only the game confirms mutations. Retry by the original request id until the short execution deadline. */
@Service
public class MayorExchange {
    public record Watch(UUID city,UUID actor) {}
    public record Snapshot(UUID city,UUID actor,long at,JsonNode desk) {}
    public record Ack(UUID id,String result) {}
    public record Batch(String serverId,Snapshot snapshot,List<Ack> results) {}
    public record Command(UUID id,UUID actor,UUID city,String kind,JsonNode args,long expires) {}
    public record Reply(List<Command> commands,Watch watch) {}

    private final String server;
    private final Clock clock;
    private final JdbcTemplate db;
    private final MayorNotifications notifications;

    public MayorExchange(GameSettings game,Clock clock,JdbcTemplate db,MayorNotifications notifications) {
        this.server=game.serverId();
        this.clock=clock;
        this.db=db;
        this.notifications=notifications;
    }

    private static AccountFailure invalid() {
        return new AccountFailure(400,"INVALID_MAYOR_EXCHANGE");
    }

    @Transactional
    public Reply exchange(Batch batch) {
        if(batch==null || !server.equals(batch.serverId()) || batch.results()==null || batch.results().size()>4)
            throw invalid();
        lock(db);
        long now=clock.millis();
        cleanup(now);
        for(var ack:batch.results()) {
            if(ack==null || ack.id()==null || ack.result()==null || !ack.result().matches("[a-z_]{1,32}")) throw invalid();
            String result=Set.of("ok","voted").contains(ack.result())?"OK":ack.result();
            if(db.update("""
                UPDATE mayor_action SET status=? WHERE server_id=? AND id=? AND delivered=TRUE
                AND status IN ('PENDING','unconfirmed')
                """,result,server,ack.id())==1) resolve(ack.id(),result);
        }
        if(batch.snapshot()!=null) accept(batch.snapshot(),now);
        var expired=db.query("""
            SELECT id,delivered FROM mayor_action WHERE server_id=? AND status='PENDING' AND created_at<?
            """,(r,i)->new Ack(r.getObject(1,UUID.class),r.getBoolean(2)?"unconfirmed":"stale"),server,now-ACTION_TTL);
        for(var ack:expired) {
            db.update("UPDATE mayor_action SET status=? WHERE id=?",ack.result(),ack.id());
            resolve(ack.id(),ack.result());
        }
        // An unlinked or disabled account can no longer dispatch a queued command.
        var jobs=db.query("""
            SELECT a.id,a.actor,a.city,a.kind,a.args,a.created_at FROM mayor_action a
            JOIN minecraft_identity m ON m.minecraft_uuid=a.actor
            JOIN platform_user u ON u.id=m.platform_user_id AND u.status='ACTIVE'
            JOIN telegram_identity t ON t.platform_user_id=u.id AND t.telegram_user_id=a.telegram_id
            WHERE a.server_id=? AND a.status='PENDING' ORDER BY a.created_at,a.id LIMIT 4
            """,(r,i)->new Command(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getObject(3,UUID.class),
                    "APPROVE_APPLICATION".equals(r.getString(4))?"INVITE":r.getString(4),
                    JSON.readTree(r.getString(5)),r.getLong(6)+ACTION_TTL),server);
        for(var job:jobs) {
            db.update("UPDATE mayor_action SET delivered=TRUE WHERE id=?",job.id());
            db.update("UPDATE mayor_desk SET refresh_after=0 WHERE server_id=? AND city=? AND actor=?",
                    server,job.city(),job.actor());
        }
        Watch watch=jobs.isEmpty()?nextWatch(now):new Watch(jobs.getFirst().city(),jobs.getFirst().actor());
        if(watch!=null) db.update("UPDATE mayor_desk SET refresh_after=? WHERE server_id=? AND city=? AND actor=?",
                now+10_000L,server,watch.city(),watch.actor());
        return new Reply(jobs,watch);
    }

    private Watch nextWatch(long now) {
        return db.query("""
            SELECT d.city,d.actor FROM mayor_desk d
            JOIN minecraft_identity m ON m.minecraft_uuid=d.actor
            JOIN platform_user u ON u.id=m.platform_user_id AND u.status='ACTIVE'
            JOIN telegram_identity t ON t.platform_user_id=u.id
            WHERE d.server_id=? AND d.refresh_after<=? AND
              (d.requested_at>=? OR (d.subscribed=TRUE AND d.observed_at<=?))
            ORDER BY d.refresh_after,d.city LIMIT 1
            """,(r,i)->new Watch(r.getObject(1,UUID.class),r.getObject(2,UUID.class)),server,now,now-45_000L,now-45_000L)
                .stream().findFirst().orElse(null);
    }

    private void resolve(UUID id,String status) {
        // A late receipt must still be able to resolve the original application.
        if(status.equals("unconfirmed")) return;
        if(status.equals("OK") || status.equals("membership"))
            db.update("UPDATE mayor_application SET resolved=TRUE WHERE decision=?",id);
        else db.update("UPDATE mayor_application SET decision=NULL WHERE decision=? AND resolved=FALSE",id);
    }

    private void accept(Snapshot snapshot,long now) {
        if(snapshot.city()==null || snapshot.actor()==null || snapshot.at()>now+15_000L) throw invalid();
        if(snapshot.at()<now-VIEW_TTL) return;
        var city=snapshot.city();
        var actor=snapshot.actor();
        var desk=snapshot.desk();
        if(desk==null || desk.isNull()) {
            // Access was revoked in the world. Invalidate the cached view immediately.
            db.update("""
                DELETE FROM mayor_desk WHERE server_id=? AND city=? AND actor=? AND observed_at<?
                """,server,city,actor,snapshot.at());
            return;
        }
        if(!desk.isObject() || !city.toString().equals(desk.path("cityId").asText())) throw invalid();
        boolean office=desk.has("officeRole");
        if(office) {
            if(!Set.of("ADMIN","ENGINEER","TREASURER").contains(desk.path("officeRole").asText())) throw invalid();
        } else if(!desk.path("members").isArray() || desk.path("members").size()>256) throw invalid();
        String payload=JSON.writeValueAsString(desk);
        if(payload.length()>524288) throw invalid();
        var previous=db.query("""
            SELECT payload,preferences FROM mayor_desk WHERE server_id=? AND city=? AND actor=? AND observed_at<?
            """,(r,i)->new Saved(0,r.getString(1)==null?null:JSON.readTree(r.getString(1)),
                    MayorNotifications.parse(r.getString(2))),server,city,actor,snapshot.at());
        if(previous.isEmpty()) return;
        db.update("""
            UPDATE mayor_desk SET observed_at=?,payload=?,refresh_after=? WHERE server_id=? AND city=? AND actor=?
            """,snapshot.at(),payload,now+12_000L,server,city,actor);
        var old=previous.getFirst();
        if(office) {
            db.update("""
                UPDATE mayor_desk SET subscribed=FALSE,preferences=NULL WHERE server_id=? AND city=? AND actor=?
                """,server,city,actor);
        } else if(old.desk()!=null && !old.desk().has("officeRole") && old.prefs().subscribed())
            notifications.changes(city,actor,old,desk);
    }

    private void cleanup(long now) {
        if(db.update("UPDATE mayor_lock SET cleaned_at=? WHERE id=1 AND cleaned_at<?",now,now-3600000L)==0) return;
        db.update("DELETE FROM mayor_application WHERE created_at<?",now-WEEK);
        db.update("DELETE FROM mayor_action WHERE created_at<?",now-30L*86_400_000L);
        db.update("DELETE FROM mayor_notice WHERE created_at<?",now-WEEK);
        db.update("DELETE FROM mayor_desk WHERE subscribed=FALSE AND requested_at<?",now-WEEK);
    }
}
