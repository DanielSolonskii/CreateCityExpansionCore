package com.example.examplemod.city;

import com.example.examplemod.auth.PlayerDisplayNames;
import com.example.examplemod.city.WarView.Log;
import java.util.*;
import java.util.function.Function;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

/** Campaign journal lives with the match. The tactical overlay only receives the last few signals. */
public final class WarCampaign {
    public static final int PAGE=48;
    public record Soldier(UUID player,UUID side,String name,long attack,long defence,int captures,int returns,
                          int stops,int saves,int assists,int kills,int losses,int artillery) {}
    public record Day(long date,UUID state,int captures,int repelled) {}
    public record Page(long start,long end,int captures,int returned,int repelled,int pages,int index,
                       List<Log> events,List<Soldier> soldiers,List<Day> days,List<Log> moments) {
        public Page(long start,long end,int captures,int returned,int repelled,int pages,int index,
                    List<Log> events,List<Soldier> soldiers,List<Day> days) {
            this(start,end,captures,returned,repelled,pages,index,events,soldiers,days,
                    end>0?WarEpilogue.moments(events.reversed()):List.of());
        }
        public Page(long start,long end,int captures,int returned,int repelled,int pages,int index,
                    List<Log> events,List<Soldier> soldiers) {
            this(start,end,captures,returned,repelled,pages,index,events,soldiers,totals(events,events));
        }
    }

    // All players share one cutoff for a campaign day, even across daylight saving changes.
    public static final java.time.ZoneId TIME_ZONE=java.time.ZoneId.of("Europe/Minsk");
    public static long day(long time) {
        return java.time.Instant.ofEpochMilli(time).atZone(TIME_ZONE).toLocalDate().toEpochDay();
    }
    private static List<Day> totals(List<Log> journal,List<Log> page) {
        if (page.isEmpty()) return List.of();
        long start=day(page.getLast().time()), end=day(page.getFirst().time());
        var counts=new LinkedHashMap<Long,Map<UUID,int[]>>();
        for (int i=journal.size()-1;i>=0;i--) {
            var event=journal.get(i);
            long date=day(event.time());
            if (date<start || date>end || event.state()==null) continue;
            boolean stop=event.kind().equals("REPEL");
            if (!stop && !event.kind().equals("CAPTURE") && !event.kind().equals("LIBERATE")) continue;
            counts.computeIfAbsent(date,d->new LinkedHashMap<>())
                    .computeIfAbsent(event.state(),s->new int[2])[stop?1:0]++;
        }
        var result=new ArrayList<Day>();
        counts.forEach((date,stats)->stats.forEach((side,values)->result.add(new Day(date,side,values[0],values[1]))));
        return result;
    }

    private static final long MIN_CREDIT=15_000, COOLDOWN=300_000;
    private static final class Fighter {
        final UUID id,side;
        String displayName="";
        long attack,defence,credit,last,stopAt,deathAt;
        CityPlot position;
        boolean attacking;
        int captures,returns,stops,saves,assists,kills,losses,artillery;
        final Map<UUID,Long> killsByVictim=new HashMap<>();
        Fighter(UUID id,UUID side){this.id=id;this.side=side;}
        boolean nearby(CityPlot plot,long now) {
            return plot.equals(position) && last<=now && now-last<=6000;
        }
        Soldier summary(String name) {
            return new Soldier(id,side,name.isBlank()?displayName:name,attack,defence,captures,returns,stops,saves,assists,kills,losses,artillery);
        }
    }
    private final Map<UUID,Fighter> players=new LinkedHashMap<>();
    private final Map<UUID,Integer> support=new HashMap<>();
    private final Map<UUID,Set<net.minecraft.core.BlockPos>> works=new HashMap<>();

