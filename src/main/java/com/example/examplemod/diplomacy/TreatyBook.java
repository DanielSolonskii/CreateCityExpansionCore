package com.example.examplemod.diplomacy;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.estate.Estate;
import net.minecraft.nbt.*;
import java.util.*;

/** One signed revision per city pair and subject. All times are real UTC milliseconds. */
public final class TreatyBook {
    public enum Kind {
        LEASE, MANAGEMENT, TRADE, TRANSIT;
        public boolean land() { return this == LEASE || this == MANAGEMENT; }
    }
    public enum Action { VIEW, PROPOSE, SIGN, COUNTER, DECLINE, WITHDRAW, END, CANCEL_END, GRANT, REVOKE }
    public enum Status { PENDING, ACTIVE, DECLINED, WITHDRAWN, ENDED, EXPIRED, CANCELLED }
    public record Command(Action action, UUID id, long revision, UUID other, Kind kind,
                          UUID estate, int days, long fee, String note) {}
    @FunctionalInterface public interface Payment { boolean pay(UUID from, UUID to, long amount); }
    static final long DAY = 86_400_000L;
    private static final int CAP = 2048, CITY_CAP = 32, HISTORY = 4096;
    private final Map<UUID, Pact> live = new LinkedHashMap<>();
    private final Map<UUID, Pact> estates = new HashMap<>();
    private record Pair(Kind kind, UUID owner, UUID guest) {}
    private final Map<Pair, Pact> privileges = new HashMap<>();
    private final Deque<CompoundTag> events = new ArrayDeque<>();
    private final Payment payment;
    private final Runnable dirty;
    private Tag unreadable;

    public TreatyBook(Payment payment, Runnable dirty) {
        this.payment = payment;
        this.dirty = dirty;
    }

    static final class Pact {
        final UUID id, owner, guest, estate;
        final Kind kind;
        final String ownerName, guestName, estateName;
        final Set<UUID> builders = new LinkedHashSet<>();
        UUID next, endBy, ownerMayor, guestMayor;
        String note;
        Status status;
        int days;
        long fee, revision, expires, updated;

        Pact(UUID id, City owner, City guest, Kind kind, Estate estate) {
            this.id=id;
            this.owner=owner.getId();
            this.guest=guest.getId();
            this.estate=estate == null ? null : estate.id();
            this.kind=kind;
            ownerName=owner.getName();
            guestName=guest.getName();
            estateName=estate == null ? "" : estate.name();
            ownerMayor=owner.getOwner();
            guestMayor=guest.getOwner();
        }
        boolean party(UUID city) { return owner.equals(city) || guest.equals(city); }
        UUID opposite(UUID city) { return owner.equals(city) ? guest : owner; }
        boolean active(long now) { return status==Status.ACTIVE && expires>now; }
        CompoundTag describe() {
            var t=new CompoundTag();
            t.putUUID("Id",id);
            t.putUUID("Owner",owner);
            t.putUUID("Guest",guest);
            t.putString("OwnerName",ownerName);
            t.putString("GuestName",guestName);
            t.putString("EstateName",estateName);
            if (estate!=null) t.putUUID("Estate",estate);
            if (next!=null) t.putUUID("Next",next);
            if (endBy!=null) t.putUUID("EndBy",endBy);
            t.putString("Kind",kind.name());
            t.putString("Status",status.name());
            t.putString("Note",note);
            t.putLong("Revision",revision);
            t.putLong("Expires",expires);
            t.putLong("Updated",updated);
            t.putLong("Fee",fee);
            t.putInt("Days",days);
            return t;
        }
        CompoundTag encode() {
            var t=describe();
            t.putUUID("OwnerMayor",ownerMayor);
            t.putUUID("GuestMayor",guestMayor);
            var ids=new ListTag();
            for (var player:builders) ids.add(NbtUtils.createUUID(player));
            t.put("Builders",ids);
            return t;
        }
        Pact(CompoundTag t) {
            id=t.getUUID("Id");
            owner=t.getUUID("Owner");
            guest=t.getUUID("Guest");
            ownerMayor=t.getUUID("OwnerMayor");
            guestMayor=t.getUUID("GuestMayor");
            estate=t.hasUUID("Estate") ? t.getUUID("Estate") : null;
            next=t.hasUUID("Next") ? t.getUUID("Next") : null;
            endBy=t.hasUUID("EndBy") ? t.getUUID("EndBy") : null;
            ownerName=t.getString("OwnerName");
            guestName=t.getString("GuestName");
            estateName=t.getString("EstateName");
            kind=Kind.valueOf(t.getString("Kind"));
            status=Status.valueOf(t.getString("Status"));
            note=t.getString("Note");
            revision=t.getLong("Revision");
            expires=t.getLong("Expires");
            updated=t.getLong("Updated");
            fee=t.getLong("Fee");
            days=t.getInt("Days");
            for (Tag raw:t.getList("Builders",Tag.TAG_INT_ARRAY)) builders.add(NbtUtils.loadUUID(raw));
            if (owner.equals(guest) || !validTerms(days,fee,note) || revision<1 || expires<=updated
                    || !t.contains("Fee",Tag.TAG_LONG) || !t.contains("Note",Tag.TAG_STRING)
                    || kind.land()!=(estate!=null) || (next!=null && !party(next)) || (endBy!=null && !party(endBy))
                    || (status!=Status.PENDING && status!=Status.ACTIVE) || (status==Status.PENDING)!=(next!=null)
                    || (status==Status.PENDING && endBy!=null) || builders.size()>64
                    || (!builders.isEmpty() && (kind!=Kind.MANAGEMENT || status!=Status.ACTIVE)))
                throw new IllegalArgumentException("Invalid treaty");
        }
    }

