package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/** Translate user input into a closed set of game commands. Never forward a client-supplied actor. */
public final class MayorActions {
    private MayorActions() {}
    public record Request(UUID request,String kind,Map<String,Object> args) {}
    record Prepared(String label,Map<String,Object> args) {}
    private record Target(UUID id,String name) {}
    private static final Map<String,String> ROLES=Map.of("ADMIN","администратор","ENGINEER","инженер",
            "TREASURER","казначей","RESIDENT","житель","BUILDER","строитель");

    static AccountFailure invalid() { return new AccountFailure(400,"INVALID_MAYOR_ACTION"); }
    static String clean(String value,int limit,boolean optional) {
        if(value==null && optional) return "";
        if(value==null || value.length()>limit || (!optional && value.isBlank()) ||
                value.codePoints().anyMatch(c->Character.isISOControl(c) || c==167 || Character.getType(c)==Character.FORMAT
                        || Character.getType(c)==Character.SURROGATE)) throw invalid();
        return value.strip();
    }

    private static String text(Map<String,Object> args,String key,int limit) {
        if(!(args.get(key) instanceof String value)) throw invalid();
        return clean(value,limit,false);
    }

    private static UUID id(Map<String,Object> args,String key) {
        String value=text(args,key,36);
        try {
            UUID id=UUID.fromString(value);
            if(!value.equalsIgnoreCase(id.toString())) throw invalid();
            return id;
        } catch(IllegalArgumentException ex) { throw invalid(); }
    }

    private static JsonNode match(JsonNode data,String list,String key,UUID id) {
        for(var item:data.path(list)) if(id.toString().equals(item.path(key).asText())) return item;
        throw new AccountFailure(409,"MAYOR_STALE");
    }

    private static long revision(Map<String,Object> args,JsonNode item) {
        var v=args.get("revision");
        if(!(v instanceof Integer || v instanceof Long)) throw invalid();
        long revision=((Number)v).longValue();
        if(revision<0 || revision!=item.path("revision").asLong(-1)) throw new AccountFailure(409,"MAYOR_STALE");
        return revision;
    }

    static Prepared prepare(JdbcTemplate db,String server,UUID city,Request request,JsonNode desk,long now) {
        var args=request.args();
        if(args==null || args.isEmpty() || args.size()>3) throw invalid();
        var prepared=switch(request.kind()) {
            case "ANNOUNCE" -> {
                String text=text(args,"text",128);
                if(db.queryForObject("""
                    SELECT COUNT(*) FROM mayor_action WHERE server_id=? AND city=? AND kind='ANNOUNCE'
                      AND status IN ('PENDING','OK') AND created_at>=?
                    """,Integer.class,server,city,now-60_000L)>0) throw new AccountFailure(429,"RATE_LIMITED");
                yield new Prepared("Объявление · "+text,Map.of("text",text));
            }
            case "INVITE" -> {
                String name=text(args,"name",16);
                if(!name.matches("[A-Za-z0-9_]{3,16}")) throw invalid();
                var targets=db.query("""
                    SELECT m.minecraft_uuid,m.current_name FROM minecraft_identity m JOIN platform_user u
                    ON u.id=m.platform_user_id AND u.status='ACTIVE' WHERE LOWER(m.current_name)=? LIMIT 2
                    """,(r,i)->new Target(r.getObject(1,UUID.class),r.getString(2)),name.toLowerCase(Locale.ROOT));
                if(targets.size()!=1) throw new AccountFailure(404,"PLAYER_NOT_FOUND");
                var target=targets.getFirst();
                yield new Prepared("Приглашение · "+target.name(),Map.of("target",target.id()));
            }
            case "REVOKE" -> {
                var token=id(args,"token");
                var invite=match(desk,"invites","token",token);
                yield new Prepared("Отзыв приглашения · "+invite.path("name").asText(),Map.of("token",token));
            }
            case "APPROVE_APPLICATION","DECLINE_APPLICATION" -> {
                var application=id(args,"application");
                var rows=db.query("""
                    SELECT a.applicant,m.current_name FROM mayor_application a
                    JOIN minecraft_identity m ON m.minecraft_uuid=a.applicant
                    JOIN platform_user u ON u.id=m.platform_user_id AND u.status='ACTIVE'
                    WHERE a.server_id=? AND a.city=? AND a.id=? AND a.resolved=FALSE
                        AND a.decision IS NULL AND a.created_at>=?
                    """,(r,i)->new Target(r.getObject(1,UUID.class),r.getString(2)),server,city,application,now-MayorService.WEEK);
                if(rows.isEmpty()) throw new AccountFailure(409,"MAYOR_STALE");
                db.update("UPDATE mayor_application SET decision=? WHERE id=?",request.request(),application);
                var target=rows.getFirst();
                yield "APPROVE_APPLICATION".equals(request.kind())
                        ?new Prepared("Приглашение по заявке · "+target.name(),Map.of("target",target.id()))
                        :new Prepared("Отказ по заявке · "+target.name(),Map.of());
            }
            case "ROLE" -> {
                var target=id(args,"target");
                String role=text(args,"role",20),previous=text(args,"previousRole",20);
                if(!ROLES.containsKey(role) || !ROLES.containsKey(previous) || role.equals(previous)) throw invalid();
                var member=match(desk,"members","id",target);
                if(!previous.equals(member.path("role").asText())) throw new AccountFailure(409,"MAYOR_STALE");
                yield new Prepared(member.path("name").asText()+" · "+ROLES.get(role),
                        Map.of("target",target,"role",role,"previousRole",previous));
            }
            case "ASSIGN","RETURN" -> {
                var project=id(args,"project");
                var item=match(desk,"projects","id",project);
                var rev=revision(args,item);
                String title=item.path("title").asText();
                if("RETURN".equals(request.kind()) && item.path("canReturn").asBoolean())
                    yield new Prepared("На доработку · "+title,Map.of("project",project,"revision",rev,"note",text(args,"note",160)));
                if(!"ASSIGN".equals(request.kind()) || !item.path("canAssign").asBoolean()) throw invalid();
                var target=id(args,"target");
                var person=match(item,"applicants","id",target);
                yield new Prepared(title+" · "+person.path("name").asText(),Map.of("project",project,"revision",rev,"target",target));
            }
            case "YES","NO" -> {
                var alliance=id(args,"alliance");
                var vote=id(args,"vote");
                var item=match(desk,"votes","id",vote);
                if(!alliance.toString().equals(item.path("alliance").asText()) || item.path("expires").asLong()<=now)
                    throw new AccountFailure(409,"MAYOR_STALE");
                yield new Prepared(("YES".equals(request.kind())?"За":"Против")+" · "+item.path("title").asText(),
                        Map.of("alliance",alliance,"vote",vote,"revision",revision(args,item)));
            }
            case "ALLIANCE_ACCEPT","ALLIANCE_DECLINE" -> {
                var alliance=id(args,"alliance");
                var item=match(desk,"alliances","id",alliance);
                yield new Prepared(("ALLIANCE_ACCEPT".equals(request.kind())?"Приглашение принято":"Приглашение отклонено")
                        +" · "+item.path("name").asText(),Map.of("alliance",alliance,"revision",revision(args,item)));
            }
            default -> throw invalid();
        };
        if(args.size()!=Math.max(1,prepared.args().size()) || prepared.label().length()>240) throw invalid();
        return prepared;
    }
}
