package dev.createserver.backend.miniapp;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** Keep private join aliases out of the roster. Older accounts may predate game provisioning. */
final class CompanionNames {
    private CompanionNames() {}

    static String display(String current,String join,String fallback) {
        if(join!=null && current!=null && !current.equalsIgnoreCase(join) && current.matches("[A-Za-z0-9_]{3,16}")
                && !current.matches("(?i)cs[a-z0-9]{14}")) return current;
        if(fallback==null || fallback.isBlank() || fallback.equalsIgnoreCase(join)
                || fallback.matches("(?i)(cs[a-z0-9]{14}|[a-f0-9]{32})")) return "Игрок";
        return fallback;
    }

    static List<String> roster(JdbcTemplate db,List<UUID> members) {
        if(members.isEmpty()) return List.of();
        var ids=new LinkedHashSet<>(members);
        var placeholders=String.join(",",Collections.nCopies(ids.size(),"?"));
        var result=new HashMap<UUID,String>();
        db.query("""
            SELECT m.minecraft_uuid,m.current_name,m.join_name,c.username FROM minecraft_identity m
            LEFT JOIN account_credentials c ON c.platform_user_id=m.platform_user_id WHERE m.minecraft_uuid IN (
            """+placeholders+")",r->{
                result.put(r.getObject(1,UUID.class),display(r.getString(2),r.getString(3),r.getString(4)));
            },ids.toArray());
        return members.stream().map(id->result.getOrDefault(id,"Игрок")).toList();
    }
}
