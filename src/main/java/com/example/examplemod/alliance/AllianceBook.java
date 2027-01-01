package com.example.examplemod.alliance;

import com.example.examplemod.social.ChatReactions;
import com.example.examplemod.alliance.CouncilMinutes.Outcome;
import java.util.*;

/** Server-thread aggregate. Cities and authority are always supplied from the live CityManager. */
public final class AllianceBook {
    private final boolean available;
    private java.util.function.Predicate<UUID> warLock = id -> false;
    public void warLock(java.util.function.Predicate<UUID> lock) { warLock=Objects.requireNonNull(lock); }
    public AllianceBook() { this(true); }
    AllianceBook(boolean available) { this.available = available; }
    public static final int MAX_CITIES=32, MAX_ALLIANCES=256, MAX_PROPOSALS=16, MAX_CHAT=200;
    public static final long EXPIRY=7L*24*60*60*1000;
    public static final long TERM = 30L * 24 * 60 * 60 * 1000;
    // Keep previous wire ordinals stable. The original book and UUIDs now represent founding projects.
    public enum Action {
        VIEW, DIRECTORY, PLAYER, CREATE, INVITE, RENAME, EXCLUDE, YES, NO, ACCEPT, DECLINE, LEAVE, CHAT, REPRESENTATIVE, REACT,
        FOUND, CHARTER, CAPITAL, ELECT, HERALDRY, TRUST, UNTRUST, CONTRIBUTE, PAYOUT, DISSOLVE, ACCESS, REVOKE_ACCESS,
        RESOLUTION, WITHDRAW
    }

    public interface Funds {
        long balance(UUID state);
        default boolean hasWarObligations(UUID state) { return false; }
        boolean transfer(UUID request, UUID state, UUID city, long amount, boolean deposit);
    }
    /** A city still has one owner and one vote. Deputies may exercise that vote on its behalf. */
    public record CityRef(UUID id, String name, UUID owner, Set<UUID> members, Set<UUID> administrators) {
        public CityRef {
            members = Set.copyOf(members);
            administrators = Set.copyOf(administrators);
            if (!administrators.contains(owner) || !members.containsAll(administrators))
                throw new IllegalArgumentException("Invalid city administrators");
        }
        public CityRef(UUID id, String name, UUID owner, Set<UUID> members) {
            this(id, name, owner, members, Set.of(owner));
        }
        public boolean isAdmin(UUID actor) { return actor != null && administrators.contains(actor); }
    }
    public record Command(UUID request,Action action,UUID alliance,UUID target,long revision,String text,String description,int color,int emblem) {}
    public record Message(UUID id, UUID author, UUID city, String name, String text, long time, ChatReactions reactions) {
        public Message(UUID id, UUID author, UUID city, String name, String text, long time) {
            this(id, author, city, name, text, time, ChatReactions.EMPTY);
        }
    }
    public static final class Proposal {
        public final UUID id; public final Action kind; public final UUID target; public final String text;
        public final Set<UUID> electorate; public final Map<UUID,Boolean> votes=new LinkedHashMap<>(); public final long expires;
        public final int color, emblem;
        // Empty for legacy motions and all actions except foundation.
        public String stateName = "";
        // A newly appointed representative cannot inherit a vote, an election or a spending decision.
        final Map<UUID,UUID> owners = new LinkedHashMap<>(), delegates = new LinkedHashMap<>();
        Proposal(UUID id, Action kind, UUID target, String text, Set<UUID> electorate, long expires, int color, int emblem) {
            this.id=id; this.kind=kind; this.target=target; this.text=text;
            this.electorate=new LinkedHashSet<>(electorate); this.expires=expires;
            this.color=color; this.emblem=emblem;
        }
        public int yes(){return (int)votes.values().stream().filter(Boolean::booleanValue).count();}
        public int no(){return votes.size()-yes();}
        // The sponsor's automatic yes is first, including after an ordered NBT round trip.
        UUID sponsor() { return votes.isEmpty() ? null : votes.keySet().iterator().next(); }
        public boolean mayors() { return kind == Action.FOUND || kind == Action.DISSOLVE; }
        public int majority(){return mayors() ? electorate.size() : electorate.size()/2+1;}
    }
    public static final class Alliance {
        public final UUID id; public String name,description; public int color,emblem; public long revision;
        public boolean founded;
        public UUID capital, leader, leaderCity;
        public long termEnds;
        public String charter = "";
        public String projectName = "";
        public final Set<UUID> trusts = new LinkedHashSet<>();
        public final Map<UUID, Set<UUID>> access = new LinkedHashMap<>();
        public final Set<UUID> cities=new LinkedHashSet<>();
        public final Map<UUID,UUID> representatives=new LinkedHashMap<>();
        public final Map<UUID,Long> invitations=new LinkedHashMap<>();
        public final Map<UUID,Proposal> proposals=new LinkedHashMap<>();
        final Deque<CouncilMinutes> history = new ArrayDeque<>();
        public final List<Message> chat=new ArrayList<>();
        Alliance(UUID id,String name,String description,int color,int emblem){this.id=id;this.name=name;this.description=description;this.color=color;this.emblem=emblem;}
    }
    final Map<UUID,Alliance> alliances=new LinkedHashMap<>();
    final LinkedHashSet<UUID> requests=new LinkedHashSet<>();
    public Collection<Alliance> all(){return Collections.unmodifiableCollection(alliances.values());}
    public Alliance get(UUID id){return alliances.get(id);}
    public Alliance city(UUID city){return city==null?null:alliances.values().stream().filter(a->a.cities.contains(city)).findFirst().orElse(null);}
    public UUID representative(Alliance a,CityRef city){UUID r=a.representatives.get(city.id);return r!=null&&city.members.contains(r)?r:city.owner;}
    public boolean council(Alliance a, CityRef city, UUID actor) {
        if (city == null || !a.cities.contains(city.id)) return false;
        UUID seat = representative(a, city);
        return seat.equals(city.owner) ? city.isAdmin(actor) : seat.equals(actor);
    }
    public boolean canVote(Alliance a, CityRef own, UUID actor, Proposal p) {
        return own != null && a.cities.contains(own.id) && p.electorate.contains(own.id)
                && !p.votes.containsKey(own.id) && (p.mayors() ? own.isAdmin(actor) : council(a,own,actor));
    }

