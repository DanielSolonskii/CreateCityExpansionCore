package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.game.GameSettings;
import java.security.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional
public class MayorService {
    static final long VIEW_TTL = 60_000L, ACTION_TTL = 45_000L, WEEK = 604_800_000L;
    static final JsonMapper JSON = JsonMapper.builder().build();
    private final JdbcTemplate db;
    private final CompanionService companion;
    private final MayorNotifications notifications;
    private final Clock clock;
    private final String server;

    public MayorService(JdbcTemplate db, CompanionService companion, MayorNotifications notifications,
                        GameSettings settings, Clock clock) {
        this.db=db;
        this.companion=companion;
        this.notifications=notifications;
        this.server=settings.serverId();
        this.clock=clock;
    }

    record Player(UUID id, String name) {}
    record Access(Player player, CompanionService.City city, boolean current,List<CompanionService.City> cities) {}
    public record Listing(UUID id,String name,boolean applied) {}
    public record Applicant(UUID id,String name,String text,long at) {}
    public record Article(String text,String author,long at) {}
    public record Entry(UUID id,String kind,String label,String status,long at) {}
    public record City(UUID id,String name,int level,String role,int plots,long blocks) {}
    public record View(City city,boolean current,Instant observedAt,JsonNode desk,List<Applicant> applications,
                       List<Entry> history,MayorNotifications.Preferences preferences) {}
    record Saved(long at, JsonNode desk, MayorNotifications.Preferences prefs) {}
    public record Office(boolean current,Instant observedAt,JsonNode desk) {}

    static void lock(JdbcTemplate db) {
        db.queryForObject("SELECT id FROM mayor_lock WHERE id=1 FOR UPDATE",Integer.class);
    }

    private Player player(long telegram) {
        var rows=db.query("""
            SELECT m.minecraft_uuid,m.current_name FROM telegram_identity t
            JOIN platform_user u ON u.id=t.platform_user_id AND u.status='ACTIVE'
            JOIN minecraft_identity m ON m.platform_user_id=u.id WHERE t.telegram_user_id=?
            """,(r,i)->new Player(r.getObject(1,UUID.class),r.getString(2)),telegram);
        if(rows.isEmpty()) throw new AccountFailure(403,"ACCOUNT_UNAVAILABLE");
        return rows.getFirst();
    }

    static boolean owns(CompanionService.City city,UUID actor) {
        return city.members().stream().anyMatch(m -> m.minecraftUuid().equals(actor) && "OWNER".equals(m.role()));
    }

    static boolean member(CompanionService.City city,UUID actor) {
        return city.members().stream().anyMatch(m -> m.minecraftUuid().equals(actor) && !"OPERATOR_MANAGER".equals(m.role()));
    }

    private Access access(long telegram,UUID id,boolean owner) {
        var p=player(telegram);
        var world=companion.worldProfile(p.id());
        if(world.snapshot()!=null) for(var city:world.snapshot().cities()) {
            if(city.id().equals(id) && (owner ? owns(city,p.id()) : member(city,p.id())))
                return new Access(p,city,"CURRENT".equals(world.cityState()),world.snapshot().cities());
        }
        throw new AccountFailure(403,"MAYOR_ACCESS_DENIED");
    }

    private static void requireLive(boolean live) {
        if(!live) throw new AccountFailure(409,"MAYOR_STALE");
    }

    @Transactional(readOnly=true)
    public List<Listing> cities(long telegram) {
        var p=player(telegram);
        var world=companion.worldProfile(p.id());
        requireLive("CURRENT".equals(world.cityState()));
        if(world.snapshot().cities().stream().anyMatch(c->member(c,p.id()))) return List.of();
        var applied=new HashSet<>(applied(p.id()));
        return world.snapshot().cities().stream().map(c->new Listing(c.id(),c.name(),applied.contains(c.id())))
                .sorted(Comparator.comparing(Listing::name,String.CASE_INSENSITIVE_ORDER)).toList();
    }

    @Transactional(readOnly=true)
    public List<UUID> applied(UUID actor) {
        return db.queryForList("""
                SELECT DISTINCT city FROM mayor_application
                WHERE server_id=? AND applicant=? AND resolved=FALSE AND created_at>=? ORDER BY city
                """, UUID.class, server, actor, clock.millis()-WEEK);
    }

    public void apply(long telegram, UUID city, String message) {
        lock(db);
        submitApplication(player(telegram), city, message, false);
    }

