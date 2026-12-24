package com.example.examplemod.city;

import com.example.examplemod.city.WarCampaign.Soldier;
import java.util.*;
import net.minecraft.nbt.*;

/** Public, non-tactical record. Only completed wars can contribute to a service record. */
public final class WarChronicle {
    public enum Medal {
        ASSAULT(1), DEFENDER(2), LIBERATOR(4), ARTILLERY(8), WILL(16), ENGINEER(32), SUPPLY(64), VETERAN(128);
        public final int bit;
        Medal(int bit){this.bit=bit;}
        public String key(){return name().toLowerCase(Locale.ROOT);}
    }
    public record Member(UUID player,UUID side,String name,int marks) {}
    public record Entry(long time,String kind,UUID state) {}
    public record Issue(UUID war,UUID a,UUID b,String first,String second,long end,int captures,int repelled,
                        int transferred,UUID from,List<Entry> events,List<Member> roll) {
        public boolean involves(UUID state){return a.equals(state)||b.equals(state);}
        public String name(UUID id){return a.equals(id)?first:second;}
        public long stamp(){return events.getLast().time();}
    }
    public record Award(Medal medal,UUID war,long date,String state,String rival) {}
    public record Page(int index,int total,Issue issue,boolean report,UUID player,String name,
                       int tours,List<Award> awards) {}