    public boolean available() { return unreadable==null; }
    public boolean valid(Kind kind, UUID owner, UUID guest, long now) {
        if (privileges.isEmpty()) return false;
        Pact p=privileges.get(new Pair(kind,owner,guest));
        return p!=null && p.active(now);
    }
    public boolean bound(UUID city) {
        long now=System.currentTimeMillis();
        return !available() || live.values().stream().anyMatch(p -> p.party(city) && p.active(now));
    }
    public boolean reserved(UUID estate) {
        var p=estates.get(estate);
        return !available() || p!=null && p.active(System.currentTimeMillis());
    }
    public boolean permits(CityManager cities, Estate estate, UUID actor, long now) {
        if (actor==null || estate==null || estates.isEmpty()) return false;
        var p=estates.get(estate.id());
        if (p==null || !p.active(now) || !estate.cityId().equals(p.owner)) return false;
        var guest=cities.getCity(p.guest);
        return guest!=null && guest.hasPrimaryMember(actor)
                && (p.kind==Kind.LEASE || actor.equals(guest.getOwner()) || p.builders.contains(actor));
    }

    private boolean conflict(Pact p) {
        return p.estate!=null ? estates.containsKey(p.estate)
                : privileges.containsKey(new Pair(p.kind,p.owner,p.guest));
    }
    private void index(Pact p) {
        if (p.estate!=null) estates.put(p.estate,p);
        else privileges.put(new Pair(p.kind,p.owner,p.guest),p);
        live.put(p.id,p);
    }
    private void finish(Pact p, Status outcome) {
        live.remove(p.id);
        if (p.estate!=null) estates.remove(p.estate,p);
        else privileges.remove(new Pair(p.kind,p.owner,p.guest),p);
        p.status=outcome;
        p.next=null;
        p.endBy=null;
        p.builders.clear();
    }
    private void log(Pact p, long now, String action, City city, String actor) {
        p.updated=now;
        p.revision++;
        var event=p.describe();
        event.putLong("Time",now);
        event.putString("Action",action);
        event.putString("City",city==null ? "" : city.getName());
        event.putString("Actor",actor);
        append(event);
    }

    /** Direct city actions share chronology and visibility with treaties, never their expiry or rights. */
    public void recordRelation(City owner, City guest, boolean trust, boolean granted) {
        if (!available()) return;
        var event=new CompoundTag();
        event.putUUID("Id",UUID.randomUUID());
        event.putUUID("Owner",owner.getId());
        event.putUUID("Guest",guest.getId());
        event.putString("OwnerName",owner.getName());
        event.putString("GuestName",guest.getName());
        event.putString("Actor",owner.getName());
        event.putLong("Time",System.currentTimeMillis());
        event.putString("Kind","RELATION");
        event.putString("Status","RECORDED");
        event.putString("Action",trust ? granted?"TRUST":"UNTRUST" : granted?"OPEN":"CLOSE");
        append(event);
    }

