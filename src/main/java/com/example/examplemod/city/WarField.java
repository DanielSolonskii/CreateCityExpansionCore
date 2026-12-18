package com.example.examplemod.city;

import java.util.*;
import net.minecraft.nbt.*;

/** Per-war continuity. Grace is charged in live samples, absence in real time. */
final class WarField {
    static final long DAY=86_400_000L;
    static final long DEFENCE=30_000, OFFENCE=15_000;
    private static final class Fighter {
        long ready,combat;
        boolean penalty;
    }
    private final Map<UUID,Fighter> players=new HashMap<>();
    private final Map<UUID,Long> absent=new HashMap<>(),active=new HashMap<>();
    final Set<UUID> holding=new HashSet<>();
    long defence=DEFENCE, offence=OFFENCE, sample;
    boolean disconnected, waiting, unattended;
    UUID request;
    WarView.Field snapshot=WarView.Field.NONE;

    boolean ready(UUID player,long now) {
        var f=players.get(player);
        return f==null || !f.penalty && now>=f.ready;
    }
    long delay(UUID player,long now) {
        var f=players.get(player);
        return f==null?0:Math.max(0,f.ready-now);
    }
    void fallen(UUID id) {
        holding.remove(id);
        var f=players.get(id);
        if(f!=null)f.combat=0;
    }
    long combat(UUID player,long now) {
        var f=players.get(player);
        return f==null?0:Math.max(0,f.combat-now);
    }
    void hit(UUID id,long now) {
        players.computeIfAbsent(id,k->new Fighter()).combat=now+20_000;
    }
    void join(UUID id,long now) {
        var f=players.computeIfAbsent(id,k->new Fighter());
        f.ready=Math.max(f.ready,now+(f.penalty?30_000:10_000));
        f.penalty=false;
    }
    boolean leave(UUID id,boolean atPoint,long now) {
        var f=players.get(id);
        boolean tagged=f!=null && f.combat>now;
        if(tagged) {
            f.penalty=true;
            f.combat=0;
        }
        if(holding.remove(id) && holding.isEmpty() && atPoint && !tagged && offence>0)
            disconnected=true;
        return tagged;
    }
    void clear() {
        offence=OFFENCE;
        defence=DEFENCE;
        holding.clear();
        disconnected=waiting=unattended=false;
        snapshot=WarView.Field.NONE;
    }
    long elapsed(long now) {
        long dt=sample==0?0:Math.clamp(now-sample,0,1000);
        sample=now;
        return dt;
    }
    // A login under ten active minutes cannot restart the long absence timer.
    boolean activity(UUID id,boolean present,long now,long dt) {
        if(!present) {
            active.remove(id);
            return absent.putIfAbsent(id,now)==null;
        }
        if(!absent.containsKey(id)) return false;
        long duration=active.merge(id,dt,Long::sum);
        if(duration<600_000) return false;
        absent.remove(id);
        active.remove(id);
        if(id.equals(request)) request=null;
        return true;
    }
    boolean quiet(UUID state,long now) {
        return absent.containsKey(state) && now-absent.get(state)>=DAY;
    }
    void report(UUID missing,long now) {
        String mode=disconnected?"return":waiting?"link":unattended?"alone":
                missing!=null && quiet(missing,now)?"quiet":"";
        snapshot=new WarView.Field(mode,disconnected?offence:waiting?defence:0,
                missing,missing==null?0:absent.getOrDefault(missing,0L),missing!=null && missing.equals(request));
    }
    void save(CompoundTag root) {
        var t=new CompoundTag();
        t.putLong("Offence",offence);
        t.putLong("Defence",defence);
        t.putBoolean("Disconnected",disconnected);
        t.putBoolean("Waiting",waiting);
        t.putBoolean("Alone",unattended);
        if(request!=null)t.putUUID("Request",request);
        var away=new ListTag();
        absent.forEach((id,since)->{
            var row=new CompoundTag();
            row.putUUID("Id",id);
            row.putLong("Since",since);
            away.add(row);
        });
        t.put("Absent",away);
        var roster=new ListTag();
        players.forEach((id,f)->{
            var row=new CompoundTag();
            row.putUUID("Id",id);
            row.putLong("Ready",f.ready);
            row.putLong("Combat",f.combat);
            row.putBoolean("Penalty",f.penalty);
            roster.add(row);
        });
        t.put("Roster",roster);
        root.put("Continuity",t);
    }
    void load(CompoundTag root,WarView.Battle raw) {
        if(!root.contains("Continuity"))return;
        var t=root.getCompound("Continuity");
        offence=t.getLong("Offence");
        defence=t.getLong("Defence");
        disconnected=t.getBoolean("Disconnected");
        waiting=t.getBoolean("Waiting");
        unattended=t.getBoolean("Alone");
        request=t.hasUUID("Request")?t.getUUID("Request"):null;
        if(!t.contains("Offence",Tag.TAG_LONG) || !t.contains("Defence",Tag.TAG_LONG)
                || offence<0 || offence>OFFENCE || defence<0 || defence>DEFENCE
                || request!=null && !raw.involves(request) || raw.target()==null && (waiting||disconnected||unattended))
            throw new IllegalArgumentException("Invalid war continuity");
        for(var item:t.getList("Absent",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)item;
            UUID id=row.getUUID("Id");
            if(!raw.involves(id) || row.getLong("Since")<=0 || absent.putIfAbsent(id,row.getLong("Since"))!=null)
                throw new IllegalArgumentException("Invalid state absence");
        }
        for(var item:t.getList("Roster",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)item;
            var f=new Fighter();
            f.ready=row.getLong("Ready");
            f.combat=row.getLong("Combat");
            f.penalty=row.getBoolean("Penalty");
            if(f.ready<0 || f.combat<0 || players.putIfAbsent(row.getUUID("Id"),f)!=null)
                throw new IllegalArgumentException("Invalid fighter timer");
        }
        snapshot=raw.field();
    }
}
