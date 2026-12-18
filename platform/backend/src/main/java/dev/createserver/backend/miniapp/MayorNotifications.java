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

@Service
public class MayorNotifications {
    public record Preferences(boolean residents,boolean projects,boolean diplomacy,boolean treasury,
                              boolean logistics,boolean offlineOnly) {
        boolean subscribed() { return residents || projects || diplomacy || treasury || logistics; }
        boolean permits(String section) {
            return switch(section) {
                case "residents" -> residents;
                case "projects" -> projects;
                case "diplomacy" -> diplomacy;
                case "treasury" -> treasury;
                case "logistics" -> logistics;
                default -> false;
            };
        }
    }
    public record Delivery(UUID id,UUID attemptToken,long telegramUserId,String text,UUID city,String section,UUID item) {}
    public record Receipt(UUID id,UUID attemptToken,String outcome) {}
    private record Pending(UUID id,UUID actor,UUID city,String section,UUID item,String message,
                           Long telegram,Preferences prefs) {}
    private final String server;
    private final Clock clock;
    private final JdbcTemplate db;
    private final CompanionService companion;

    public MayorNotifications(GameSettings settings,Clock clock,JdbcTemplate db,CompanionService companion) {
        server=settings.serverId();
        this.clock=clock;
        this.db=db;
        this.companion=companion;
    }

    static Preferences parse(String raw) {
        return raw==null?new Preferences(false,false,false,false,false,true):JSON.readValue(raw,Preferences.class);
    }

    void application(CompanionService.City city,UUID actor,UUID id,String name) {
        var prefs=db.query("SELECT preferences FROM mayor_desk WHERE server_id=? AND city=? AND actor=?",
                (r,i)->parse(r.getString(1)),server,city.id(),actor);
        if(!prefs.isEmpty() && prefs.getFirst().residents())
            enqueue(city.id(),actor,"residents",id,city.name()+" · "+name+" просит приглашение в город.");
    }

    private void enqueue(UUID city,UUID actor,String section,UUID item,String message) {
        // Bound bursts of simultaneous events, including applications by different people.
        if(db.queryForObject("""
            SELECT COUNT(*) FROM mayor_notice WHERE server_id=? AND actor=? AND created_at>=? AND state<>'SUPPRESSED'
            """,Integer.class,server,actor,clock.millis()-60_000L)>=5) return;
        String safe=message.replaceAll("[\\p{Cntrl}§]"," ");
        if(safe.length()>480) safe=safe.substring(0,Character.isHighSurrogate(safe.charAt(479))?479:480)+"…";
        db.update("""
            INSERT INTO mayor_notice(id,server_id,city,actor,section,item,message,created_at,state)
            VALUES(?,?,?,?,?,?,?,?,'PENDING')
            """,UUID.randomUUID(),server,city,actor,section,item,safe,clock.millis());
    }

    private static Map<String,JsonNode> indexed(JsonNode desk,String list) {
        var rows=new HashMap<String,JsonNode>();
        for(var item:desk.path(list)) rows.put(item.path("id").asText(),item);
        return rows;
    }

    private static Set<String> issues(JsonNode desk) {
        var issues=new LinkedHashSet<String>();
        for(var route:desk.path("logistics").path("routes"))
            if(route.path("problem").asBoolean()) issues.add(route.path("name").asText());
        return issues;
    }

    private static boolean shortfall(JsonNode desk) {
        long balance=desk.path("treasury").path("balance").asLong(-1);
        if(balance<0) return false;
        if(balance==0) return true;
        for(var job:desk.path("projects"))
            if("PENDING_FUNDING".equals(job.path("status").asText()) && job.path("reward").asLong()>balance) return true;
        return false;
    }