    private final Map<UUID,Issue> editions=new LinkedHashMap<>();
    private final Map<UUID,Record> records=new HashMap<>();
    private final Map<UUID,List<Member>> decorated=new HashMap<>();
    private List<Issue> byDate=List.of();
    private boolean outdated;
    private static final class Record {
        final Map<Medal,Award> medals=new EnumMap<>(Medal.class);
        int tours;
        String name="";
    }
    // A kill alone, a death, a brief visit and a refused challenge never count as a tour.
    static Member contribution(Soldier s,int support) {
        int bits=support & (Medal.ENGINEER.bit|Medal.SUPPLY.bit);
        if(s.captures()>0)bits|=Medal.ASSAULT.bit;
        if(s.stops()>=2)bits|=Medal.DEFENDER.bit;
        if(s.returns()>0)bits|=Medal.LIBERATOR.bit;
        if(s.artillery()>0)bits|=Medal.ARTILLERY.bit;
        if(s.defence()>=300_000)bits|=Medal.WILL.bit;
        if(bits==0 && s.stops()==0 && s.attack()+s.defence()<60_000)return null;
        return new Member(s.player(),s.side(),s.name(),bits);
    }
    boolean contains(UUID id){return editions.containsKey(id);}
    boolean empty(){return editions.isEmpty() && damaged.isEmpty();}
    void publish(Issue issue) {
        if(issue==null || issue.end()<=0 || issue.events().stream().noneMatch(e->WarEpilogue.decision(e.kind())))return;
        if(!issue.equals(editions.put(issue.war(),issue)))outdated=true;
    }
    // Rebuild once after an import or settlement. The third campaign depends on completion
    // order, never on a later transfer date, NBT order, player names or repeated requests.
    private void index() {
        if(!outdated)return;
        records.clear();decorated.clear();
        var ordered=editions.values().stream().sorted(Comparator.comparingLong(Issue::end)
                .thenComparing(Issue::war)).toList();
        for(var issue:ordered) {
            var winners=new ArrayList<Member>();
            for(var m:issue.roll()) {
                var profile=records.computeIfAbsent(m.player(),unused->new Record());
                if(!m.name().isBlank())profile.name=m.name();
                profile.tours++;
                int bits=m.marks() | (profile.tours==3?Medal.VETERAN.bit:0);
                int granted=0;
                for(var medal:Medal.values())if((bits&medal.bit)!=0 && !profile.medals.containsKey(medal)){
                    profile.medals.put(medal,new Award(medal,issue.war(),issue.end(),issue.name(m.side()),
                            issue.a().equals(m.side())?issue.second():issue.first()));
                    granted|=medal.bit;
                }
                if(granted!=0)winners.add(new Member(m.player(),m.side(),m.name(),granted));
            }
            decorated.put(issue.war(),List.copyOf(winners));
        }
        byDate=ordered.stream().sorted(Comparator.comparingLong(Issue::stamp).reversed()).toList();
        outdated=false;
    }
    int earned(UUID war,UUID player) {
        index();
        for(var m:decorated.getOrDefault(war,List.of()))if(m.player().equals(player))return m.marks();
        return 0;
    }
    Page browse(UUID player,UUID filter,UUID focus,int page,List<Issue> live,Set<UUID> reports) {
        index();
        var entries=new ArrayList<Issue>();
        for(var e:live)if(filter==null||e.involves(filter))entries.add(e);
        for(var e:byDate)if(filter==null||e.involves(filter))entries.add(e);
        if(!live.isEmpty())entries.sort(Comparator.comparingLong(Issue::stamp).reversed());
        int pos=Math.clamp(page,0,Math.max(0,entries.size()-1));
        if(focus!=null)for(int i=0;i<entries.size();i++)if(focus.equals(entries.get(i).war())){pos=i;break;}
        Issue shown=null;
        if(!entries.isEmpty()){
            var e=entries.get(pos);
            shown=new Issue(e.war(),e.a(),e.b(),e.first(),e.second(),e.end(),e.captures(),e.repelled(),
                    e.transferred(),e.from(),e.events(),decorated.getOrDefault(e.war(),List.of()));
        }
        var p=records.get(player);
        return new Page(pos,entries.size(),shown,shown!=null && reports.contains(shown.war()),player,
                p==null?"":p.name,p==null?0:p.tours,p==null?List.of():List.copyOf(p.medals.values()));
    }
    static CompoundTag write(Issue i) {
        var t=new CompoundTag();
        t.putUUID("War",i.war());t.putUUID("A",i.a());t.putUUID("B",i.b());
        t.putString("First",i.first());t.putString("Second",i.second());t.putLong("End",i.end());
        t.putInt("Taken",i.captures());t.putInt("Held",i.repelled());t.putInt("Plots",i.transferred());
        if(i.from()!=null)t.putUUID("From",i.from());
        var events=new ListTag();
        for(var e:i.events()){
            var row=new CompoundTag();row.putLong("When",e.time());row.putString("Kind",e.kind());
            if(e.state()!=null)row.putUUID("State",e.state());
            events.add(row);
        }
        t.put("News",events);
        var roll=new ListTag();
        for(var m:i.roll()) {
            var row=new CompoundTag();row.putUUID("Player",m.player());row.putUUID("Side",m.side());
            row.putString("Name",m.name());row.putInt("Marks",m.marks());roll.add(row);
        }
        t.put("Roll",roll);
        return t;
    }
    static Issue read(CompoundTag t) {
        if(!t.hasUUID("War") || !t.hasUUID("A") || !t.hasUUID("B"))
            throw new IllegalArgumentException("Incomplete chronicle entry");
        var events=new ArrayList<Entry>();
        UUID a=t.getUUID("A"),b=t.getUUID("B");
        for(var tag:t.getList("News",Tag.TAG_COMPOUND)){
            var r=(CompoundTag)tag;
            events.add(new Entry(r.getLong("When"),r.getString("Kind"),r.hasUUID("State")?r.getUUID("State"):null));
        }
        if(a.equals(b)||events.isEmpty()||events.size()>6)throw new IllegalArgumentException("Invalid chronicle");
        var roll=new ArrayList<Member>();
        var seen=new HashSet<UUID>();
        for(var tag:t.getList("Roll",Tag.TAG_COMPOUND)) {
            var r=(CompoundTag)tag;
            UUID id=r.getUUID("Player"),side=r.getUUID("Side");
            if((a.equals(side)||b.equals(side)) && seen.add(id))
                roll.add(new Member(id,side,r.getString("Name"),r.getInt("Marks")&255));
        }
        return new Issue(t.getUUID("War"),a,b,t.getString("First"),t.getString("Second"),t.getLong("End"),
                t.getInt("Taken"),t.getInt("Held"),t.getInt("Plots"),t.hasUUID("From")?t.getUUID("From"):null,
                List.copyOf(events),List.copyOf(roll));
    }
    private final ListTag damaged=new ListTag();
    void save(CompoundTag data) {
        var all=damaged.copy();
        for(var issue:editions.values())all.add(write(issue));
        if(!all.isEmpty())data.put("WarChronicle",all);
    }
    void restore(CompoundTag data) {
        for(var raw:data.getList("WarChronicle",Tag.TAG_COMPOUND)){
            try {
                var issue=read((CompoundTag)raw);
                if(issue.roll().stream().anyMatch(m->(m.marks()&Medal.VETERAN.bit)!=0))
                    throw new IllegalArgumentException("Veteran must be recomputed");
                publish(issue);
            } catch(RuntimeException invalid) {
                damaged.add(raw.copy());
                com.mojang.logging.LogUtils.getLogger().warn("Preserving damaged chronicle entry",invalid);
            }
        }
    }
}