    private void append(CompoundTag event) {
        events.addFirst(event);
        if (events.size()>HISTORY) events.removeLast();
        dirty.run();
    }

    public void memberLeft(UUID city, UUID actor) {
        for (var p:estates.values()) {
            if (p.guest.equals(city) && p.builders.remove(actor))
                log(p,System.currentTimeMillis(),"REVOKE",null,actor.toString());
        }
    }

    public void reconcile(CityManager cities, long now) {
        if (live.isEmpty()) return;
        for (var p:List.copyOf(live.values())) {
            City owner=cities.getCity(p.owner), guest=cities.getCity(p.guest);
            Estate site=p.estate==null ? null : cities.estates().byId(p.estate);
            if (now>=p.expires) {
                finish(p,Status.EXPIRED);
                log(p,now,"EXPIRED",null,"");
            } else if (owner==null || guest==null || p.estate!=null && cities.estates().available()
                    && (site==null || !site.cityId().equals(p.owner))
                    || p.status==Status.PENDING && (!p.ownerMayor.equals(owner.getOwner())
                    || !p.guestMayor.equals(guest.getOwner()))) {
                finish(p,Status.CANCELLED);
                log(p,now,"CANCELLED",null,"");
            } else {
                if (p.endBy!=null && !cities.getCity(p.endBy).getOwner().equals(
                        p.owner.equals(p.endBy) ? p.ownerMayor : p.guestMayor)) {
                    p.endBy=null;
                    log(p,now,"CANCEL_END",null,"");
                }
                if (p.builders.removeIf(id -> !guest.hasPrimaryMember(id)))
                    log(p,now,"REVOKE",guest,"");
            }
        }
    }