    public boolean reconcile(Map<UUID,CityRef> cities,long now){ return reconcile(cities,now,null); }

    public boolean reconcile(Map<UUID,CityRef> cities, long now, Funds funds) {
        boolean changed = false;
        for (var a : List.copyOf(alliances.values())) {
            long before = a.revision;
            for (var id : List.copyOf(a.cities)) {
                if (cities.containsKey(id)) continue;
                // A missing last city with money requires recovery. Never drop its treasury reference.
                if (a.cities.size()==1 && !canDissolve(a, funds)) continue;
                removeCity(a,id,cities,now);
                a.revision++;
            }
            if (a.cities.isEmpty()) { dissolve(a,cities,now); changed=true; continue; }
            if (a.representatives.entrySet().removeIf(e -> !a.cities.contains(e.getKey())
                    || !cities.containsKey(e.getKey()) || !cities.get(e.getKey()).members.contains(e.getValue()))) a.revision++;
            if (a.leader != null && !activeLeader(a,cities,now)) { clearLeader(a); a.revision++; }
            if (a.invitations.entrySet().removeIf(e -> e.getValue()<=now || !cities.containsKey(e.getKey())
                    || city(e.getKey())!=null)) a.revision++;
            if (invalidate(a,cities,now,p -> !current(a,p,cities,now))) a.revision++;
            changed |= a.revision != before;
        }
        return changed;
    }

    public boolean activeLeader(Alliance a, Map<UUID,CityRef> directory, long now) {
        if (a.leader == null || a.termEnds <= now || !a.cities.contains(a.leaderCity)) return false;
        var city = directory.get(a.leaderCity);
        // Election is personal, even if a former mayor stays on as a deputy.
        return city != null && a.leader.equals(representative(a, city));
    }

    private static void clearLeader(Alliance a) {
        a.leader = null;
        a.leaderCity = null;
        a.termEnds = 0;
    }

    private static void archive(Alliance a, CouncilMinutes minutes) {
        a.history.addFirst(minutes);
        while (a.history.size() > CouncilMinutes.LIMIT) a.history.removeLast();
    }

    private boolean invalidate(Alliance a, Map<UUID,CityRef> cities, long now,
                               java.util.function.Predicate<Proposal> affected) {
        return a.proposals.values().removeIf(p -> {
            if (!affected.test(p)) return false;
            boolean expired = p.expires <= now;
            archive(a,CouncilMinutes.capture(this,a,p,cities,expired ? Outcome.EXPIRED : Outcome.CANCELLED,
                    expired ? p.expires : now));
            return true;
        });
    }