    private boolean serving(UUID player,UUID side,CityPlot point,long now) {
        var f=players.get(player);
        return f!=null && f.side.equals(side) && f.credit>=MIN_CREDIT && f.nearby(point,now)
                && now-f.last<=1000 && ended==0;
    }
    boolean supplied(UUID sender,UUID receiver,UUID side,CityPlot point,long now) {
        int bit=WarChronicle.Medal.SUPPLY.bit;
        if(sender.equals(receiver) || !serving(sender,side,point,now) || !serving(receiver,side,point,now)
                || (support.getOrDefault(sender,0)&bit)!=0)return false;
        support.merge(sender,bit,(a,b)->a|b);
        return true;
    }
    boolean fortified(UUID builder,UUID side,CityPlot point,long now,net.minecraft.core.BlockPos placed,
                      java.util.function.Predicate<net.minecraft.core.BlockPos> intact) {
        int bit=WarChronicle.Medal.ENGINEER.bit;
        if(!serving(builder,side,point,now) || (support.getOrDefault(builder,0)&bit)!=0
                || !CityPlot.at(point.dimension(),placed).equals(point))return false;
        var line=works.computeIfAbsent(builder,id->new LinkedHashSet<>());
        line.removeIf(p->!intact.test(p));
        if(!intact.test(placed))return false;
        line.add(placed.immutable());
        if(line.size()>24)line.remove(line.iterator().next());
        var connected=new HashSet<net.minecraft.core.BlockPos>();
        var queue=new ArrayDeque<net.minecraft.core.BlockPos>();
        queue.add(placed);
        while(!queue.isEmpty()){
            var pos=queue.remove();
            if(!line.contains(pos) || !connected.add(pos))continue;
            for(var dir:net.minecraft.core.Direction.Plane.HORIZONTAL)queue.add(pos.relative(dir));
        }
        if(connected.size()<4)return false;
        support.merge(builder,bit,(a,b)->a|b);
        works.remove(builder);
        return true;
    }
    WarChronicle.Issue edition(UUID war,UUID a,UUID b,String first,String second,int plots,UUID from) {
        if(journal.isEmpty())return null;
        var events=new ArrayList<WarChronicle.Entry>();
        var start=journal.getFirst();
        if(start.kind().equals("DECLARE"))events.add(new WarChronicle.Entry(start.time(),"DECLARE",a));
        for(var e:WarEpilogue.moments(journal))events.add(new WarChronicle.Entry(e.time(),e.kind(),e.state()));
        if(events.isEmpty() || ended>0 && events.stream().noneMatch(e->WarEpilogue.decision(e.kind())))return null;
        var roll=new ArrayList<WarChronicle.Member>();
        if(ended>0)for(var f:players.values()){
            if(!a.equals(f.side) && !b.equals(f.side))continue;
            var member=WarChronicle.contribution(f.summary(""),support.getOrDefault(f.id,0));
            if(member!=null)roll.add(member);
        }
        return new WarChronicle.Issue(war,a,b,first,second,ended,captures,repelled,
                plots,from,List.copyOf(events),List.copyOf(roll));
    }
    private record PositionCredit(UUID side,CityPlot plot) {}
    private final Map<PositionCredit,Long> lastCapture=new HashMap<>();
    private final List<Log> journal=new ArrayList<>();
    private long started,ended;
    private int captures,returned,repelled;

    void remember(UUID id,String name) {
        var fighter=players.get(id);
        if(fighter!=null && name!=null && !name.isBlank()) fighter.displayName=name;
    }

    /** Samples from the server's eligible roster only. No credit for time offline or missed ticks. */
    void sample(UUID player,UUID state,CityPlot target,boolean attacking,long now) {
        var f=players.computeIfAbsent(player,k->new Fighter(k,state));
        if (!f.side.equals(state)) return;
        long elapsed=now-f.last;
        if (target.equals(f.position) && f.attacking==attacking && elapsed>0 && elapsed<=1000) {
            f.credit+=elapsed;
            if (attacking) f.attack+=elapsed; else f.defence+=elapsed;
        } else if (elapsed!=0) f.credit=0;
        f.last=now; f.position=target; f.attacking=attacking;
    }

    boolean casualty(UUID player,UUID state,UUID enemy,UUID attackingSide,boolean artillery,CityPlot plot,long now) {
        Fighter f=players.get(player);
        if (f==null || !state.equals(f.side) || !f.nearby(plot,now) || now-f.deathAt<5000) return false;
        f.losses++;
        f.deathAt=now;
        f.credit=0;
        f.position=null;
        if (enemy!=null && !player.equals(enemy)) {
            var k=players.computeIfAbsent(enemy,id->new Fighter(id,attackingSide));
            if (attackingSide.equals(k.side) && now-k.killsByVictim.getOrDefault(player,-COOLDOWN)>=COOLDOWN) {
                k.killsByVictim.put(player,now);
                k.kills++;
                if (artillery) k.artillery++;
            }
        }
        return true;
    }