    private static boolean validTerms(int days, long fee, String note) {
        return days>=1 && days<=90 && fee>=0 && fee<=1_000_000_000L
                && AllianceBook.validText(note,160,true);
    }
    private boolean full(UUID city) {
        return live.values().stream().filter(p -> p.party(city)).count()>=CITY_CAP;
    }
    public String apply(CityManager cities, UUID actor, City own, Command cmd, String author, long now) {
        if (!available()) return "unavailable";
        if (own==null || cities.getCity(own.getId())!=own || !own.getOwner().equals(actor)
                || !own.hasPrimaryMember(actor)) return "permission";
        reconcile(cities,now);
        UUID city=own.getId();
        if (cmd==null || cmd.action==null || cmd.action==Action.VIEW) return "invalid";
        if ((cmd.action==Action.PROPOSE || cmd.action==Action.COUNTER)
                && !validTerms(cmd.days,cmd.fee,cmd.note)) return "invalid";
        Pact p;
        if (cmd.action==Action.PROPOSE) {
            if (cmd.other==null || cmd.kind==null || cmd.kind.land()!=(cmd.estate!=null)) return "invalid";
            var guest=cities.getCity(cmd.other);
            if (guest==null || city.equals(cmd.other) || actor.equals(guest.getOwner())) return "invalid";
            var site=cmd.estate==null ? null : cities.estates().byId(cmd.estate);
            if (cmd.estate!=null && (site==null || !city.equals(site.cityId()))) return "invalid";
            if (live.size()>=CAP || full(city) || full(cmd.other)) return "limit";
            p=new Pact(UUID.randomUUID(),own,guest,cmd.kind,site);
            if (conflict(p)) return "conflict";
            index(p);
        } else {
            p=cmd.id==null ? null : live.get(cmd.id);
            if (p==null) return "missing";
            if (!p.party(city)) return "permission";
            if (cmd.revision!=p.revision) return "stale";
            if (p.status==Status.PENDING) {
                if (cmd.action==Action.WITHDRAW ? city.equals(p.next) : !city.equals(p.next)) return "permission";
                if (cmd.action!=Action.SIGN && cmd.action!=Action.COUNTER
                        && cmd.action!=Action.DECLINE && cmd.action!=Action.WITHDRAW) return "invalid";
            } else if (cmd.action!=Action.END && cmd.action!=Action.CANCEL_END
                    && cmd.action!=Action.GRANT && cmd.action!=Action.REVOKE) return "invalid";
        }
        switch (cmd.action) {
            case PROPOSE, COUNTER -> {
                p.days=cmd.days;
                p.fee=cmd.fee;
                p.note=cmd.note.strip();
                p.next=p.opposite(city);
                p.status=Status.PENDING;
                p.expires=now+7*DAY;
            }
            case SIGN -> {
                if (p.estate!=null && cities.estates().byId(p.estate)==null) return "unavailable";
                if (p.fee>0 && !payment.pay(p.guest,p.owner,p.fee)) return "insufficient";
                p.next=null;
                p.status=Status.ACTIVE;
                p.expires=now+p.days*DAY;
            }
            case DECLINE -> finish(p,Status.DECLINED);
            case WITHDRAW -> finish(p,Status.WITHDRAWN);
            case END -> {
                if (city.equals(p.endBy)) return "permission";
                if (p.endBy!=null) finish(p,Status.ENDED);
                else {
                    p.endBy=city;
                    p.ownerMayor=cities.getCity(p.owner).getOwner();
                    p.guestMayor=cities.getCity(p.guest).getOwner();
                }
            }
            case CANCEL_END -> {
                if (!city.equals(p.endBy)) return "permission";
                p.endBy=null;
            }
            case GRANT, REVOKE -> {
                if (p.kind!=Kind.MANAGEMENT || !city.equals(p.guest)) return "permission";
                if (cmd.other==null || actor.equals(cmd.other) || !own.hasPrimaryMember(cmd.other)) return "invalid";
                if (cmd.action==Action.GRANT && p.builders.size()>=64) return "limit";
                if (!(cmd.action==Action.GRANT ? p.builders.add(cmd.other) : p.builders.remove(cmd.other))) return "stale";
            }
            default -> { return "invalid"; }
        }
        log(p,now,cmd.action.name(),own,author);
        return "ok";
    }

    Collection<Pact> current() { return Collections.unmodifiableCollection(live.values()); }
    Iterable<CompoundTag> history() { return events; }

    /** Local damage to this optional section must not replace the rest of the economy. */
    public void load(CompoundTag root) {
        if (!root.contains("Diplomacy")) return;
        try {
            var t=root.getCompound("Diplomacy");
            if (t.getInt("Version")!=1 || !(t.get("Live") instanceof ListTag loaded)
                    || !(t.get("History") instanceof ListTag past) || loaded.size()>CAP || past.size()>HISTORY)
                throw new IllegalArgumentException("Invalid diplomacy storage");
            for (Tag row:loaded) {
                var p=new Pact((CompoundTag)row);
                if (conflict(p) || live.containsKey(p.id) || full(p.owner) || full(p.guest))
                    throw new IllegalArgumentException("Duplicate treaty");
                index(p);
            }
            for (Tag raw:past) {
                var event=(CompoundTag)raw;
                if (!event.hasUUID("Id") || !event.hasUUID("Owner") || !event.hasUUID("Guest"))
                    throw new IllegalArgumentException("Malformed treaty history");
                events.addLast(event.copy());
            }
        } catch (RuntimeException corrupt) {
            live.clear();
            events.clear();
            privileges.clear();
            estates.clear();
            unreadable=root.get("Diplomacy").copy();
            com.mojang.logging.LogUtils.getLogger().error("Treaty storage unreadable, preserving original data",corrupt);
        }
    }

    public void save(CompoundTag root) {
        if (unreadable!=null) {
            root.put("Diplomacy",unreadable.copy());
            return;
        }
        var t=new CompoundTag();
        t.putInt("Version",1);
        var loaded=new ListTag();
        var past=new ListTag();
        for (var p:live.values()) loaded.add(p.encode());
        for (var e:events) past.add(e.copy());
        t.put("Live",loaded);
        t.put("History",past);
        root.put("Diplomacy",t);
    }
}