    private void removeCity(Alliance a, UUID id, Map<UUID,CityRef> cities, long now) {
        invalidate(a,cities,now,p -> true);
        a.cities.remove(id);
        a.representatives.remove(id);
        a.access.remove(id);
        if (id.equals(a.capital)) a.capital = a.cities.stream().findFirst().orElse(null);
        if (id.equals(a.leaderCity)) clearLeader(a);
    }

    private static boolean canDissolve(Alliance a, Funds funds) {
        return !a.founded || funds != null && funds.balance(a.id)==0 && !funds.hasWarObligations(a.id);
    }

    private static void withdrawTrust(Alliance a, UUID other) {
        a.trusts.remove(other);
        a.access.values().forEach(grants -> grants.remove(other));
        a.access.values().removeIf(Set::isEmpty);
    }

    private void dissolve(Alliance a, Map<UUID,CityRef> cities, long now) {
        a.proposals.clear();
        a.invitations.clear();
        a.trusts.clear();
        a.access.clear();
        for (var other : alliances.values()) {
            boolean touched=invalidate(other,cities,now,p -> targetsState(p.kind) && a.id.equals(p.target));
            if (other.trusts.contains(a.id)) { withdrawTrust(other,a.id); touched=true; }
            if (touched) other.revision++;
        }
        alliances.remove(a.id);
    }

    private static boolean targetsState(Action kind) { return kind==Action.TRUST || kind==Action.UNTRUST; }

    boolean canWithdraw(Alliance a, CityRef own, UUID actor, Proposal p) {
        return own != null && a.cities.contains(own.id) && p.votes.size()==1 && own.id.equals(p.sponsor())
                && (p.mayors() ? own.isAdmin(actor) : council(a,own,actor));
    }