    void event(Log item,long held,boolean home) {
        long now=item.time();
        var kind=item.kind();
        if (started==0 || kind.equals("ACCEPT")) started=now;
        if (Set.of("TRIUMPH","VICTORY","SUPREMACY","BLOCKADE","PEACE","END_ABSENCE","CANCELLED","EXPIRED","WITHDRAW","DECLINE").contains(kind))
            ended=now;
        if (kind.equals("CLEAR") || kind.equals("CONTEST") || kind.equals("READY")) return;
        boolean capture=kind.equals("CAPTURE");
        boolean reset=kind.equals("RESET");
        if(capture || reset || kind.equals("TARGET"))works.clear();
        if (capture || reset) {
            var plot=item.plot();
            // Keep the entire front history. Trading a position back and forth shouldn't
            // award the same side another round of personal credits within ten minutes.
            boolean fresh=true;
            if (capture) {
                var previous=lastCapture.put(new PositionCredit(item.state(),plot),now);
                fresh=previous==null || now-previous>=600_000L;
            }
            int participants=0;
            for (var f:players.values()) if (f.nearby(plot,now) && f.attacking==capture
                    && (f.credit>=MIN_CREDIT || !capture && held>=165_000)) participants++;
            if (capture) {
                captures++;
                if (home) { returned++; item=new Log(now,"LIBERATE",item.state(),plot); }
            } else if (participants>0) {
                repelled++;
                item=new Log(now,"REPEL",players.values().stream().filter(f->!f.attacking && f.nearby(plot,now))
                        .map(f->f.side).findFirst().orElse(null),plot);
            }
            for (var f:players.values()) {
                if (f.nearby(plot,now) && f.attacking==capture) {
                    if (capture && fresh && f.credit>=MIN_CREDIT) {
                        f.captures++;
                        if (home) f.returns++;
                        if (participants>1) f.assists++;
                    } else if (!capture && (f.credit>=MIN_CREDIT || held>=165_000)
                            && (f.stopAt==0 || now-f.stopAt>=COOLDOWN)) {
                        f.stops++; f.stopAt=now;
                        if (held>=165_000) f.saves++;
                        if (participants>1) f.assists++;
                    }
                }
                f.credit=0; f.position=null;
            }
        }
        // Repeated failed starts are folded into one attempt per minute and never displace a capture.
        if (kind.equals("TARGET") || reset && item.kind().equals("RESET")) {
            int n=journal.size();
            if (n>0) {
                var old=journal.get(n-1);
                if (Objects.equals(old.plot(),item.plot()) && now-old.time()<60_000
                        && (old.kind().equals("TARGET") || old.kind().equals("RESET"))) {
                    journal.set(n-1,item);
                    return;
                }
            }
        }
        journal.add(item);
    }
    int[] changes(UUID side,long since) {
        int[] counts=new int[2];
        for (int i=journal.size()-1;i>=0;i--) {
            var event=journal.get(i);
            if (event.time()<=since) break;
            if (event.kind().equals("CAPTURE") || event.kind().equals("LIBERATE"))
                counts[side.equals(event.state())?0:1]++;
        }
        return counts;
    }
    Page page(int asked,Function<UUID,String> names) {
        int pages=Math.max(1,Math.ceilDiv(journal.size(),PAGE));
        int index=Math.clamp(asked,0,pages-1);
        int high=journal.size()-index*PAGE;
        var entries=List.copyOf(journal.subList(Math.max(0,high-PAGE),high).reversed());
        var scores=players.values().stream().filter(f->f.attack+f.defence>=1000 || f.kills+f.losses+f.saves>0)
                .sorted(Comparator.comparingLong((Fighter f)->f.attack+f.defence).reversed())
                .limit(256).map(f->f.summary(PlayerDisplayNames.placeholder(f.id,f.displayName)
                        ? names.apply(f.id) : f.displayName)).toList();
        return new Page(started,ended,captures,returned,repelled,pages,index,entries,scores,totals(journal,entries),
                ended==0?List.of():WarEpilogue.moments(journal));
    }