    public void applyToOpening(long telegram, UUID city, String message) {
        lock(db);
        submitApplication(player(telegram), city, message, true);
    }

    public boolean applyToOpening(UUID actor, UUID city) {
        lock(db);
        var applicant = db.query("""
                SELECT m.minecraft_uuid,m.current_name FROM minecraft_identity m
                JOIN platform_user u ON u.id=m.platform_user_id AND u.status='ACTIVE'
                JOIN telegram_identity t ON t.platform_user_id=u.id WHERE m.minecraft_uuid=?
                """, (r,i) -> new Player(r.getObject(1,UUID.class), r.getString(2)), actor)
                .stream().findFirst().orElseThrow(() -> new AccountFailure(403, "ACCOUNT_UNAVAILABLE"));
        return submitApplication(applicant, city, "Хочу присоединиться к городу", true);
    }

    private boolean submitApplication(Player p, UUID city, String message, boolean requireOpening) {
        String text=MayorActions.clean(message,160,false);
        var world=companion.worldProfile(p.id());
        requireLive("CURRENT".equals(world.cityState()));
        var cities=world.snapshot().cities();
        if(cities.stream().anyMatch(c->member(c,p.id()))) throw new AccountFailure(409,"ALREADY_MEMBER");
        var target=cities.stream().filter(c->city.equals(c.id())).findFirst()
                .orElseThrow(()->new AccountFailure(404,"CITY_UNAVAILABLE"));
        long now=clock.millis();
        if (requireOpening && target.opening(now, world.snapshot().observedAt()) == null)
            throw new AccountFailure(404, "CITY_UNAVAILABLE");
        if(db.queryForObject("""
            SELECT COUNT(*) FROM mayor_application WHERE server_id=? AND city=? AND applicant=?
                AND resolved=FALSE AND created_at>=?
            """,Integer.class,server,city,p.id(),now-WEEK)>0) return false;
        if(db.queryForObject("SELECT COUNT(*) FROM mayor_application WHERE server_id=? AND applicant=? AND created_at>=?",
                Integer.class,server,p.id(),now-86_400_000L)>=5) throw new AccountFailure(429,"RATE_LIMITED");
        var id=UUID.randomUUID();
        db.update("INSERT INTO mayor_application(id,server_id,city,applicant,message,created_at) VALUES(?,?,?,?,?,?)",
                id,server,city,p.id(),text,now);
        target.members().stream().filter(m->"OWNER".equals(m.role())).findFirst().ifPresent(m ->
                notifications.application(target,m.minecraftUuid(),id,p.name()));
        return true;
    }

    @Transactional(readOnly=true)
    public List<Article> announcements(long telegram, UUID city) {
        var a=access(telegram,city,false);
        requireLive(a.current());
        return db.query("""
            SELECT args,author,created_at FROM mayor_action WHERE server_id=? AND city=? AND kind='ANNOUNCE'
                AND status='OK' ORDER BY created_at DESC LIMIT 20
            """,(r,i)->new Article(JSON.readTree(r.getString(1)).path("text").asText(),r.getString(2),r.getLong(3)),
                server,city);
    }

    private Saved saved(UUID city,UUID actor) {
        var rows=db.query("SELECT observed_at,payload,preferences FROM mayor_desk WHERE server_id=? AND city=? AND actor=?",
                (r,i)->new Saved(r.getLong(1),r.getString(2)==null?null:JSON.readTree(r.getString(2)),
                        MayorNotifications.parse(r.getString(3))),server,city,actor);
        return rows.isEmpty()?new Saved(0,null,MayorNotifications.parse(null)):rows.getFirst();
    }

    private void watch(UUID city,UUID actor,long now) {
        if(db.update("UPDATE mayor_desk SET requested_at=? WHERE server_id=? AND city=? AND actor=?",
                now,server,city,actor)==0)
            db.update("INSERT INTO mayor_desk(server_id,city,actor,requested_at,observed_at,refresh_after) VALUES(?,?,?,?,0,0)",
                    server,city,actor,now);
    }

    private boolean fresh(Access a,Saved saved) {
        if(!a.current() || saved.desk()==null || saved.at()<clock.millis()-VIEW_TTL) return false;
        Long boot=db.query("SELECT started_at FROM server_bridge_boot WHERE server_id=? ORDER BY started_at DESC LIMIT 1",
                r->r.next()?r.getTimestamp(1).getTime():null,server);
        return boot!=null && saved.at()>=boot;
    }