    void changes(UUID city,UUID actor,Saved saved,JsonNode next) {
        var before=saved.desk();
        var prefs=saved.prefs();
        String prefix=next.path("name").asText()+" · ";
        if(prefs.projects()) {
            var previous=indexed(before,"projects");
            for(var job:next.path("projects")) {
                String id=job.path("id").asText();
                var old=previous.get(id);
                String title=job.path("title").asText();
                String note=null;
                if(job.path("canAssign").asBoolean() && (old==null ||
                        job.path("applicants").size()>old.path("applicants").size()))
                    note="Новые заявки на проект «"+title+"». Выберите исполнителя.";
                if("REVIEW".equals(job.path("status").asText()) &&
                        (old==null || !"REVIEW".equals(old.path("status").asText())))
                    note="Проект «"+title+"» готов к проверке.";
                if(note!=null) enqueue(city,actor,"projects",UUID.fromString(id),prefix+note);
            }
        }
        if(prefs.diplomacy()) for(String list:List.of("votes","alliances")) {
            var previous=indexed(before,list);
            for(var row:next.path(list)) {
                String id=row.path("id").asText();
                if(!previous.containsKey(id)) enqueue(city,actor,"diplomacy",UUID.fromString(id),prefix+
                        (list.equals("votes")?"Голосование совета · "+row.path("title").asText()
                                :"Город приглашён в «"+row.path("name").asText()+"»."));
            }
        }
        if(prefs.treasury() && !shortfall(before) && shortfall(next))
            enqueue(city,actor,"treasury",null,prefix+"Средств в казне не хватает. Проверьте баланс и заявки на финансирование.");
        if(prefs.logistics()) {
            var incidents=issues(next);
            incidents.removeAll(issues(before));
            if(!incidents.isEmpty()) enqueue(city,actor,"logistics",null,prefix+"Проверьте маршрут «"+incidents.iterator().next()+"».");
        }
    }

    @Transactional
    public List<Delivery> claim() {
        lock(db);
        var rows=db.query("""
            SELECT n.id,n.actor,n.city,n.section,n.item,n.message,t.telegram_user_id,d.preferences FROM mayor_notice n
            LEFT JOIN mayor_desk d ON d.actor=n.actor AND d.city=n.city AND d.server_id=n.server_id
            LEFT JOIN minecraft_identity m ON m.minecraft_uuid=n.actor
            LEFT JOIN platform_user u ON u.id=m.platform_user_id AND u.status='ACTIVE'
            LEFT JOIN telegram_identity t ON t.platform_user_id=u.id
            WHERE n.server_id=? AND n.state='PENDING' AND n.created_at>=?
              AND (d.actor IS NULL OR d.subscribed=FALSE OR d.observed_at>=?)
            ORDER BY n.created_at,n.id LIMIT 5
            """,(r,i)->new Pending(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getObject(3,UUID.class),
                r.getString(4),r.getObject(5,UUID.class),r.getString(6),r.getObject(7,Long.class),parse(r.getString(8))),
                server,clock.millis()-900_000L,clock.millis()-VIEW_TTL);
        var deliveries=new ArrayList<Delivery>();
        for(var row:rows) {
            if(row.telegram()==null || !row.prefs().permits(row.section()) || !allowed(row)) {
                db.update("UPDATE mayor_notice SET state='SUPPRESSED' WHERE id=?",row.id());
                continue;
            }
            UUID attempt=UUID.randomUUID();
            db.update("UPDATE mayor_notice SET state='SENDING',attempt_token=? WHERE id=?",attempt,row.id());
            deliveries.add(new Delivery(row.id(),attempt,row.telegram(),row.message(),row.city(),row.section(),row.item()));
        }
        return deliveries;
    }

    private boolean allowed(Pending row) {
        var world=companion.worldProfile(row.actor());
        if(!"CURRENT".equals(world.cityState()) || (row.prefs().offlineOnly() && !"OFFLINE".equals(world.onlineState())))
            return false;
        if(row.section().equals("residents")) {
            var applicants=db.queryForList("""
                SELECT a.applicant FROM mayor_application a JOIN minecraft_identity m ON a.applicant=m.minecraft_uuid
                JOIN platform_user u ON u.id=m.platform_user_id AND u.status='ACTIVE'
                WHERE a.id=? AND a.resolved=FALSE AND a.decision IS NULL AND a.created_at>=?
                """,UUID.class,row.item(),clock.millis()-WEEK);
            if(applicants.isEmpty() || world.snapshot().cities().stream().anyMatch(c->member(c,applicants.getFirst())))
                return false;
        }
        return world.snapshot().cities().stream().anyMatch(c->c.id().equals(row.city()) && owns(c,row.actor()));
    }

    @Transactional
    public void acknowledge(Receipt receipt) {
        if(receipt==null || receipt.id()==null || receipt.attemptToken()==null || receipt.outcome()==null ||
                !Set.of("SENT","FAILED","UNCERTAIN").contains(receipt.outcome()) ||
                db.update("""
                    UPDATE mayor_notice SET state=? WHERE server_id=? AND id=? AND attempt_token=?
                    AND (state='SENDING' OR state=?)
                    """,receipt.outcome(),server,receipt.id(),receipt.attemptToken(),receipt.outcome())!=1)
            throw new AccountFailure(409,"INVALID_NOTICE_RECEIPT");
    }
}