    private static void putLog(CompoundTag t,List<Log> entries) {
        var rows=new ListTag();
        for (var e:entries) {
            var tag=new CompoundTag();
            tag.putLong("Time",e.time());tag.putString("Kind",e.kind());
            if (e.state()!=null) tag.putUUID("Side",e.state());
            if (e.plot()!=null) {
                tag.putString("Dim",e.plot().dimension().toString());
                tag.putLong("Pos",e.plot().packedXZ());
            }
            rows.add(tag);
        }
        t.put("Journal",rows);
    }
    private static List<Log> getLog(CompoundTag t) {
        var result=new ArrayList<Log>();
        for (var elem:t.getList("Journal",Tag.TAG_COMPOUND)) {
            var r=(CompoundTag)elem;
            result.add(new Log(r.getLong("Time"),r.getString("Kind"),r.hasUUID("Side")?r.getUUID("Side"):null,
                    r.contains("Pos")?WarCodec.unpack(ResourceLocation.parse(r.getString("Dim")),r.getLong("Pos")):null));
        }
        return result;
    }
    private static CompoundTag soldier(Soldier s) {
        var r=new CompoundTag();
        r.putUUID("Player",s.player);r.putUUID("Side",s.side);r.putString("Name",s.name);
        r.putLong("Attack",s.attack);r.putLong("Defence",s.defence);
        r.putInt("Captures",s.captures);r.putInt("Returns",s.returns);r.putInt("Stops",s.stops);
        r.putInt("Saves",s.saves);r.putInt("Assists",s.assists);
        r.putInt("Kills",s.kills);r.putInt("Losses",s.losses);r.putInt("Artillery",s.artillery);
        return r;
    }
    private static Fighter fighter(CompoundTag r) {
        var f=new Fighter(r.getUUID("Player"),r.getUUID("Side"));
        f.displayName=r.getString("Name");
        f.attack=r.getLong("Attack"); f.defence=r.getLong("Defence");
        f.captures=r.getInt("Captures");f.returns=r.getInt("Returns");f.stops=r.getInt("Stops");
        f.saves=r.getInt("Saves");f.assists=r.getInt("Assists");
        f.kills=r.getInt("Kills");f.losses=r.getInt("Losses");f.artillery=r.getInt("Artillery");
        return f;
    }
    public static CompoundTag write(Page page) {
        var out=new CompoundTag();
        out.putLong("Start",page.start);out.putLong("End",page.end);out.putInt("Captured",page.captures);
        out.putInt("Retaken",page.returned);out.putInt("Repelled",page.repelled);
        out.putInt("Pages",page.pages);out.putInt("Index",page.index);
        putLog(out,page.events);
        if(!page.moments.isEmpty()) {
            var highlights=new CompoundTag();
            putLog(highlights,page.moments);
            out.put("Highlights",highlights);
        }
        var members=new ListTag();
        for (var s:page.soldiers) members.add(soldier(s));
        out.put("Members",members);
        var daily=new ListTag();
        for (var d:page.days) {
            var row=new CompoundTag();
            row.putLong("Date",d.date);row.putUUID("State",d.state);
            row.putInt("Wins",d.captures);row.putInt("Stops",d.repelled);
            daily.add(row);
        }
        out.put("Days",daily);
        return out;
    }
    public static Page read(CompoundTag t) {
        var soldiers=new ArrayList<Soldier>();
        for (var entry:t.getList("Members",Tag.TAG_COMPOUND)) {
            var r=(CompoundTag)entry;
            soldiers.add(fighter(r).summary(r.getString("Name")));
        }
        var daily=new ArrayList<Day>();
        for (var entry:t.getList("Days",Tag.TAG_COMPOUND)) {
            var r=(CompoundTag)entry;
            daily.add(new Day(r.getLong("Date"),r.getUUID("State"),r.getInt("Wins"),r.getInt("Stops")));
        }
        var events=getLog(t);
        var highlights=t.contains("Highlights")?List.copyOf(getLog(t.getCompound("Highlights"))):
                t.getLong("End")>0?WarEpilogue.moments(events.reversed()):List.<Log>of();
        return new Page(t.getLong("Start"),t.getLong("End"),t.getInt("Captured"),t.getInt("Retaken"),
                t.getInt("Repelled"),t.getInt("Pages"),t.getInt("Index"),events,soldiers,daily,highlights);
    }
    CompoundTag save() {
        var result=write(new Page(started,ended,captures,returned,repelled,1,0,journal,List.of(),List.of(),List.of()));
        var rows=new ListTag();
        for (var f:players.values()) {
            var row=soldier(f.summary(""));
            if(support.containsKey(f.id))row.putInt("Service",support.get(f.id));
            row.putLong("StopAt",f.stopAt);row.putLong("DeathAt",f.deathAt);
            var pairs=new ListTag();
            f.killsByVictim.forEach((id,time)->{
                var pair=new CompoundTag();pair.putUUID("Victim",id);pair.putLong("Last",time);pairs.add(pair);
            });
            row.put("Pairs",pairs);
            rows.add(row);
        }
        result.put("Members",rows);
        return result;
    }
    void load(CompoundTag t,Collection<Log> legacy) {
        if (!t.contains("Journal")) {
            for (var l:List.copyOf(legacy).reversed()) event(l,0,false);
            return;
        }
        started=t.getLong("Start"); ended=t.getLong("End"); captures=t.getInt("Captured");
        returned=t.getInt("Retaken"); repelled=t.getInt("Repelled");
        journal.addAll(getLog(t));
        for (var item:journal) if (item.kind().equals("CAPTURE") || item.kind().equals("LIBERATE"))
            lastCapture.put(new PositionCredit(item.state(),item.plot()),item.time());
        for (var tag:t.getList("Members",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)tag;
            var f=fighter(row);
            int bits=row.getInt("Service") & (WarChronicle.Medal.ENGINEER.bit|WarChronicle.Medal.SUPPLY.bit);
            if(bits!=0)support.put(f.id,bits);
            f.stopAt=row.getLong("StopAt"); f.deathAt=row.getLong("DeathAt");
            for (var elem:row.getList("Pairs",Tag.TAG_COMPOUND)) {
                var pair=(CompoundTag)elem;
                f.killsByVictim.put(pair.getUUID("Victim"),pair.getLong("Last"));
            }
            players.put(f.id,f);
        }
    }
}