    public Office office(long telegram,UUID id) {
        lock(db);
        var a=access(telegram,id,false);
        var actor=a.player().id();
        String role=a.city().members().stream().filter(m->actor.equals(m.minecraftUuid()))
                .map(CompanionService.Member::role).findFirst().orElse("");
        if(!Set.of("ADMIN","TREASURER","ENGINEER").contains(role)) throw new AccountFailure(403,"MAYOR_ACCESS_DENIED");
        watch(id,actor,clock.millis());
        var saved=saved(id,actor);
        if(saved.desk()==null || !role.equals(saved.desk().path("officeRole").asText()))
            return new Office(false,null,null);
        var data=JSON.createObjectNode();
        data.put("officeRole",role);
        if(!role.equals("ENGINEER")) data.set("treasury",saved.desk().path("treasury"));
        if(!role.equals("TREASURER")) data.set("projects",saved.desk().path("projects"));
        return new Office(fresh(a,saved),Instant.ofEpochMilli(saved.at()),data);
    }

    private boolean authorized(Access a,Saved saved) {
        return fresh(a,saved) && !saved.desk().has("officeRole");
    }

    public View desk(long telegram,UUID id) {
        lock(db);
        var a=access(telegram,id,true);
        var c=a.city();
        long now=clock.millis();
        var actor=a.player().id();
        watch(id,actor,now);
        var saved=saved(id,actor);
        var summary=new City(id,c.name(),c.level(),"OWNER",c.plots(),c.blocks());
        if(!authorized(a,saved)) {
            // Only the actor's previously confirmed view is available offline. Never mix it
            // with newly arrived applications or decisions from a different owner.
            boolean cached=saved.desk()!=null && !saved.desk().has("officeRole");
            return new View(summary,false,cached?Instant.ofEpochMilli(saved.at()):null,cached?saved.desk():null,
                    List.of(),List.of(),saved.prefs());
        }
        var members=new HashSet<UUID>();
        for(var town:a.cities()) for(var m:town.members())
            if(!"OPERATOR_MANAGER".equals(m.role())) members.add(m.minecraftUuid());
        var applications=db.query("""
            SELECT a.id,m.current_name,a.message,a.created_at,a.applicant FROM mayor_application a
            JOIN minecraft_identity m ON m.minecraft_uuid=a.applicant
            JOIN platform_user u ON m.platform_user_id=u.id AND u.status='ACTIVE'
            WHERE a.server_id=? AND a.city=? AND a.resolved=FALSE AND a.decision IS NULL AND a.created_at>=?
            ORDER BY a.created_at DESC LIMIT 100
            """,(r,i)->members.contains(r.getObject(5,UUID.class))?null:
                    new Applicant(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getLong(4)),
                server,id,now-WEEK).stream().filter(Objects::nonNull).toList();
        var history=db.query("""
            SELECT id,kind,label,status,created_at,delivered FROM mayor_action WHERE server_id=? AND city=?
            ORDER BY created_at DESC LIMIT 60
            """,this::entry,server,id);
        return new View(summary,true,
                saved.at()==0?null:Instant.ofEpochMilli(saved.at()),saved.desk(),applications,history,saved.prefs());
    }

    public MayorNotifications.Preferences preferences(long telegram,UUID city,MayorNotifications.Preferences prefs) {
        lock(db);
        var a=access(telegram,city,true);
        var actor=a.player().id();
        requireLive(authorized(a,saved(city,actor)));
        watch(city,actor,clock.millis());
        db.update("UPDATE mayor_desk SET preferences=?,subscribed=? WHERE server_id=? AND city=? AND actor=?",
                JSON.writeValueAsString(prefs),prefs.subscribed(),server,city,actor);
        return prefs;
    }

    private Entry entry(ResultSet r,int i) throws SQLException {
        String status=r.getString(4);
        if("PENDING".equals(status) && r.getLong(5)<clock.millis()-ACTION_TTL)
            status=r.getBoolean(6)?"unconfirmed":"stale";
        return new Entry(r.getObject(1,UUID.class),r.getString(2),r.getString(3),status,r.getLong(5));
    }

    private Optional<Entry> lookup(UUID city,UUID actor,UUID request) {
        return db.query("""
            SELECT id,kind,label,status,created_at,delivered FROM mayor_action
            WHERE server_id=? AND city=? AND actor=? AND id=?
            """,this::entry,server,city,actor,request).stream().findFirst();
    }