    private boolean current(Alliance a, Proposal p, Map<UUID,CityRef> directory, long now) {
        if (p.expires <= now) return false;
        if (targetsState(p.kind)) {
            var other = get(p.target);
            if (other==null || !other.founded || other==a) return false;
        } else if (p.target!=null && !directory.containsKey(p.target)) return false;
        for (var id : p.electorate) {
            var ref=directory.get(id);
            if (ref==null || !a.cities.contains(id)) return false;
            if (p.owners.containsKey(id) && !p.owners.get(id).equals(ref.owner)) return false;
            if (!p.mayors() && p.delegates.containsKey(id) && !p.delegates.get(id).equals(representative(a,ref))) return false;
        }
        return true;
    }
    public static boolean validText(String text,int max,boolean empty){return text!=null&&(empty||!text.isBlank())&&text.length()<=max&&text.codePoints().noneMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT||c==0xA7);}
    private boolean available(String name,UUID except){return alliances.values().stream().noneMatch(a->!a.id.equals(except)&&a.name.equalsIgnoreCase(name));}
    public String apply(Command c,UUID actor,CityRef own,Map<UUID,CityRef> directory,String author,long now){
        return apply(c, actor, own, directory, author, now, null);
    }
    public String apply(Command c, UUID actor, CityRef own, Map<UUID,CityRef> directory, String author,
                        long now, Funds funds) {
        if (!available) return "unavailable";
        if(requests.contains(c.request))return "duplicate";
        if(own==null || !own.equals(directory.get(own.id)) || !own.members.contains(actor))return "city_required";
        if(switch(c.action){case INVITE,EXCLUDE,YES,NO,WITHDRAW,REPRESENTATIVE,FOUND,CAPITAL,ELECT,TRUST,UNTRUST,
                PAYOUT,ACCESS,REVOKE_ACCESS -> c.target==null;default->false;})return "invalid";
        if(c.action==Action.CREATE){
            String name=c.text.strip();if(!own.isAdmin(actor))return "owner_only";
            if(city(own.id)!=null)return "already_member";
            if(!validText(name,48,false)||!validText(c.description,180,true)||c.color<0||c.color>0xFFFFFF||c.emblem<0||c.emblem>2)return "invalid";
            if(!available(name,null))return "name_taken";if(alliances.size()>=MAX_ALLIANCES)return "full";
            var a=new Alliance(UUID.randomUUID(),name,c.description,c.color,c.emblem);a.cities.add(own.id);a.revision=1;alliances.put(a.id,a);remember(c.request);return "created";
        }
        var a=get(c.alliance);if(a==null)return "missing";
        if(c.action==Action.ACCEPT||c.action==Action.DECLINE){
            if(!own.isAdmin(actor))return "owner_only";
            if(c.action==Action.ACCEPT && warLock.test(a.id))return "war";
            if(!a.invitations.containsKey(own.id)||a.invitations.get(own.id)<=now)return "expired";
            if(c.revision!=a.revision)return "stale";
            if(c.action==Action.ACCEPT){
                if(city(own.id)!=null)return "already_member";
                if(a.cities.size()>=MAX_CITIES)return "full";
                invalidate(a,directory,now,p -> true);
                a.cities.add(own.id);
            }
            a.invitations.remove(own.id);a.revision++;remember(c.request);return "ok";
        }
        if(!a.cities.contains(own.id))return "permission";
        if (c.action == Action.REACT) {
            for (int i = 0; i < a.chat.size(); i++) {
                var m = a.chat.get(i);
                if (!m.id.equals(c.target)) continue;
                var updated = m.reactions.with(actor, c.text);
                if (updated == null) return "invalid";
                a.chat.set(i, new Message(m.id, m.author, m.city, m.name, m.text, m.time, updated));
                remember(c.request);
                return "ok";
            }
            return "stale";
        }
        if(c.action==Action.CHAT){
            if(!validText(c.text,256,false))return "invalid";
            if(a.chat.stream().anyMatch(m->m.id.equals(c.request)))return "duplicate";
            a.chat.add(new Message(c.request,actor,own.id,author,c.text.strip(),now));while(a.chat.size()>MAX_CHAT)a.chat.removeFirst();remember(c.request);return "sent";
        }
        if(c.revision!=a.revision)return "stale";
        if(c.action==Action.LEAVE){
            if(!own.isAdmin(actor))return "owner_only";
            if(warLock.test(a.id))return "war";
            if(a.cities.size()==1 && !canDissolve(a,funds)) return "treasury_not_empty";
            removeCity(a,own.id,directory,now);
            if(a.cities.isEmpty())dissolve(a,directory,now);
            return finish(a,c,"left");
        }
        if(c.action==Action.REPRESENTATIVE){
            if(!own.isAdmin(actor))return "owner_only";if(!own.members.contains(c.target))return "invalid";
            a.representatives.put(own.id,c.target);
            if(own.id.equals(a.leaderCity) && !actorIsLeader(a,c.target,own.id))clearLeader(a);
            invalidate(a,directory,now,p->!current(a,p,directory,now));
            return finish(a,c,"ok");
        }
        if (c.action == Action.CONTRIBUTE || c.action == Action.ACCESS || c.action == Action.REVOKE_ACCESS) {
            if (!a.founded) return "state_only";
            if (!own.isAdmin(actor)) return "owner_only";
            if (c.action == Action.CONTRIBUTE) {
                long amount = money(c.text);
                if (amount==0) return "invalid";
                if (funds==null || !funds.transfer(c.request,a.id,own.id,amount,true)) return "insufficient";
            } else {
                var other=get(c.target);
                if (!a.trusts.contains(c.target) || other==null || !other.founded || other==a) return "not_trusted";
                if (c.action == Action.ACCESS) {
                    if (!a.access.computeIfAbsent(own.id, id->new LinkedHashSet<>()).add(c.target)) return "stale";
                } else {
                    var grants=a.access.get(own.id);
                    if (grants==null || !grants.remove(c.target)) return "stale";
                    if (grants.isEmpty()) a.access.remove(own.id);
                }
            }
            return finish(a,c,"ok");
        }
        if (c.action==Action.WITHDRAW) {
            var p=a.proposals.get(c.target);
            if (p==null || p.expires<=now) return "expired";
            if (!current(a,p,directory,now)) return "stale";
            if (!canWithdraw(a,own,actor,p)) return "permission";
            archive(a,CouncilMinutes.capture(this,a,p,directory,Outcome.WITHDRAWN,now));
            a.proposals.remove(p.id);
            return finish(a,c,"ok");
        }
        if (c.action==Action.YES || c.action==Action.NO) {
            var p=a.proposals.get(c.target);
            if (p==null || p.expires<=now) return "expired";
            if (p.mayors() ? !own.isAdmin(actor) : !council(a,own,actor))
                return p.mayors() ? "owner_only" : "council_only";
            if (!p.electorate.contains(own.id)) return "permission";
            if (p.votes.containsKey(own.id)) return "already_voted";
            if (!current(a,p,directory,now)) return "stale";
            p.votes.put(own.id,c.action==Action.YES);
            String error=resolve(a,p,directory,now,funds);
            if (error!=null) {
                p.votes.remove(own.id);
                return error;
            }
            return finish(a,c,"voted");
        }

        if (c.action==Action.FOUND || c.action==Action.DISSOLVE) {
            if (!own.isAdmin(actor)) return "owner_only";
        } else if (!council(a,own,actor)) return "council_only";
        if (!isMotion(c.action)) return "invalid";
        if (!a.founded && !draftMotion(c.action)) return "state_only";
        if (a.proposals.size()>=MAX_PROPOSALS) return "full";
        if ((c.action==Action.CAPITAL || c.action==Action.HERALDRY) && activeLeader(a,directory,now)
                && !actorIsLeader(a,actor,own.id)) return "leader_only";
        if (c.action==Action.EXCLUDE && own.id.equals(c.target)) return "invalid";
        var electorate=new LinkedHashSet<>(a.cities);
        // Two cities must never be able to sequester each other's contributions by unilateral exclusion.
        if (c.action==Action.EXCLUDE && !a.founded) electorate.remove(c.target);
        UUID target=switch(c.action) {
            case INVITE, EXCLUDE, FOUND, CAPITAL, ELECT, TRUST, UNTRUST, PAYOUT -> c.target;
            default -> null;
        };
        String text = switch(c.action) {
            case RENAME, CHARTER, FOUND, PAYOUT, RESOLUTION -> c.text.strip();
            default -> "";
        };
        if (a.proposals.values().stream().anyMatch(p -> p.kind==Action.RENAME && c.action==Action.FOUND
                || p.kind==Action.FOUND && c.action==Action.RENAME)) return "pending";
        if (a.proposals.values().stream().anyMatch(p -> p.kind==c.action && switch(c.action) {
            case INVITE, EXCLUDE, TRUST, UNTRUST -> p.target.equals(target);
            case RESOLUTION -> own.id.equals(p.sponsor()) || p.text.equalsIgnoreCase(text);
            default -> true;
        })) return "pending";
        var p = new Proposal(UUID.randomUUID(),c.action,target,text,electorate,now+EXPIRY,c.color,c.emblem);
        // FOUND carries the charter in text and the proposed country name in the existing second field.
        if (c.action==Action.FOUND) p.stateName=c.description.isEmpty()?a.name:c.description.strip();
        String error=checkMotion(a,p,directory,funds);
        if (error!=null) return error;
        for (var id : electorate) {
            var ref=directory.get(id);
            if (ref==null) return "stale";
            p.owners.put(id,ref.owner);
            if (!p.mayors()) p.delegates.put(id,representative(a,ref));
        }
        p.votes.put(own.id,true);
        a.proposals.put(p.id,p);
        error=resolve(a,p,directory,now,funds);
        if (error!=null) { a.proposals.remove(p.id); return error; }
        return finish(a,c,"proposed");
    }

    private String finish(Alliance a, Command c, String result) {
        a.revision++;
        remember(c.request);
        return result;
    }

    private static boolean actorIsLeader(Alliance a, UUID actor, UUID cityId) {
        return actor.equals(a.leader) && cityId.equals(a.leaderCity);
    }

    static boolean draftMotion(Action action) {
        return action==Action.FOUND || action==Action.INVITE || action==Action.EXCLUDE || action==Action.RENAME;
    }

    static boolean isMotion(Action action) {
        return draftMotion(action) || switch(action) {
            case CHARTER, CAPITAL, ELECT, HERALDRY, TRUST, UNTRUST, PAYOUT, DISSOLVE, RESOLUTION -> true;
            default -> false;
        };
    }

    static long money(String text) {
        if (text==null || !text.matches("[1-9][0-9]{0,9}")) return 0;
        long amount=Long.parseLong(text);
        return amount<=1_000_000_000L ? amount : 0;
    }

    private String checkMotion(Alliance a, Proposal p, Map<UUID,CityRef> directory, Funds funds) {
        if ((p.kind==Action.DISSOLVE || p.kind==Action.EXCLUDE) && warLock.test(a.id)) return "war";
        switch (p.kind) {
            case INVITE -> {
                if (!directory.containsKey(p.target) || city(p.target)!=null || a.invitations.containsKey(p.target)) return "invalid";
                if (a.invitations.size()>=MAX_CITIES || a.cities.size()>=MAX_CITIES || incoming(p.target)>=32) return "full";
            }
            case EXCLUDE, CAPITAL, ELECT -> {
                if (!a.cities.contains(p.target) || !directory.containsKey(p.target)) return "invalid";
                if (p.kind==Action.CAPITAL && p.target.equals(a.capital)) return "invalid";
            }
            case RENAME -> {
                if (!validText(p.text,48,false) || a.name.equals(p.text)) return "invalid";
                if (!available(p.text,a.id)) return "name_taken";
            }
            case FOUND -> {
                if (a.founded) return "already_founded";
                if (a.cities.size()<2) return "need_cities";
                if (!a.cities.contains(p.target) || !validText(p.text,256,false)) return "invalid";
                if (!validText(p.stateName,48,false)) return "invalid";
                if (!available(p.stateName,a.id)) return "name_taken";
            }
            case CHARTER, RESOLUTION -> { if (!validText(p.text,256,false)) return "invalid"; }
            case HERALDRY -> { if (p.color<0 || p.color>0xFFFFFF || p.emblem<0 || p.emblem>2) return "invalid"; }
            case TRUST, UNTRUST -> {
                var other=get(p.target);
                if (other==null || other==a || !other.founded) return "invalid";
                if ((p.kind==Action.TRUST)==a.trusts.contains(p.target)) return "stale";
            }
            case PAYOUT -> {
                long amount=money(p.text);
                if (!a.cities.contains(p.target) || !directory.containsKey(p.target) || amount==0) return "invalid";
                if (funds==null || funds.balance(a.id)<amount) return "insufficient";
            }
            case DISSOLVE -> { if (!canDissolve(a,funds)) return "treasury_not_empty"; }
            default -> { return "invalid"; }
        }
        return null;
    }

    /** A failed transfer leaves even the deciding vote uncommitted. */
    private String resolve(Alliance a, Proposal p, Map<UUID,CityRef> directory, long now, Funds funds) {
        if (p.yes()>=p.majority()) {
            String error=checkMotion(a,p,directory,funds);
            if (error!=null) return error;
            // Snapshot before renames and membership changes. Publish only after successful execution.
            var minutes=CouncilMinutes.capture(this,a,p,directory,Outcome.PASSED,now);
            switch (p.kind) {
                case INVITE -> a.invitations.put(p.target,now+EXPIRY);
                case RENAME -> a.name=p.text;
                case EXCLUDE -> {
                    a.proposals.remove(p.id);
                    removeCity(a,p.target,directory,now);
                }
                case FOUND -> {
                    a.proposals.remove(p.id);
                    invalidate(a,directory,now,other -> true);
                    a.projectName=a.name;
                    a.name=p.stateName;
                    a.founded=true;
                    a.capital=p.target;
                    a.charter=p.text;
                    a.invitations.clear();
                }
                case RESOLUTION -> { /* The recorded vote is the agreement. No executable effects. */ }
                case CHARTER -> a.charter=p.text;
                case CAPITAL -> a.capital=p.target;
                case ELECT -> {
                    a.leaderCity=p.target;
                    a.leader=representative(a,directory.get(p.target));
                    a.termEnds=now+TERM;
                }
                case HERALDRY -> { a.color=p.color; a.emblem=p.emblem; }
                case TRUST -> a.trusts.add(p.target);
                case UNTRUST -> withdrawTrust(a,p.target);
                case PAYOUT -> {
                    if (!funds.transfer(p.id,a.id,p.target,money(p.text),false)) return "insufficient";
                }
                case DISSOLVE -> dissolve(a,directory,now);
                default -> throw new IllegalStateException("Unsupported motion");
            }
            a.proposals.remove(p.id);
            archive(a,minutes);
        } else if (p.no()>p.electorate.size()-p.majority()) {
            archive(a,CouncilMinutes.capture(this,a,p,directory,Outcome.REJECTED,now));
            a.proposals.remove(p.id);
        }
        return null;
    }
    private void remember(UUID id){requests.add(id);while(requests.size()>4096)requests.remove(requests.iterator().next());}
    private long incoming(UUID city){return alliances.values().stream().filter(a->a.invitations.containsKey(city)).count();}
}