    @Transactional(readOnly=true)
    public Entry result(long telegram,UUID city,UUID request) {
        var a=access(telegram,city,true);
        requireLive(a.current());
        return lookup(city,a.player().id(),request).orElseThrow(()->new AccountFailure(404,"UNKNOWN_REQUEST"));
    }

    private static String fingerprint(MayorActions.Request request) {
        if(request.args()==null || request.args().size()>3) throw MayorActions.invalid();
        byte[] source=JSON.writeValueAsBytes(new TreeMap<>(request.args()));
        if(source.length>2048) throw MayorActions.invalid();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source));
        } catch(NoSuchAlgorithmException missing) { throw new IllegalStateException(missing); }
    }

    public Entry action(long telegram,UUID city,MayorActions.Request request) {
        if(request==null || request.request()==null || request.kind()==null) throw MayorActions.invalid();
        lock(db);
        var a=access(telegram,city,true);
        var actor=a.player().id();
        String fingerprint=fingerprint(request);
        var existing=lookup(city,actor,request.request());
        if(existing.isPresent()) {
            if(!existing.get().kind().equals(request.kind()) || !fingerprint.equals(db.queryForObject(
                    "SELECT fingerprint FROM mayor_action WHERE id=?",String.class,request.request())))
                throw new AccountFailure(409,"REQUEST_CONFLICT");
            return existing.get();
        }
        var state=saved(city,actor);
        requireLive(authorized(a,state));
        long now=clock.millis();
        if(db.queryForObject("SELECT COUNT(*) FROM mayor_action WHERE id=?",Integer.class,request.request())>0)
            throw new AccountFailure(409,"REQUEST_CONFLICT");
        checkActionLimit(actor, now);
        var command=MayorActions.prepare(db,server,city,request,state.desk(),now);
        return enqueue(a, telegram, request, fingerprint, command, now);
    }

    // This is the only command available to non-owners. Never accept a command kind or actor from the launcher.
    public void recruit(long telegram, UUID city, String specialty) {
        if (!"closed".equals(specialty) && (specialty == null || !CompanionService.Recruitment.SPECIALTIES.contains(specialty)))
            throw MayorActions.invalid();
        lock(db);
        var a = access(telegram, city, false);
        requireLive(a.current());
        UUID actor = a.player().id();
        if (!a.city().canRecruit(actor)) throw new AccountFailure(403, "MAYOR_ACCESS_DENIED");

        var request = new MayorActions.Request(UUID.randomUUID(), "RECRUIT", Map.of("specialty", specialty));
        String fingerprint = fingerprint(request);
        long now = clock.millis();
        var pending = db.query("""
                SELECT actor,fingerprint FROM mayor_action WHERE server_id=? AND city=? AND kind='RECRUIT'
                AND status='PENDING' AND created_at>=?
                """, (r,i) -> actor.equals(r.getObject(1,UUID.class)) && fingerprint.equals(r.getString(2)),
                server, city, now-ACTION_TTL);
        if (!pending.isEmpty()) {
            if (pending.getFirst()) return;
            throw new AccountFailure(409, "MAYOR_STALE");
        }
        checkActionLimit(actor, now);
        String label = "closed".equals(specialty) ? "Закрыть набор в город" : "Открыть набор в город";
        enqueue(a, telegram, request, fingerprint, new MayorActions.Prepared(label, request.args()), now);
    }

    private void checkActionLimit(UUID actor, long now) {
        if(db.queryForObject("SELECT COUNT(*) FROM mayor_action WHERE actor=? AND created_at>=?",Integer.class,
                actor,now-60_000L)>=10) throw new AccountFailure(429,"RATE_LIMITED");
    }

    private Entry enqueue(Access a, long telegram, MayorActions.Request request, String fingerprint,
                          MayorActions.Prepared command, long now) {
        db.update("""
            INSERT INTO mayor_action(id,server_id,city,actor,telegram_id,author,kind,args,fingerprint,label,created_at,status)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,'PENDING')
            """,request.request(),server,a.city().id(),a.player().id(),telegram,a.player().name(),request.kind(),
                JSON.writeValueAsString(command.args()),fingerprint,command.label(),now);
        return new Entry(request.request(),request.kind(),command.label(),"PENDING",now);
    }
}
