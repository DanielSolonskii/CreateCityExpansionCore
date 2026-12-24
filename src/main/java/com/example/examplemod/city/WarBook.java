package com.example.examplemod.city;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.alliance.AllianceService;
import com.example.examplemod.city.WarView.*;
import com.example.examplemod.city.WarSettlement.Command;
import com.example.examplemod.city.WarSettlement.Terms;
import com.example.examplemod.economy.StateTreasuries;
import com.example.examplemod.network.WarSignal;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import static com.example.examplemod.city.WarView.Phase.*;

/** Server-thread state machine. Political ownership and battle state share a single save. */
final class WarBook {
    static final long OFFER_MS=86_400_000, PREPARE_MS=120_000, HOLD_MS=180_000;
    private static final int HISTORY=16, LOG_SIZE=24;
    private static final Comparator<CityPlot> ORDER=Comparator.comparing(CityPlot::dimension)
            .thenComparing(Comparator.naturalOrder());
    private final StateLand land;
    private WarDiplomacy diplomacy=new WarDiplomacy();
    private final Map<UUID, Match> active=new LinkedHashMap<>();
    private final Map<UUID, Match> byState=new HashMap<>();
    private final Deque<Match> history=new ArrayDeque<>();
    private final Map<UUID,Match> pending=new LinkedHashMap<>();
    private long nextSettlement=Long.MAX_VALUE;
    private final Set<UUID> reserved=new HashSet<>();
    private final Map<CityPlot,List<WarSettlement.Change>> cessions=new LinkedHashMap<>();
    private final WarHeritage archive=new WarHeritage();
    private WarChronicle chronicle=new WarChronicle();
    private boolean chronicleImport;
    private final Map<UUID,WarInvoice> deferred=new LinkedHashMap<>();
    private final Set<CityPlot> objectives=new HashSet<>();
    private final Map<CityPlot,Cell> occupations=new HashMap<>();
    private StateTreasuries accounts;
    private Tag unreadable;
    private long updates;


    record Position(UUID player, CityPlot plot, BlockPos feet, net.minecraft.server.level.ServerLevel world,
                    boolean alive, boolean idle, boolean siege) {
        Position(UUID player,CityPlot plot,BlockPos feet) { this(player,plot,feet,null,true,false,false); }
        Position(UUID player,CityPlot plot) { this(player,plot,new BlockPos(plot.centerX(),70,plot.centerZ())); }
    }

    /** Snapshot of actual connected players. No positions or presence durations arrive from clients. */
    final class Presence {
        private final Map<UUID,List<Position>> people=new HashMap<>();
        private final Set<UUID> connected=new HashSet<>();
        private final Map<UUID,Position> roster=new HashMap<>();
        private final Map<UUID,CityPlot> counted=new HashMap<>();
        private final Set<UUID> obstructed=new HashSet<>();
        private final Set<UUID> walls=new HashSet<>();
        Presence(Collection<Position> online) {
            Set<UUID> seen=new HashSet<>();
            for (var entry:online) {
                if (!seen.add(entry.player())) continue;
                UUID state=country(entry.player());
                CityPlot pos=entry.plot();
                if (state==null || pos==null || !pos.isValid()) continue;
                connected.add(state);
                if (!entry.alive()) continue;
                roster.put(entry.player(),entry);
                people.computeIfAbsent(state,key->new ArrayList<>()).add(entry);
            }
        }
        private List<Position> positions(UUID nation) {
            return people.getOrDefault(nation,List.of());
        }
        int online(UUID nation) {
            return positions(nation).size();
        }
        private int at(Match m,UUID nation,long now) {
            int n=0;
            for (var entry:positions(nation)) {
                if (!m.field.ready(entry.player(),now) || entry.idle() || !entry.plot().dimension().equals(m.target.dimension())) continue;
                if (!entry.plot().equals(m.target) && (m.anchor==null || !WarZone.inside(m.target,m.anchor,entry.feet()))) continue;
                var feet=WarZone.feet(entry);
                // Legacy saves lack an entry floor. Only the returning attackers may establish it.
                var anchor=m.anchor!=null?m.anchor:feet;
                if (feet==null || !m.zone.reachable(entry,m.target,anchor,feet,now)) {
                    obstructed.add(entry.player());
                    continue;
                }
                if (m.anchor==null) {
                    if (!nation.equals(m.turn)) continue;
                    m.anchor=anchor;
                }
                counted.put(entry.player(),m.target);
                n++;
            }
            return n;
        }
        private void record(Match m,UUID nation,long now) {
            for (var entry:positions(nation)) if (m.target.equals(counted.get(entry.player()))) {
                m.campaign.sample(entry.player(),nation,m.target,nation.equals(m.turn),now);
                if(entry.world()==null) continue;
                var soldier=entry.world().getServer().getPlayerList().getPlayer(entry.player());
                if(soldier!=null) m.campaign.remember(entry.player(),soldier.getGameProfile().getName());
            }
        }
    }

    WarBook(StateLand land) { this.land=land; }

    private static final class Match {
        final UUID id, a, b;
        final ResourceLocation dim;
        final Deque<Log> log=new ArrayDeque<>();
        Phase phase=OFFER, suspended;
        UUID turn, winner, peaceBy;
        final Set<CityPlot> taken=new HashSet<>();
        final WarCampaign campaign=new WarCampaign();
        final WarSettlementData treaty=new WarSettlementData();
        final Map<UUID,Long> rebuilding=new TreeMap<>();
        WarFront front;
        WarDominance dominance;
        boolean timingUltimatum;
        int controlledA,controlledB;
        long damages,fine;
        int attackers, defenders, score;
        long revision, deadline, heldMillis, sample, preparationLeft;
        // A rally has a fixed deadline. Brief reconnects must never refill its two minutes.
        long stoppedAt, rallyUntil, lastRally, restoredAt;
        boolean restoringRoster, reparations, limited;
        final WarField field=new WarField();
        boolean absentEnd;
        final WarZone zone=new WarZone();
        final WarRecon recon=new WarRecon();
        Log dispatched;
        BlockPos anchor;
        CityPlot target;

        Match(UUID a, UUID b, ResourceLocation dim, long now) {
            id=UUID.randomUUID();
            this.a=a;
            this.b=b;
            this.dim=dim;
            turn=a;
            deadline=now+OFFER_MS;
        }

        UUID other(UUID nation) { return a.equals(nation) ? b : a; }
        boolean fighting() { return phase!=OFFER && phase!=FINISHED; }
        Battle view(ResourceLocation world, StateTreasuries accounts) {
            long restoration=rebuilding.values().stream().mapToLong(Long::longValue).sum();
            long debt=fine==0 || limited ? 0 : accounts==null || !accounts.warProcessed(id)
                    ? damages+fine+restoration : accounts.warDebt(id);
            return new Battle(id,a,b,phase,revision,turn,target,heldMillis,score,deadline,phase==PAUSED?rallyUntil:0,
                    attackers,defenders,List.copyOf(log),winner,peaceBy,controlledA,controlledB,
                    front==null || world==null ? List.of() : front.cells(world),damages,fine,restoration,debt,null,false,reparations,field.snapshot,dominance);
        }

        CompoundTag save() {
            var t=WarCodec.battle(view(null,null));
            t.putString("Dim",dim.toString());
            if(fighting()) field.save(t);
            if(absentEnd) t.putBoolean("AbsentEnd",true);
            if (limited) t.putBoolean("Limited",true);
            if (suspended!=null) t.putString("Suspended",suspended.name());
            t.putLong("PrepareLeft",preparationLeft);
            t.putLong("PausedAt",stoppedAt);
            t.putLong("RallyUntil",rallyUntil);
            t.putLong("LastRally",lastRally);
            if (phase==ATTACK && sample>0) t.putLong("LastFieldSample",sample);
            if (anchor!=null) t.putLong("Anchor",anchor.asLong());
            var plots=new ListTag();
            for (var plot:taken) {
                var row=new CompoundTag();
                row.putString("Dim",plot.dimension().toString());
                row.putLong("Pos",plot.packedXZ());
                plots.add(row);
            }
            t.put("Taken",plots);
            var payouts=new ListTag();
            rebuilding.forEach((city,amount)->{
                var row=new CompoundTag();
                row.putUUID("City",city);
                row.putLong("Amount",amount);
                payouts.add(row);
            });
            t.put("Rebuilding",payouts);
            t.put("Campaign",campaign.save());
            treaty.save(t);
            return t;
        }

        Match(CompoundTag t) {
            dim=ResourceLocation.parse(t.getString("Dim"));
            Battle raw=WarCodec.battle(dim,t);
            id=raw.id(); a=raw.a(); b=raw.b(); phase=raw.phase(); revision=raw.revision();
            turn=raw.turn(); target=raw.target(); heldMillis=raw.heldMillis(); score=raw.score();
            deadline=phase==READY || phase==PAUSED || phase==ATTACK ? 0 : raw.deadline();
            peaceBy=raw.peaceBy();
            controlledA=raw.controlledA();
            controlledB=raw.controlledB();
            reparations=raw.reparations();
            dominance=raw.dominance();
            if (dominance!=null && (phase==OFFER || fighting() && dominance.elapsed()>=WarDominance.DURATION))
                throw new IllegalArgumentException("Invalid ultimatum phase");
            limited=t.getBoolean("Limited");
            absentEnd=t.getBoolean("AbsentEnd");
            field.load(t,raw);
            fine=raw.fine();
            damages=raw.damages();
            for (Tag item:t.getList("Taken",Tag.TAG_COMPOUND)) {
                var row=(CompoundTag)item;
                if (!row.contains("Pos",Tag.TAG_LONG)
                        || !taken.add(WarCodec.unpack(ResourceLocation.parse(row.getString("Dim")),row.getLong("Pos"))))
                    throw new IllegalArgumentException("Invalid occupied cell");
            }
            for (Tag item:t.getList("Rebuilding",Tag.TAG_COMPOUND)) {
                var row=(CompoundTag)item;
                long amount=row.getLong("Amount");
                if (amount<=0 || !limited && amount%1000!=0 || rebuilding.putIfAbsent(row.getUUID("City"),amount)!=null)
                    throw new IllegalArgumentException("Invalid restoration");
            }
            winner=raw.winner(); log.addAll(raw.log());
            campaign.load(t.getCompound("Campaign"),log);
            treaty.load(t,a,b,winner,peaceBy,phase==FINISHED);
            if (reparations && (treaty.limitA>0 || treaty.limitB>0 || treaty.until>0
                    || treaty.terms!=null && !treaty.terms.plots().isEmpty()))
                throw new IllegalArgumentException("Land in reparations war");
            if (t.contains("Suspended")) suspended=Phase.valueOf(t.getString("Suspended"));
            stoppedAt=t.getLong("PausedAt");
            rallyUntil=t.getLong("RallyUntil");
            lastRally=t.getLong("LastRally");
            restoredAt=phase==PAUSED && rallyUntil>0?rallyUntil:t.getLong("LastFieldSample");
            restoringRoster=target!=null;
            if (phase==PAUSED && stoppedAt==0 && !log.isEmpty()) stoppedAt=log.getFirst().time();
            if (target!=null && t.contains("Anchor",Tag.TAG_LONG)) anchor=BlockPos.of(t.getLong("Anchor"));
            preparationLeft=t.contains("PrepareLeft") ? t.getLong("PrepareLeft")
                    : Math.clamp(t.getLong("Previous")-t.getLong("Stopped"),0,PREPARE_MS);
            boolean attack=phase==ATTACK || phase==PAUSED && suspended==ATTACK;
            if (a.equals(b) || !raw.involves(turn) || revision<=0 || log.isEmpty() || log.size()>LOG_SIZE
                    || heldMillis<0 || heldMillis>HOLD_MS || (phase==OFFER || phase==PREPARE) && deadline<=0
                    || preparationLeft<0 || preparationLeft>PREPARE_MS || attack!=(target!=null)
                    || phase==PAUSED && suspended!=READY && suspended!=ATTACK && suspended!=PREPARE
                    || peaceBy!=null && (!raw.involves(peaceBy) || !fighting())
                    || absentEnd && (phase!=FINISHED || !limited || winner==null || fine!=0 || damages<0 || damages>10_000 || !rebuilding.isEmpty())
                    || limited && (!absentEnd && !a.equals(winner) || fine<0 || fine>10_000 || phase!=FINISHED)
                    || fine!=0 && (winner==null || !limited && fine!=10_000 || damages<0 || !limited && damages%2000!=0
                        || damages>2000L*Math.max(controlledA,controlledB) || raw.restoration()>damages/2)
                    || fine==0 && !absentEnd && (damages!=0 || !rebuilding.isEmpty())
                    || !fighting() && !taken.isEmpty()
                    || raw.restoration()!=rebuilding.values().stream().reduce(0L,Math::addExact)
                    || winner!=null && (!raw.involves(winner) || phase!=FINISHED))
                throw new IllegalArgumentException("Invalid war record");
            // First post-load sample revalidates the occupants without crediting offline time.
        }
    }

    ReputationData reputation;

    boolean offensiveWar(City city) {
        var side=countryOfCity(city);
        var match=byState.get(side);
        return match!=null && match.fighting() && match.a.equals(side);
    }

    ReputationRules.Cause combatRole(UUID killer, UUID victim) {
        var side=country(killer);
        var match=byState.get(side);
        if (match==null || !isWartime(killer) || !match.other(side).equals(country(victim))) return null;
        return match.a.equals(side)?ReputationRules.Cause.OFFENSIVE:ReputationRules.Cause.DEFENSIVE;
    }

    private void event(Match m,long now,String kind,UUID state,CityPlot plot) {
        var entry=new Log(now,kind,state,plot);
        m.campaign.event(entry,m.heldMillis,plot!=null && m.front!=null && m.front.title(plot)!=null
                && m.front.title(plot).state().equals(state));
        if (kind.equals("CLEAR") || kind.equals("CONTEST"))
            m.log.removeIf(old->old.kind().equals("CLEAR") || old.kind().equals("CONTEST"));
        m.log.addFirst(entry);
        if (m.log.size()>LOG_SIZE) m.log.removeLast();
        // Only a changed agreement, a new legal/financial outcome or a changed front
        // invalidates diplomatic signatures. Tactical updates still refresh the HUD.
        switch (kind) {
            case "COMBAT_EXIT","TARGET","CONTEST","CLEAR","RESET","READY","PAUSE","RESUME","RALLY" -> {}
            default -> m.revision++;
        }
        updates++;
        land.cities().setDirty();
        if (reputation!=null && m.fighting()) {
            switch (kind) {
                case "FORCED","PREPARE" -> reputation.political(this,m.a,kind,now);
                case "CAPTURE" -> {
                    if (m.front!=null && !state.equals(m.front.title(plot).state()))
                        reputation.political(this,state,kind,now);
                }
                case "PEACE" -> {
                    reputation.political(this,m.a,kind,now);
                    reputation.political(this,m.b,kind,now);
                }
            }
        }
    }

    boolean empty() { return diplomacy.empty() && active.isEmpty() && history.isEmpty() && occupations.isEmpty()
            && cessions.isEmpty() && deferred.isEmpty() && chronicle.empty() && unreadable==null; }
    boolean live() { return !active.isEmpty() || !pending.isEmpty(); }
    boolean needsTick(long now) {
        if(accounts!=null && active.isEmpty()) accounts.expireReserves(now);
        return !active.isEmpty() || now>=nextSettlement;
    }
    boolean needsLedger() { return accounts==null && unreadable==null; }
    Battle objective(UUID actor,CityPlot position) {
        if (!objectives.contains(position)) return null;
        var m=byState.get(country(actor));
        return m!=null && m.phase==ATTACK && position.equals(m.target) ? m.view(null,null) : null;
    }
    long updates() { return updates; }

    record Dispatch(UUID a,UUID b,String first,String second,Log event,CityPlot target,BlockPos anchor,boolean fighting,
                    UUID war,int transfers,boolean pending) {}

    /** A combatant crossing the line must not require building every state's atlas or sending it. */
    List<Dispatch> dispatch(long now) {
        var notices=new ArrayList<Dispatch>();
        for (var match:active.values()) dispatch(match,now,notices);
        for (var match:history) dispatch(match,now,notices);
        return notices;
    }

    private void dispatch(Match m,long now,List<Dispatch> notices) {
        if (m.log.isEmpty() || m.log.getFirst().time()!=now || m.log.getFirst()==m.dispatched) return;
        m.dispatched=m.log.getFirst();
        var item=m.dispatched;
        // READY is a marker following the actual capture/reset in the same server tick.
        if (item.kind().equals("READY") && m.log.size()>1) {
            var it=m.log.iterator();
            it.next();
            var previous=it.next();
            if (previous.time()==now) item=previous;
        }
        var first=nation(m.a);
        var second=nation(m.b);
        if (first!=null && second!=null)
            notices.add(new Dispatch(m.a,m.b,first.name,second.name,item,m.target,m.anchor,m.fighting(),m.id,
                    m.treaty.terms==null?0:m.treaty.terms.plots().size(),m.treaty.until>0));
    }

    WarSignal signal(UUID player,Presence online,long now,int[] delta,String cue) {
        var own=country(player);
        var m=byState.get(own);
        var unit=online.roster.get(player);
        if (unit==null || m==null || !m.fighting() || m.front==null || !land.available()) return null;
        var first=nation(m.turn);
        var second=nation(m.other(m.turn));
        if (first==null || second==null) return null;
        boolean attack=m.turn.equals(own);
        var target=m.anchor==null?null:m.target;
        var title=target==null?null:m.front.title(target);
        var city=title==null || title.city()==null?null:land.cities().getCity(title.city());
        long due=m.phase==PREPARE?m.deadline:m.rallyUntil;
        int wait=(int)Math.clamp((due-now+999)/1000,0,120);
        String call;
        var status=m.field.snapshot;
        int joining=(int)Math.clamp((m.field.delay(player,now)+999)/1000,0,30);
        int combat=(int)Math.clamp((m.field.combat(player,now)+999)/1000,0,20);
        if (!status.status().isEmpty()) {
            call=status.status();
            wait=(int)((status.remaining()+999)/1000);
        } else if (m.phase==PAUSED) call=wait>0?"rally":online.online(m.other(own))==0?"waiting":"pause";
        else if (m.phase==PREPARE) call="prepare";
        else if (unit.idle()) call="idle";
        else if (online.obstructed.contains(player)) call="blocked";
        else if (target==null && m.dominance!=null && m.dominance.active()) {
            call=own.equals(m.dominance.issuer())?"pressure":"counter";
            wait=(int)Math.ceilDiv(m.dominance.remaining(),1000L);
        }
        else if (target==null) call=online.walls.contains(player)?"wall":"ready";
        else if (!target.dimension().equals(unit.plot().dimension())) call="remote";
        else if (!target.equals(online.counted.get(player)))
            call=m.front.target(own,unit.plot())?"elsewhere":attack?"join":"rescue";
        else if (!attack) call="defend";
        else if (m.attackers==1) call="last";
        else call=m.defenders>0?"fight":"hold";
        var report=target!=null && m.phase==ATTACK && m.field.ready(player,now)?m.recon.report(own,now):WarIntel.NONE;
        int dy=0;
        if(target!=null && target.dimension().equals(unit.plot().dimension()) && unit.feet()!=null){
            int y=unit.feet().getY();
            dy=Math.clamp(y,m.anchor.getY()-WarZone.HEIGHT,m.anchor.getY()+WarZone.HEIGHT)-y;
        }
        boolean pressure=m.dominance!=null && m.dominance.active();
        var facts=new WarStatus(call,wait,target!=null && m.phase==ATTACK && target.equals(online.counted.get(player)),
                joining,combat,isWartime(player),dy,pressure?(int)Math.ceilDiv(m.dominance.remaining(),1000L):0,
                pressure && own.equals(m.dominance.issuer()),m.reparations);
        // Keep personal cooldowns available to older in-process consumers independently of the field order.
        if(joining>0){call="joining";wait=joining;}
        else if(combat>0){call="combat";wait=combat;}
        return new WarSignal(m.id,m.phase,attack,first.name,second.name,target,WarIntel.marker(target,m.anchor),
                city==null?"":city.getName(),attack?m.attackers:m.defenders,Math.min(1,attack?m.defenders:m.attackers),
                (int)(m.heldMillis/1000),wait,call,delta==null?-1:delta[0],delta==null?0:delta[1],cue,report,facts);
    }
    boolean civilian(UUID actor){
        var city=land.cities().getMemberCity(actor);
        if(city==null || !city.hasPrimaryMember(actor) || !neutral(city.getId()))return false;
        var nation=land.politics().city(city.getId());
        var match=nation==null?null:byState.get(nation.id);
        return match!=null && match.fighting();
    }
    boolean canLocate(UUID viewer,UUID subject){
        var side=country(subject);
        var m=byState.get(side);
        return m==null || !m.fighting() || side.equals(country(viewer));
    }

    void scout(Presence presence,long now){
        for(var m:active.values()){
            if(m.phase!=ATTACK || m.target==null || m.anchor==null || !land.available()){
                m.recon.clear();
                continue;
            }
            if(!m.recon.due(now))continue;
            for(var side:List.of(m.a,m.b)){
                var eyes=new ArrayList<net.minecraft.server.level.ServerPlayer>();
                var foes=new ArrayList<net.minecraft.server.level.ServerPlayer>();
                for(var entry:presence.positions(side)){
                    if(entry.world()==null || entry.idle() || !m.field.ready(entry.player(),now)
                            || !entry.plot().dimension().equals(m.target.dimension())
                            || !entry.feet().closerThan(m.anchor,180))continue;
                    var eye=entry.world().getServer().getPlayerList().getPlayer(entry.player());
                    if(eye!=null)eyes.add(eye);
                }
                if(eyes.isEmpty())continue;
                for(var e:presence.positions(m.other(side))){
                    if(e.world()==null || !m.target.equals(presence.counted.get(e.player())))continue;
                    var foe=e.world().getServer().getPlayerList().getPlayer(e.player());
                    if(foe!=null)foes.add(foe);
                }
                m.recon.observe(side,m.target,eyes,foes,now);
            }
        }
    }
    boolean joined(UUID id,long now) {
        UUID side=country(id);
        var m=byState.get(side);
        if(m==null || !m.fighting()) return false;
        m.field.join(id,now);
        land.cities().setDirty();
        return side.equals(m.field.request);
    }
    void left(UUID id,CityPlot plot,BlockPos feet,long now) {
        var m=byState.get(country(id));
        if(m==null || !m.fighting())return;
        left(id,m.target!=null && plot.dimension().equals(m.target.dimension())
                && (plot.equals(m.target) || m.anchor!=null && WarZone.inside(m.target,m.anchor,feet)),now);
    }
    void left(UUID id,boolean atPoint,long now) {
        var side=country(id);
        var m=byState.get(side);
        if(m==null || !m.fighting()) return;
        if(m.field.leave(id,atPoint,now)) event(m,now,"COMBAT_EXIT",side,m.target);
        land.cities().setDirty();
    }
    boolean hit(UUID source,UUID victim,long now) {
        UUID side=country(source);
        var m=byState.get(side);
        if(m==null || !isWartime(source) || !m.other(side).equals(country(victim))) return false;
        m.field.hit(source,now);
        m.field.hit(victim,now);
        land.cities().setDirty();
        return true;
    }
    boolean isWartime(UUID player) {
        var m=byState.get(country(player));
        if (m==null || !m.fighting()) return false;
        // A brief outage, a death screen and an unfinished assault retain normal war rules.
        // A long dormant campaign must not grant permanent insurance or PvP logout immunity.
        if (m.phase!=PAUSED) return true;
        long now=Math.max(m.field.sample,System.currentTimeMillis());
        return !m.field.snapshot.quiet() && !m.field.quiet(m.a,now) && !m.field.quiet(m.b,now);
    }
    int[] changes(UUID player,long since) {
        UUID side=country(player);
        var m=byState.get(side);
        return m==null?new int[2]:m.campaign.changes(side,since);
    }
    void casualty(UUID player,UUID killer,boolean artillery,long now) {
        casualty(player,killer,artillery,now,"");
    }
    void casualty(UUID player,UUID killer,boolean artillery,long now,String name) {
        UUID side=country(player);
        var m=byState.get(side);
        if(m==null || !m.fighting())return;
        m.field.fallen(player);
        if(m.phase!=ATTACK || m.target==null)return;
        UUID enemy=m.other(side);
        UUID credited=enemy.equals(country(killer))?killer:null;
        if (m.campaign.casualty(player,side,credited,enemy,artillery,m.target,now)) {
            if(credited!=null)m.campaign.remember(credited,name);
            land.cities().setDirty();
        }
    }
    WarCampaign campaign(UUID id) {
        var m=match(id);
        return m==null?null:m.campaign;
    }
    private WarChronicle.Issue edition(Match m) {
        var a=nation(m.a);var b=nation(m.b);
        var terms=m.phase==FINISHED?m.treaty.terms:null;
        return m.campaign.edition(m.id,m.a,m.b,a==null?"#"+m.a.toString().substring(0,6):a.name,
                b==null?"#"+m.b.toString().substring(0,6):b.name,
                terms==null?0:terms.plots().size(),terms==null?null:terms.from());
    }
    WarChronicle.Page chronicle(UUID player,UUID state,UUID war,int index) {
        var live=new ArrayList<WarChronicle.Issue>();
        var reports=new HashSet<UUID>();
        for(var m:active.values()) {
            var issue=edition(m);
            if(issue!=null)live.add(issue);
            if(m.phase!=OFFER)reports.add(m.id);
        }
        for(var m:history)reports.add(m.id);
        return chronicle.browse(player,state,war,index,live,reports);
    }
    int distinctions(UUID war,UUID player){return chronicle.earned(war,player);}

    // World loading restores the wars before it attaches the political registry.
    // Preserve the name captured in an existing edition even after a state is renamed.
    void importChronicle() {
        if(!chronicleImport || land.politics()==null || unreadable!=null)return;
        chronicleImport=false;
        boolean migrated=false;
        for(var m:history)if(!chronicle.contains(m.id)){
            var old=edition(m);
            if(old==null || old.end()<=0)continue;
            chronicle.publish(old);
            migrated=true;
        }
        if(migrated)land.cities().setDirty();
    }

    boolean supply(UUID sender,UUID receiver,CityPlot point,long now) {
        var side=country(sender);
        var m=byState.get(side);
        if(m==null || m.phase!=ATTACK || !point.equals(m.target) || !side.equals(country(receiver))
                || !m.field.ready(sender,now) || !m.field.ready(receiver,now)
                || !m.campaign.supplied(sender,receiver,side,point,now))return false;
        land.cities().setDirty();
        return true;
    }
    boolean fortify(UUID builder,CityPlot point,BlockPos placed,java.util.function.Predicate<BlockPos> intact,long now) {
        var side=country(builder);
        var m=byState.get(side);
        if(m==null || m.phase!=ATTACK || !point.equals(m.target) || !m.field.ready(builder,now)
                || !intact.test(placed))return false;
        m.recon.built(placed,side);
        if(!m.campaign.fortified(builder,side,point,now,placed,intact))return false;
        land.cities().setDirty();
        return true;
    }
    private Match match(UUID id) {
        var m=active.get(id);
        if (m!=null) return m;
        for (var past:history) if (past.id.equals(id)) return past;
        return null;
    }
    // Freeze the proposed borders during review too. No combat rights until mobilization.
    boolean frozen(UUID nation) { return unreadable!=null || busy(nation); }
    boolean locked(UUID nation) {
        var m=byState.get(nation);
        return unreadable!=null || m!=null && m.fighting();
    }
    boolean contested(ResourceLocation dim, BlockPos pos) {
        return !objectives.isEmpty() && objectives.contains(CityPlot.at(dim,pos));
    }
    boolean occupied(CityPlot plot) {
        var cell=occupations.get(plot);
        if (cell==null || nation(cell.controller())==null) return false;
        if (cell.kind()==Kind.STATE) return cell.owner().equals(land.owner(plot));
        // A later neutrality vote changes participation, not the result of a past campaign.
        var city=land.cities().getProtectionCityAt(plot);
        var owner=city==null || land.politics()==null?null:land.politics().city(city.getId());
        return owner!=null && owner.founded && cell.owner().equals(owner.id);
    }
    boolean fixed(City city) {
        var id=countryOfCity(city);
        return id!=null && (frozen(city.getId()) || byState.containsKey(id) || reserved.contains(id));
    }
    private UUID title(CityPlot cell) {
        var mark=land.owner(cell);
        var city=land.cities().getProtectionCityAt(cell);
        if(city!=null && byState.containsKey(city.getId()))return city.getId();
        return mark!=null ? mark : countryOfCity(city);
    }

    // Both saves can be flushed in either order. Replay the invoice, never a balance delta.
    void accounting(StateTreasuries funds) {
        if (accounts==funds || funds==null || unreadable!=null || !land.available()) return;
        try {
            for(var match:active.values())identify(funds,match);
            for(var match:history)identify(funds,match);
            for(var bill:deferred.values()){
                identify(funds,bill.debtor());
                identify(funds,bill.payee());
            }
            reconcile(funds);
            var activeHolds=new HashMap<UUID,UUID>();
            for(var m:active.values()) activeHolds.put(m.b,m.id);
            funds.reconcileReserves(activeHolds);
            accounts=funds;
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException inconsistent) {
            // A mismatched world backup must not crash the server or allow a second resolution.
            var saved=new CompoundTag();
            saveInto(saved);
            preserve(saved.get("Wars"),inconsistent);
        }
    }

    private void identify(StateTreasuries funds,UUID id){
        if(id!=null && land.cities().getCity(id)!=null && land.politics().get(id)==null)funds.registerCityParty(id);
    }
    private void identify(StateTreasuries funds,Match m){
        identify(funds,m.a);
        identify(funds,m.b);
    }

    private void reconcile(StateTreasuries funds) {
        // A confirmed receipt can outlive the 16-entry user-facing list.
        var old=deferred.values().iterator();
        while (old.hasNext()) {
            WarInvoice bill=old.next();
            if (funds.warProcessed(bill.id())) {
                funds.acknowledgeWarOutcome(bill.id());
                old.remove();
                land.cities().setDirty();
            } else bill.deliver(funds);
        }
        for (var m:List.copyOf(history.reversed())) {
            if (!funds.warProcessed(m.id)) post(m,funds);
            else if (!recoverOutcome(m,funds)) funds.acknowledgeWarOutcome(m.id);
        }
        for (var m:List.copyOf(active.values())) if (funds.warProcessed(m.id)) recoverOutcome(m,funds);
    }

    /** The receipt file may be newer than the city file after a crash. Only replay an exact
     * matching war against still-intact titles. Never take terms from the client or bill it again. */
    private boolean recoverOutcome(Match previous,StateTreasuries funds) {
        var raw=funds.warOutcome(previous.id);
        if (raw==null || previous.phase==FINISHED && previous.revision>=raw.getLong("Revision")) return false;
        Match done=new Match(raw);
        if (!done.id.equals(previous.id) || !done.a.equals(previous.a) || !done.b.equals(previous.b)
                || done.phase!=FINISHED || done.treaty.closing.isEmpty()
                || previous.phase==FINISHED && !pending.containsKey(previous.id))
            throw new IllegalStateException("Mismatched paid war");
        for (Cell c:done.treaty.closing)
            if (!c.owner().equals(title(c.plot()))) throw new IllegalStateException("Paid war title changed");
        Terms deal=done.treaty.terms;
        if (done.treaty.returnedFrom!=null && !done.treaty.returnedFrom.equals(
                previousWar(deal.plots().getFirst(),deal.from(),done.other(deal.from()))))
            throw new IllegalStateException("Return no longer matches the original cession");
        if (deal!=null && !deal.plots().isEmpty() && !land.canCede(deal.from(),done.other(deal.from()),deal.plots()))
            throw new IllegalStateException("Paid war cession changed");
        if (previous.phase==FINISHED) {
            releaseReservation(previous);
            history.remove(previous);
        } else {
            clearTarget(previous);
            byState.remove(previous.a);
            byState.remove(previous.b);
            active.remove(previous.id);
        }
        occupations.values().removeIf(c->done.a.equals(c.owner()) || done.b.equals(c.owner()));
        if (!done.reparations) for (Cell c:done.treaty.closing) if (!c.owner().equals(c.controller()))
            occupations.put(c.plot(),new Cell(c.plot(),c.owner(),c.controller(),c.kind(),false));
        if (done.treaty.until>0) reserve(done);
        transfer(done,done.log.getFirst().time());
        diplomacy.ended(done.a,done.b,done.winner==null?null:done.other(done.winner),done.deadline);
        history.addFirst(done);
        chronicle.publish(edition(done));
        trimHistory();
        land.cities().setDirty();
        return true;
    }

    private WarInvoice invoice(Match m) {
        if (m.fine>0 || m.limited) return new WarInvoice(m.id,m.other(m.winner),m.winner,m.damages+m.fine,m.rebuilding,m.limited);
        var terms=m.treaty.terms;
        if (terms==null || terms.amount()==0) return null;
        return new WarInvoice(m.id,terms.from(),m.other(terms.from()),terms.amount(),Map.of());
    }

    private void post(Match m,StateTreasuries funds) {
        if (funds==null || funds.warProcessed(m.id)) return;
        var bill=invoice(m);
        if (bill!=null) {
            bill.deliver(funds);
            funds.rememberWarOutcome(m.id,m.save());
        }
    }
    WarParty nation(UUID id) {
        if(id==null || land.politics()==null)return null;
        var state=land.politics().get(id);
        if(state!=null)return state.founded?new WarParty(state):null;
        var city=land.cities().getCity(id);
        return city==null?null:new WarParty(city);
    }
    private UUID parent(UUID city){
        var s=land.politics()==null || city==null?null:land.politics().city(city);
        return s!=null && s.founded?s.id:null;
    }
    private UUID countryOfCity(City city) {
        if(city==null || neutral(city.getId()))return null;
        UUID id=city.getId(),state=parent(id);
        return state==null || byState.containsKey(id)?id:state;
    }
    // A nationwide order must respect the shields of every city it would mobilise.
    private Set<UUID> scope(UUID id){
        if(id==null)return Set.of();
        var party=nation(id);
        if(party==null)return Set.of(id);
        var ids=new HashSet<UUID>();
        ids.add(id);
        if(party.municipal){
            UUID state=parent(id);
            if(state!=null)ids.add(state);
        }else for(var city:party.cities)if(!neutral(city))ids.add(city);
        return ids;
    }
    private long truce(UUID a,UUID b){
        long until=0;
        var other=scope(b);
        for(var first:scope(a))for(var second:other)until=Math.max(until,diplomacy.truce(first,second));
        return until;
    }
    private long recovery(UUID id){
        long until=0;
        for(var key:scope(id))until=Math.max(until,diplomacy.recovery(key));
        return until;
    }
    private long retry(UUID a,UUID b,long now){
        long until=0;
        var other=scope(b);
        for(var first:scope(a)) for(var second:other)
            if(!first.equals(second))until=Math.max(until,diplomacy.refusals(first,second,now).retryAt());
        return until;
    }
    private boolean busy(UUID id){
        for(UUID key:scope(id))if(byState.containsKey(key) || reserved.contains(key))return true;
        return false;
    }
    private boolean allowedPair(UUID actor,UUID other){
        var a=nation(actor);var b=nation(other);
        return a!=null && b!=null && !actor.equals(other) && (!a.municipal || b.municipal)
                && (a.municipal || !a.cities.contains(other));
    }
    boolean neutral(UUID city) { return diplomacy.status(city).neutral(); }

    private boolean peaceful(UUID state) {
        var nation=nation(state);
        return nation==null || nation.cities.stream().noneMatch(id->land.cities().getCity(id)!=null && !neutral(id));
    }

    private CityPolicy policy(UUID actor) {
        var city=actor==null?null:land.cities().getMemberCity(actor);
        if (city==null || !city.hasPrimaryMember(actor)) return null;
        var state=land.politics().city(city.getId());
        var mode=diplomacy.status(city.getId());
        boolean locked=busy(city.getId()) || state!=null && (byState.containsKey(state.id) || reserved.contains(state.id));
        return new CityPolicy(city.getId(),city.getName(),actor.equals(city.getOwner()),mode.neutral(),mode.until(),locked);
    }

    private String changePolicy(Action action,UUID actor,UUID city,long version,long now) {
        var p=policy(actor);
        if (p==null || !p.mayor() || !p.city().equals(city)) return "permission";
        if (p.locked()) return "busy";
        if (p.until()!=version || p.neutral()==(action==Action.NEUTRALIZE)) return "stale";
        if (now<p.until()) return "policy_wait";
        diplomacy.choose(city,!p.neutral(),now);
        updates++;
        land.cities().setDirty();
        return "ok";
    }

    UUID country(UUID actor) {
        var city=actor==null ? null : land.cities().getMemberCity(actor);
        return city!=null && city.hasPrimaryMember(actor) ? countryOfCity(city) : null;
    }
    // The active index is released before dispatch. Keep city members on the right
    // side of that specific report without reviving any command or combat privileges.
    UUID represented(UUID actor,UUID war){
        var m=match(war);
        if(m!=null && m.phase==FINISHED){
            var city=actor==null?null:land.cities().getMemberCity(actor);
            if(city!=null && city.hasPrimaryMember(actor) && (m.a.equals(city.getId()) || m.b.equals(city.getId())))
                return city.getId();
        }
        return country(actor);
    }
    private boolean commander(UUID actor, UUID state, long now) {
        if (state==null || actor==null)return false;
        var city=land.cities().getMemberCity(actor);
        if(city!=null && state.equals(city.getId()))
            return actor.equals(city.getOwner()) && city.hasPrimaryMember(actor) && !neutral(state);
        var s=land.politics().get(state);
        if(s==null || !s.founded)return false;
        if (city==null || !city.hasPrimaryMember(actor) || !s.cities.contains(city.getId())) return false;
        var cities=AllianceService.directory(land.cities());
        if (s.leader!=null && s.leaderCity!=null && !neutral(s.leaderCity) && s.termEnds>now && land.politics().council(s,cities.get(s.leaderCity),s.leader))
            return actor.equals(s.leader) && city.getId().equals(s.leaderCity);
        return land.politics().council(s,cities.get(city.getId()),actor);
    }
    private Set<UUID> neighbours(UUID state) {
        var party=nation(state);
        if(party==null)return Set.of();
        var result=new HashSet<UUID>();
        for(var plot:WarFront.titles(land,party).keySet())for(var cell:plot.neighbours()){
            var city=land.cities().getProtectionCityAt(cell);
            if(city!=null && !neutral(city.getId())){
                result.add(city.getId());
                var country=parent(city.getId());
                if(country!=null)result.add(country);
            }
            UUID mark=land.owner(cell);
            if(mark!=null)result.add(mark);
        }
        result.removeIf(id->!allowedPair(state,id) || peaceful(id));
        return result;
    }
    private boolean front(Match m) {
        boolean rebuilding=m.front==null;
        if (m.reparations) m.treaty.limitA=m.treaty.limitB=0;
        else m.treaty.begin(land,m.a,m.b);
        if (m.front==null) {
            var rebuilt=new WarFront(land,m.a,m.b,m.taken);
            if (!rebuilt.complete()) return false;
            m.front=rebuilt;
        }
        if (rebuilding || m.controlledA!=m.front.count(m.a))
            m.dominance=WarDominance.measure(land,m.front,m.a,m.b,m.dominance);
        m.controlledA=m.front.count(m.a);
        m.controlledB=m.front.count(m.b);
        return true;
    }

    private boolean small(UUID a,UUID b) {
        return land.cities().getCity(a)!=null || land.cities().getCity(b)!=null ||
                land.marks(a).size()<=2 || land.marks(b).size()<=2;
    }

    private void mobilize(Match m,Presence presence,long now,boolean forced) {
        diplomacy.started(m.a,m.b);
        m.field.sample=now;
        m.reparations|=small(m.a,m.b);
        m.phase=PREPARE;
        occupations.values().removeIf(c->m.a.equals(c.owner()) || m.b.equals(c.owner()));
        front(m);
        // Keep the last two state cells even when a server raises the usual cession quota.
        m.treaty.limitA=Math.min(m.treaty.limitA,Math.max(0,land.marks(m.a).size()-2));
        m.treaty.limitB=Math.min(m.treaty.limitB,Math.max(0,land.marks(m.b).size()-2));
        m.deadline=now+PREPARE_MS;
        if (!present(m,presence)) {
            m.phase=PAUSED;
            m.suspended=PREPARE;
            m.stoppedAt=now;
            m.preparationLeft=PREPARE_MS;
            m.deadline=0;
        }
        event(m,now,forced?"FORCED":"PREPARE",null,null);
    }

    private void register(Match m) {
        if (byState.containsKey(m.a) || byState.containsKey(m.b) || active.putIfAbsent(m.id,m)!=null)
            throw new IllegalArgumentException("A state cannot fight on two fronts");
        byState.put(m.a,m);
        byState.put(m.b,m);
        if (m.target!=null && !objectives.add(m.target)) throw new IllegalArgumentException("Duplicate objective");
    }

    /** Both the challenge and its acceptance are authenticated against the current government. */
    String action(Action action, UUID actor, ResourceLocation dim, UUID war, long revision, UUID opponent,
                  Presence presence, long now) {
        return command(action,actor,dim,war,revision,opponent,presence,now,null);
    }

    String action(Action action, UUID actor, ResourceLocation dim, UUID war, long revision, UUID opponent,
                  Presence presence, long now,long total,long available) {
        return command(action,actor,dim,war,revision,opponent,presence,now,new Quote(total,available,0));
    }

    private String command(Action action,UUID actor,ResourceLocation dim,UUID war,long revision,UUID opponent,
                           Presence presence,long now,Quote expected) {
        if (!land.available() || unreadable!=null) return "unavailable";
        tick(presence,now);
        UUID own=country(actor);
        if (action==Action.VIEW) return "view";
        if (action.policy()) return changePolicy(action,actor,war,revision,now);
        if(action.challenge() && war!=null && !war.equals(own) && history.stream().noneMatch(m->m.id.equals(war))){
            var member=land.cities().getMemberCity(actor);
            if(member==null || !member.getId().equals(war) || neutral(war))return "permission";
            own=war;
        }
        if (own==null || !commander(actor,own,now)) return "permission";
        if (action.challenge()) {
            if (!allowedPair(own,opponent)) return "invalid";
            if (busy(own) || busy(opponent)) return "busy";
            if (peaceful(opponent)) return "neutral";
            if(truce(own,opponent)>now)return "truce";
            if(Math.max(recovery(own),recovery(opponent))>now)return "recovering";
            var previous=diplomacy.refusals(own,opponent,now);
            if (now<retry(own,opponent,now)) return "cooldown";
            // Network commands confirm the refusal count shown on the review screen.
            if (expected!=null && revision!=previous.count()) return "stale";
            if (!neighbours(own).contains(opponent)) return "not_neighbor";
            var m=new Match(own,opponent,dim,now);
            m.reparations=action==Action.REPARATIONS || small(own,opponent)
                    || previous.count()==2 && previous.cashOnly();
            register(m);
            if(accounts!=null){
                identify(accounts,m);
                accounts.reserveDefence(m.b,m.id);
            }
            event(m,now,"DECLARE",own,null);
            if (previous.count()==2) mobilize(m,presence,now,true);
            return "ok";
        }
        var m=active.get(war);
        if (m==null) return "missing";
        if (byState.get(own)!=m) return "permission";
        if (m.revision!=revision) return "stale";
        switch (action) {
            case WITHDRAW, DECLINE, ACCEPT -> {
                if (m.phase!=OFFER || !(action==Action.WITHDRAW ? m.a : m.b).equals(own)) return "permission";
                if (action!=Action.ACCEPT) {
                    if (action==Action.DECLINE) diplomacy.refused(m.a,m.b,m.deadline-OFFER_MS,now,m.reparations);
                    else diplomacy.withdrawn(m.a,m.b,now);
                    finish(m,now,action.name(),null,own);
                }
                else {
                    // Offers saved before the truce migration can overlap a restored protection window.
                    if(truce(m.a,m.b)>now)return "truce";
                    if(Math.max(recovery(m.a),recovery(m.b))>now)return "recovering";
                    if (!neighbours(m.a).contains(m.b)) return "not_neighbor";
                    if (!participating(m,presence,m.a,now) || !participating(m,presence,m.b,now)) return "offline";
                    event(m,now,"ACCEPT",own,null);
                    mobilize(m,presence,now,false);
                }
            }
            case ULTIMATUM -> {
                if (m.dominance==null || !m.dominance.canIssue(own,m.phase,m.turn)
                        || m.field.disconnected || m.field.waiting || m.field.unattended)
                    return "invalid";
                if (!participating(m,presence,m.a,now) || !participating(m,presence,m.b,now)) return "offline";
                m.dominance=m.dominance.issue(own);
                m.timingUltimatum=true;
                event(m,now,"ULTIMATUM",own,null);
            }
            case REQUEST_END, END_ABSENCE -> {
                var f=m.field.snapshot;
                if(!m.fighting() || !f.canEnd(own,now) || !own.equals(m.other(f.absent()))
                        || !participating(m,presence,own,now)
                        || presence.positions(f.absent()).stream().anyMatch(e->!e.idle())) return "invalid";
                if(action==Action.REQUEST_END) {
                    if(f.requested())return "stale";
                    m.field.request=f.absent();
                    m.field.report(f.absent(),now);
                    event(m,now,"REQUEST_END",own,null);
                } else {
                    if(!f.requested() || now-f.since()<7*OFFER_MS || accounts==null)return "invalid";
                    // Closing a stalemate must never execute an unsigned peace proposal.
                    boolean ahead=m.a.equals(own)?m.score>0:m.score<0;
                    if (ahead) finish(m,now,"END_ABSENCE",own,own);
                    else {
                        m.treaty.terms=null;
                        finish(m,now,"PEACE",null,own);
                    }
                }
            }
            case SURRENDER -> {
                if (!m.fighting()) return "invalid";
                if (expected!=null) {
                    if (accounts==null) return "unavailable";
                    var actual=quote(m,own);
                    if (expected.total()!=actual.total() || expected.available()!=actual.available()) return "stale";
                }
                event(m,now,"SURRENDER",own,m.target);
                finish(m,now,"VICTORY",m.other(own),m.other(own));
            }
            case PEACE_OFFER, PEACE_ACCEPT, PEACE_REJECT, PEACE_WITHDRAW -> {
                if (!m.fighting()) return "invalid";
                if (action==Action.PEACE_OFFER) {
                    if (m.peaceBy!=null) return "invalid";
                    m.peaceBy=own;
                    m.treaty.terms=new Terms(own,0,List.of());
                } else {
                    if (m.peaceBy==null || own.equals(m.peaceBy)!=(action==Action.PEACE_WITHDRAW))
                        return "permission";
                    if (action==Action.PEACE_ACCEPT && m.treaty.negotiated()) return "stale";
                    m.peaceBy=null;
                    m.treaty.terms=null;
                    if (action==Action.PEACE_ACCEPT) {
                        finish(m,now,"PEACE",null,own);
                        return "ok";
                    }
                }
                event(m,now,action.name(),own,null);
            }
            default -> { return "invalid"; }
        }
        return "ok";
    }

    private Quote quote(Match m,UUID loser) {
        return WarCharge.losses(loser,m.b,m.front,m.taken,accounts).quote();
    }

    WarSettlement.View settlement(UUID actor,UUID war,long now) {
        if (!land.available() || unreadable!=null) return null;
        var m=match(war);
        if (m==null || m.phase==OFFER) return null;
        if (m.fighting() && (nation(m.a)==null || nation(m.b)==null || !front(m))) return null;
        var cells=m.fighting()?m.front.settlementCells():m.treaty.closing;
        if (cells.isEmpty()) return null;
        UUID own=country(actor);
        boolean leader=(m.a.equals(own) || m.b.equals(own)) && commander(actor,own,now);
        long available=leader && accounts!=null?accounts.balance(own):0;
        if (available>0 && diplomacy.reserveUntil(own)>now) available-=accounts.reserved(own);
        var sites=new HashSet<CityPlot>();
        if(!m.reparations && (m.fighting() || m.treaty.until>now)) for(var c:cells) {
            if(c.kind()==Kind.STATE && previousWar(c.plot(),c.owner(),m.other(c.owner()))!=null)
                sites.add(c.plot());
        }
        if(m.treaty.returnedFrom!=null) sites.addAll(m.treaty.terms.plots());
        return new WarSettlement.View(m.id,m.a,m.b,m.revision,m.winner,m.treaty.until,m.peaceBy,m.treaty.terms,
                m.treaty.limitA,m.treaty.limitB,cells,available,
                leader && m.fighting()?quote(m,own).total():0,sites);
    }

    List<WarSettlement.Change> transfers(CityPlot plot) {
        return List.copyOf(cessions.getOrDefault(plot,List.of()).reversed());
    }

    WarHeritage.Frame atlas(ResourceLocation dimension,CityPlot filter,int index) {
        if(unreadable!=null || !land.available()) return null;
        return archive.frame(cessions,dimension,filter,index);
    }

    private UUID previousWar(CityPlot plot,UUID donor,UUID recipient) {
        var chain=cessions.get(plot);
        if(chain==null || chain.isEmpty()) return null;
        var last=chain.getLast();
        return !last.relinquished() && last.to().equals(donor) && last.from().equals(recipient)?last.war():null;
    }

    // Re-painting a released mark, even by the same state, must not revive an old claim.
    void unmarked(Collection<CityPlot> plots) {
        for(var p:plots) {
            var chain=cessions.get(p);
            if(chain==null || chain.isEmpty()) continue;
            var c=chain.getLast();
            chain.set(chain.size()-1,new WarSettlement.Change(c.war(),p,c.from(),c.to(),c.time(),c.peace(),
                    c.fromName(),c.toName(),true,c.returned()));
        }
    }

    private void reserve(Match m) {
        if (byState.containsKey(m.a) || byState.containsKey(m.b) || !reserved.add(m.a) || !reserved.add(m.b)
                || pending.putIfAbsent(m.id,m)!=null) throw new IllegalArgumentException("Concurrent settlement");
        nextSettlement=Math.min(nextSettlement,m.treaty.until);
    }

    private void trimHistory() {
        // A pending claim and its frozen borders cannot age out while other states fight.
        while (history.size()>HISTORY+pending.size()) {
            Match oldest=null;
            for (var old:history.reversed()) {
                if (old.treaty.until>0 || old==history.getFirst()) continue;
                if (oldest==null) oldest=old;
                if (old.treaty.closing.isEmpty() && old.fine==0) { oldest=old; break; }
            }
            if (oldest==null) return;
            var bill=invoice(oldest);
            if (bill!=null) deferred.put(oldest.id,bill);
            history.remove(oldest);
        }
    }

    private void releaseReservation(Match m) {
        m.treaty.until=0;
        pending.remove(m.id);
        nextSettlement=pending.values().stream().mapToLong(w->w.treaty.until).min().orElse(Long.MAX_VALUE);
        reserved.remove(m.a);
        reserved.remove(m.b);
    }

    private void closeSettlement(Match m,long now,String kind) {
        releaseReservation(m);
        event(m,now,kind,m.winner,null);
        chronicle.publish(edition(m));
        if (accounts!=null && accounts.warProcessed(m.id)) accounts.rememberWarOutcome(m.id,m.save());
        history.remove(m);
        history.addFirst(m);
        trimHistory();
    }

    private void expireSettlement(long now) {
        if (now<nextSettlement || pending.isEmpty() || unreadable!=null || !land.available()) return;
        for (var m:List.copyOf(pending.values())) if (now>=m.treaty.until)
            closeSettlement(m,now,"LAPSED");
    }

    private String validate(Match m,WarSettlement.View view,Terms terms,UUID actor,boolean signing,long now) {
        if (view==null) return "unavailable";
        String check=view.check(terms);
        if (!check.equals("ok")) return check;
        UUID from=terms.from(), to=m.other(from);
        if (terms.amount()>0) {
            if (accounts==null) return "unavailable";
            if (signing || actor.equals(from)) {
                if (!accounts.canOfferPeace(from,to,terms.amount())) return "funds";
                if (diplomacy.reserveUntil(from)>now && terms.amount()>accounts.balance(from)-accounts.reserved(from))
                    return "funds";
            }
        }
        if (terms.plots().isEmpty()) return "ok";
        if (!land.canCede(from,to,terms.plots())) return "owner";
        for (var p:terms.plots()) {
            if (m.fighting()) {
                if (!m.taken.contains(p) || !to.equals(m.front.controller(p))) {
                    if (m.reparations || !view.restitution(terms) || !from.equals(m.front.controller(p))
                            || previousWar(p,from,to)==null) return "control";
                }
            } else {
                var cell=occupations.get(p);
                if (cell==null || !from.equals(cell.owner()) || !to.equals(cell.controller())
                        || cell.kind()!=Kind.STATE) return "control";
            }
        }
        return "ok";
    }

    private void transfer(Match m,long now) {
        Terms terms=m.treaty.terms;
        if (terms==null || terms.plots().isEmpty()) return;
        UUID from=terms.from(), to=m.other(from);
        land.cede(from,to,terms.plots());
        archive.record(m.id,m.treaty.closing,from,to,terms.plots());
        for (var p:terms.plots()) {
            occupations.remove(p);
            boolean returned=previousWar(p,from,to)!=null;
            cessions.computeIfAbsent(p,key->new ArrayList<>())
                    .add(new WarSettlement.Change(m.id,p,from,to,now,m.winner==null,nation(from).name,nation(to).name,false,returned));
        }
    }

    String negotiate(Command cmd,UUID actor,UUID war,long revision,Terms terms,Presence presence,long now) {
        if (!land.available() || unreadable!=null) return "unavailable";
        tick(presence,now);
        Match m=match(war);
        if (m==null) return "missing";
        if (cmd==Command.VIEW) return "ok";
        UUID own=country(actor);
        if (!(m.a.equals(own) || m.b.equals(own)) || !commander(actor,own,now)) return "permission";
        if (cmd==Command.ANNEX || cmd==Command.WAIVE) {
            if (pending.get(war)!=m || now>=m.treaty.until) return "expired";
            if (!own.equals(m.winner)) return "permission";
            if (m.revision!=revision) return "stale";
            if (cmd==Command.ANNEX) {
                if (terms==null || terms.plots().isEmpty()) return "invalid";
                String valid=validate(m,settlement(actor,war,now),terms,own,true,now);
                if (!valid.equals("ok")) return valid;
                m.treaty.terms=terms;
                transfer(m,now);
            }
            closeSettlement(m,now,cmd.name());
            return "ok";
        }
        if (!m.fighting()) return "expired";
        if (m.revision!=revision) return "stale";
        if (cmd==Command.PROPOSE) {
            String valid=validate(m,settlement(actor,war,now),terms,own,false,now);
            if (!valid.equals("ok")) return valid;
            if (own.equals(m.peaceBy) && terms.equals(m.treaty.terms)) return "invalid";
            m.peaceBy=own;
            m.treaty.terms=terms;
            event(m,now,"PEACE_OFFER",own,null);
            return "ok";
        }
        if (m.peaceBy==null || own.equals(m.peaceBy)!=(cmd==Command.WITHDRAW)) return "permission";
        if (cmd==Command.REJECT || cmd==Command.WITHDRAW) {
            m.peaceBy=null;
            m.treaty.terms=null;
            event(m,now,cmd==Command.REJECT?"PEACE_REJECT":"PEACE_WITHDRAW",own,null);
            return "ok";
        }
        if (cmd!=Command.ACCEPT) return "invalid";
        var offer=m.treaty.terms==null?new Terms(m.peaceBy,0,List.of()):m.treaty.terms;
        if (terms!=null && !terms.equals(offer)) return "stale";
        String valid=validate(m,settlement(actor,war,now),offer,own,true,now);
        if (!valid.equals("ok")) return valid;
        // Signature, end of combat, invoice, transfer and history all run on the server thread.
        if (offer.plots().size()==1 && !m.taken.contains(offer.plots().getFirst()))
            m.treaty.returnedFrom=previousWar(offer.plots().getFirst(),offer.from(),m.other(offer.from()));
        finish(m,now,"PEACE",null,own);
        transfer(m,now);
        return "ok";
    }

    private boolean participating(Match m,Presence p,UUID side,long now) {
        for(var e:p.positions(side)) if(!e.idle() && m.field.ready(e.player(),now))return true;
        return false;
    }

    private boolean present(Match m,Presence p) {
        // Dying never occupies a cell. Refusing to respawn cannot freeze the current assault,
        // but a dead player alone does not authorise starting another one or ending a pause.
        if(m.target!=null && m.field.waiting)return false;
        if(m.target!=null && m.field.unattended)return true;
        if(m.target==null && m.fighting())
            return participating(m,p,m.a,m.field.sample) && participating(m,p,m.b,m.field.sample);
        return p.online(m.a)>0 && p.online(m.b)>0 || m.phase==ATTACK && m.target!=null
                && p.online(m.turn)>0 && p.connected.contains(m.other(m.turn));
    }
    private void clearTarget(Match m) {
        m.recon.clear();
        if (m.target!=null) objectives.remove(m.target);
        m.target=null;
        m.anchor=null;
        m.turn=m.a;
        m.field.clear();
        m.heldMillis=m.sample=0;
        m.attackers=m.defenders=0;
    }
    private void finish(Match m,long now,String kind,UUID winner,UUID author) {
        if (!"PEACE".equals(kind)) m.treaty.terms=null;
        if (m.fighting() && !"CANCELLED".equals(kind)) {
            front(m);
            m.treaty.closing=m.front.settlementCells();
            UUID loser=winner==null?null:m.other(winner);
            diplomacy.ended(m.a,m.b,loser,now);
            if(kind.equals("END_ABSENCE")) {
                long losses=m.taken.stream().filter(p->loser.equals(m.front.title(p).state())).count();
                m.absentEnd=m.limited=true;
                m.damages=Math.min(Math.min(losses*2000L,10_000L),accounts.defenceBudget(loser));
            } else if (winner!=null) {
                var charge=WarCharge.losses(loser,m.b,m.front,m.taken,accounts);
                m.limited=m.b.equals(loser);
                m.fine=charge.fine();
                m.damages=charge.damages();
                m.rebuilding.putAll(charge.cities());
            }
            for (var plot:m.taken) {
                var title=m.front.title(plot);
                UUID controller=m.front.controller(plot);
                if (!m.reparations) occupations.put(plot,new Cell(plot,title.state(),controller,title.kind(),false));

            }
        }
        m.taken.clear();
        m.front=null;
        m.peaceBy=null;
        event(m,now,kind,author,m.target);
        if (reputation!=null && m.fighting()) reputation.political(this,m.a,"END",now);
        clearTarget(m);
        m.phase=FINISHED;
        if (m.dominance!=null && m.dominance.active()) m.dominance=m.dominance.issue(null);
        m.winner=winner;
        m.deadline=now;
        m.suspended=null;
        byState.remove(m.a);
        byState.remove(m.b);
        active.remove(m.id);
        history.addFirst(m);
        if(WarEpilogue.decision(kind))chronicle.publish(edition(m));
        if (!m.absentEnd && winner!=null && m.treaty.hasChoice(winner,m.other(winner),winner.equals(m.a)?m.treaty.limitB:m.treaty.limitA)) {
            m.treaty.until=now+WarSettlementRules.window();
            reserve(m);
        }
        trimHistory();
        post(m,accounts);
        if(accounts!=null) {
            long until=diplomacy.reserveUntil(m.b);
            accounts.releaseDefence(m.b,m.id,until,kind.equals("WITHDRAW"));
            accounts.expireReserves(now);
        }
    }
    private void ready(Match m,long now) {
        clearTarget(m);
        m.phase=READY;
        m.deadline=0;
        event(m,now,"READY",null,null);
    }

    private record Entry(CityPlot plot,BlockPos feet) {}
    private Entry candidate(Match m,UUID attacker,Presence p,long now) {
        // There is only one battlefield. The issuer must leave it available for a counterattack.
        if (m.dominance!=null && attacker.equals(m.dominance.issuer())) return null;
        Entry best=null;
        for (var entry:p.positions(attacker)) {
            if (entry.idle() || !m.field.ready(entry.player(),now)) continue;
            CityPlot cell=entry.plot();
            if (!m.front.target(attacker,cell)) {
                cell=null;
                for (var side:net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    var wall=WarZone.wall(entry,side);
                    if (wall!=null && m.front.target(attacker,wall)) { cell=wall; break; }
                }
                if (cell==null) continue;
                if (!entry.siege()) {
                    var approach=WarZone.feet(entry);
                    if(approach!=null && m.zone.reachable(entry,cell,approach,approach,now))p.walls.add(entry.player());
                    else p.obstructed.add(entry.player());
                    continue;
                }
            }
            var feet=WarZone.feet(entry);
            if (feet==null || !m.zone.reachable(entry,cell,feet,feet,now)) {
                p.obstructed.add(entry.player());
                continue;
            }
            if (best==null || ORDER.compare(cell,best.plot())<0
                    || cell.equals(best.plot()) && feet.compareTo(best.feet())<0) best=new Entry(cell,feet);
        }
        return best;
    }

    private void occupy(Match m, Presence p, long now) {
        if (m.target==null) {
            // One front for a small population. Simultaneous entries use a stable map order.
            Entry a=candidate(m,m.a,p,now), b=candidate(m,m.b,p,now);
            if (a==null && b==null) return;
            m.turn=b==null || a!=null && ORDER.compare(a.plot(),b.plot())<0 ? m.a : m.b;
            var entry=m.turn.equals(m.a)?a:b;
            m.target=entry.plot();
            m.anchor=entry.feet();
            objectives.add(m.target);
            m.phase=ATTACK;
            event(m,now,"TARGET",m.turn,m.target);
        }
        int previous=m.defenders;
        m.attackers=p.at(m,m.turn,now);
        m.defenders=p.at(m,m.other(m.turn),now);
        m.field.holding.clear();
        for(var e:p.positions(m.turn)) if(m.target.equals(p.counted.get(e.player())))m.field.holding.add(e.player());
        p.record(m,m.turn,now);
        p.record(m,m.other(m.turn),now);
        if (m.attackers==0) {
            event(m,now,"RESET",m.turn,m.target);
            ready(m,now);
            return;
        }
        if ((previous==0)!=(m.defenders==0))
            event(m,now,m.defenders==0?"CLEAR":"CONTEST",m.other(m.turn),m.target);

        // Only live uncontested intervals count. Neither extra players nor a stalled JVM add credit.
        if (m.defenders==0 && previous==0 && m.sample>0 && now>m.sample) {
            long before=m.heldMillis;
            m.heldMillis+=Math.min(1_000,now-m.sample);
            if (before/1000!=m.heldMillis/1000) land.cities().setDirty();
        }
        m.sample=now;
        if (m.heldMillis<=HOLD_MS) return;
        UUID attacker=m.turn, defender=m.other(attacker);
        if (!m.front.target(attacker,m.target) || !m.front.title(m.target).state().equals(title(m.target))) {
            event(m,now,"RESET",attacker,m.target);
            ready(m,now);
            return;
        }
        m.front.capture(m.target);
        front(m);
        m.score+=attacker.equals(m.a)?1:-1;
        event(m,now,"CAPTURE",attacker,m.target);
        if (m.front.count(defender)==0)
            finish(m,now,"TRIUMPH",attacker,attacker);
        else {
            ready(m,now);
            if(!participating(m,p,defender,now)) {
                m.phase=PAUSED;
                m.suspended=READY;
                m.stoppedAt=now;
                // Keep CAPTURE as the last dispatchable event for both map and sound.
            }
        }
    }

    private void advanceUltimatum(Match m,long now,long dt,boolean both) {
        var d=m.dominance;
        if (!m.fighting() || d==null || !d.active()) return;
        UUID issuer=d.issuer();
        if (!d.qualifies(issuer)) {
            m.dominance=d.issue(null);
            event(m,now,"REPULSE",m.other(issuer),null);
            return;
        }
        if (!both || (m.phase!=READY && m.phase!=ATTACK)) return;
        m.timingUltimatum=true;
        if (dt<=0) return;
        m.dominance=d.advance(dt);
        if (d.elapsed()/1000!=m.dominance.elapsed()/1000) land.cities().setDirty();
        if (m.dominance.remaining()==0)
            finish(m,now,d.blockade(issuer)?"BLOCKADE":"SUPREMACY",issuer,issuer);
    }

    void tick(Presence presence,long now) {
        if(accounts!=null) accounts.expireReserves(now);
        expireSettlement(now);
        if (active.isEmpty() || !land.available() || unreadable!=null) return;
        presence.counted.clear();
        presence.obstructed.clear();
        presence.walls.clear();
        for (var m:List.copyOf(active.values())) {
            if (nation(m.a)==null || nation(m.b)==null) {
                finish(m,now,"CANCELLED",null,null);
                continue;
            }
            if (m.phase==OFFER) {
                if (m.deadline<=now) {
                    diplomacy.refused(m.a,m.b,m.deadline-OFFER_MS,m.deadline,m.reparations);
                    finish(m,now,"EXPIRED",null,null);
                }
                continue;
            }
            if (!front(m) || m.target!=null && !m.front.target(m.turn,m.target)) {
                finish(m,now,"CANCELLED",null,null);
                continue;
            }

            var field=m.field;
            long dt=field.elapsed(now);
            // Only consecutive active samples count. Every early return breaks continuity.
            long timed=m.timingUltimatum?dt:0;
            m.timingUltimatum=false;
            boolean first=participating(m,presence,m.a,now), second=participating(m,presence,m.b,now);
            boolean changed=field.activity(m.a,first,now,dt) | field.activity(m.b,second,now,dt);
            UUID missing=first==second?null:first?m.b:m.a;
            if(changed) land.cities().setDirty();
            field.report(missing,now);

            // The first ticks after restoring a dedicated server have no roster. An empty
            // startup sample is not a departure. Check the first returning attacking force
            // against the same floor before awarding any more time.
            if (m.restoringRoster && !field.disconnected && !participating(m,presence,m.turn,now)) {
                if (m.phase==ATTACK) {
                    m.phase=PAUSED;
                    m.suspended=ATTACK;
                    m.stoppedAt=m.restoredAt>0?Math.min(m.restoredAt,now):now;
                    m.sample=0;
                    event(m,now,"PAUSE",null,m.target);
                }
                continue;
            }
            m.restoringRoster=false;
            // Grace only follows an actual network disconnect of the last counted fighter.
            int attackers=m.target==null?0:presence.at(m,m.turn,now);
            if(m.target!=null && field.disconnected) {
                if(attackers>0) field.disconnected=false;
                else {
                    m.attackers=0;
                    m.defenders=presence.at(m,m.other(m.turn),now);
                    field.offence=Math.max(0,field.offence-dt);
                    m.sample=0;
                    land.cities().setDirty();
                    if(field.offence>0 && m.defenders==0) {
                        field.report(missing,now);
                        continue;
                    }
                    field.disconnected=false;
                }
            }
            if (m.target!=null && attackers==0) {
                if (m.phase==ATTACK) {
                    presence.at(m,m.other(m.turn),now);
                    presence.record(m,m.other(m.turn),now);
                }
                event(m,now,"RESET",m.turn,m.target);
                clearTarget(m);
                if (m.phase==PAUSED) m.suspended=READY;
                else m.phase=READY;
            }
            if(m.target!=null) {
                var other=m.other(m.turn);
                // Only an already contested legal objective can proceed against an absent side.
                // A short login does not authorise a fresh assault or refill either budget.
                boolean absent=!presence.connected.contains(other) ||
                        presence.online(other)>0 && presence.positions(other).stream().noneMatch(e->field.ready(e.player(),now));
                boolean pending=field.waiting;
                field.waiting=absent && field.defence>0;
                field.unattended=absent && !field.waiting;
                if(field.waiting && pending) {
                    field.defence=Math.max(0,field.defence-dt);
                    if(dt>0)land.cities().setDirty();
                    field.waiting=field.defence>0;
                    field.unattended=!field.waiting;
                }
                field.report(missing,now);
                if(field.unattended) m.rallyUntil=0;
            }
            if (m.restoredAt>0) {
                if (m.phase==PAUSED && m.rallyUntil>0 && now-m.rallyUntil>=60_000) {
                    m.stoppedAt=m.rallyUntil;
                    m.rallyUntil=0;
                } else if (m.phase==ATTACK && now-m.restoredAt>=60_000) {
                    m.suspended=ATTACK;
                    m.phase=PAUSED;
                    m.stoppedAt=m.restoredAt;
                    m.sample=0;
                    event(m,now,"PAUSE",null,m.target);
                }
                m.restoredAt=0;
            }
            if (m.phase==PAUSED) {
                if (m.target!=null) {
                    m.attackers=presence.at(m,m.turn,now);
                    m.defenders=presence.at(m,m.other(m.turn),now);
                }
                if (m.rallyUntil>0 && now>=m.rallyUntil && !present(m,presence)) {
                    m.stoppedAt=m.rallyUntil;
                    m.rallyUntil=0;
                    land.cities().setDirty();
                }
                if (!present(m,presence)) continue;
                if (!field.unattended && m.rallyUntil==0 && now-m.stoppedAt>=60_000
                        && (m.lastRally==0 || now-m.lastRally>=600_000)) {
                    m.lastRally=now;
                    m.rallyUntil=now+PREPARE_MS;
                    event(m,now,"RALLY",null,m.target);
                    continue;
                }
                if (now<m.rallyUntil) continue;
                if (m.rallyUntil>0 && m.suspended==PREPARE) m.suspended=READY;
                m.rallyUntil=m.stoppedAt=0;
                m.phase=m.suspended;
                m.suspended=null;
                m.deadline=m.phase==PREPARE ? now+m.preparationLeft : 0;
                m.sample=0;
                event(m,now,"RESUME",null,m.target);
            }
            if (!present(m,presence)) {
                m.preparationLeft=m.phase==PREPARE ? Math.clamp(m.deadline-now,0,PREPARE_MS) : 0;
                m.suspended=m.phase;
                m.phase=PAUSED;
                m.stoppedAt=now;
                m.deadline=0;
                m.sample=0;
                if (m.target!=null) {
                    m.attackers=presence.at(m,m.turn,now);
                    m.defenders=presence.at(m,m.other(m.turn),now);
                }
                event(m,now,"PAUSE",null,m.target);
                continue;
            }
            if (m.phase==PREPARE && now>=m.deadline) ready(m,now);
            if (m.phase==READY || m.phase==ATTACK) occupy(m,presence,now);
            // A liberation on the last tick and full conquest both precede the deadline.
            advanceUltimatum(m,now,timed,first && second);
        }
    }

    WarView view(UUID actor, ResourceLocation dim, Presence presence, long now, String result) {
        return view(actor,dim,presence,now,result,null);
    }
    WarView view(UUID actor, ResourceLocation dim, Presence presence, long now, String result,UUID requestedCity) {
        if (!land.available() || unreadable!=null)
            return new WarView(dim,null,false,List.of(),List.of(),land.revision(),"unavailable",now);
        var primary=policy(actor);
        UUID actual=country(actor);
        UUID own=primary!=null && primary.city().equals(requestedCity) && primary.mayor() && !primary.neutral()
                && !busy(primary.city())?primary.city():actual;
        var neighbours=neighbours(own);
        var sides=new ArrayList<Side>();
        var battles=new ArrayList<Battle>();
        boolean commander=commander(actor,own,now);
        var offer=byState.get(own);
        var localOnline=new HashMap<UUID,Integer>();
        for(var player:presence.roster.keySet()){
            var city=land.cities().getMemberCity(player);
            if(city!=null && city.hasPrimaryMember(player) && !neutral(city.getId()))
                localOnline.merge(city.getId(),1,Integer::sum);
        }
        var parties=new ArrayList<WarParty>();
        for(var state:land.politics().all())if(state.founded)parties.add(new WarParty(state));
        for(var city:land.cities().getCities())if(land.politics().get(city.getId())==null)parties.add(new WarParty(city));
        for(var s:parties){
            long at=offer!=null && offer.phase==OFFER && s.id.equals(offer.other(own))
                    ?offer.deadline-OFFER_MS:now;
            var outgoing=diplomacy.refusals(own,s.id,at);
            var incoming=diplomacy.refusals(s.id,own,at);
            int players=presence.online(s.id);
            if(s.municipal && !byState.containsKey(parent(s.id)))players=localOnline.getOrDefault(s.id,0);
            sides.add(new Side(s.id,s.name,s.color,WarFront.titles(land,s).size(),players,
                    neighbours.contains(s.id),busy(s.id),
                    s.municipal?0:land.marks(s.id).size(),peaceful(s.id),outgoing.count(),incoming.count(),retry(own,s.id,at),
                    truce(own,s.id),recovery(s.id),outgoing.count()==2 && outgoing.cashOnly(),s.municipal,
                    s.municipal?parent(s.id):null));
        }
        for (var m:active.values()) {
            if (m.fighting() && nation(m.a)!=null && nation(m.b)!=null && !front(m))
                return new WarView(dim,null,false,List.of(),List.of(),land.revision(),"unavailable",now);
            Quote quote=commander && m.fighting() && byState.get(own)==m && m.front!=null?quote(m,own):null;
            battles.add(m.view(dim,accounts).withQuote(quote,m.treaty.negotiated()));
        }
        for (var m:history) battles.add(m.view(dim,accounts).withQuote(null,m.treaty.negotiated()));
        var held=occupations.values().stream().filter(c->c.plot().dimension().equals(dim) && occupied(c.plot()))
                .sorted(Comparator.comparing(Cell::plot)).toList();
        return new WarView(dim,own,commander,sides,battles,land.revision(),result,now,
                held,accounts==null || own==null ? 0 : accounts.debt(own),policy(actor));
    }

    void saveInto(CompoundTag parent) {
        if (unreadable!=null) { parent.put("Wars",unreadable.copy()); return; }
        if (empty()) return;
        var data=new CompoundTag();
        data.putInt("Version",6);
        diplomacy.save(data);
        data.put("Occupation",WarCodec.layer(occupations.values()));
        var changes=new ListTag();
        for (var chain:cessions.values()) for (var change:chain) changes.add(WarSettlement.write(change));
        data.put("Cessions",changes);
        archive.save(data);
        chronicle.save(data);
        var bills=new ListTag();
        for (var bill:deferred.values()) bills.add(bill.save());
        data.put("Invoices",bills);
        var list=new ListTag();
        for (var m:active.values()) list.add(m.save());
        for (var m:history) list.add(m.save());
        data.put("Battles",list);
        parent.put("Wars",data);
    }

    void restore(Tag raw) {
        if (raw==null) return;
        try {
            if (!(raw instanceof CompoundTag data) || data.getInt("Version")<1 || data.getInt("Version")>6
                    || !(data.get("Battles") instanceof ListTag list)
                    || list.size()>AllianceBook.MAX_ALLIANCES/2+HISTORY)
                throw new IllegalArgumentException("Invalid war data");
            if (data.getInt("Version")>=4 && (!data.contains("CityPolicies") || !data.contains("Refusals")))
                throw new IllegalArgumentException("Missing diplomacy");
            if (data.getInt("Version")>=5 && (!data.contains("Truces") || !data.contains("Recovery")))
                throw new IllegalArgumentException("Missing truce data");
            diplomacy.load(data);
            archive.restore(data);
            chronicle.restore(data);
            for (Cell cell:WarCodec.layer(data.getList("Occupation",Tag.TAG_COMPOUND))) {
                if (cell.eligible() || cell.owner().equals(cell.controller())
                        || occupations.putIfAbsent(cell.plot(),cell)!=null)
                    throw new IllegalArgumentException("Invalid postwar occupation");
            }
            if (data.getInt("Version")>=3) {
                if (!(data.get("Cessions") instanceof ListTag changes))
                    throw new IllegalArgumentException("Missing cessions");
                var delivered=new HashMap<UUID,Set<CityPlot>>();
                for (Tag item:changes) {
                    var change=WarSettlement.readChange((CompoundTag)item);
                    var plots=delivered.computeIfAbsent(change.war(),key->new HashSet<>());
                    if (!plots.add(change.plot()) || plots.size()>WarSettlement.MAX_PLOTS)
                        throw new IllegalArgumentException("Repeated cession");
                    cessions.computeIfAbsent(change.plot(),key->new ArrayList<>()).add(change);
                }
            }
            var ids=new HashSet<UUID>();
            if (data.contains("Invoices")) {
                if (!(data.get("Invoices") instanceof ListTag invoices))
                    throw new IllegalArgumentException("Invalid war invoices");
                for (Tag item:invoices) {
                    var bill=WarInvoice.load((CompoundTag)item);
                    if (!ids.add(bill.id())) throw new IllegalArgumentException("Duplicate war invoice");
                    deferred.put(bill.id(),bill);
                }
            }
            for (Tag entry:list) {
                Match m=new Match((CompoundTag)entry);
                if(data.getInt("Version")>=6 && m.fighting() && !((CompoundTag)entry).contains("Continuity",Tag.TAG_COMPOUND))
                    throw new IllegalArgumentException("Missing assault continuity");
                if (!ids.add(m.id)) throw new IllegalArgumentException("Duplicate war");
                if (m.phase==FINISHED) {
                    if (m.treaty.terms!=null) {
                        var terms=m.treaty.terms;
                        if(m.treaty.returnedFrom!=null) {
                            var chain=cessions.getOrDefault(terms.plots().getFirst(),List.of());
                            boolean verified=false;
                            for(int i=1;i<chain.size();i++) if(chain.get(i).war().equals(m.id)) {
                                var prior=chain.get(i-1);
                                verified=chain.get(i).returned() && !prior.relinquished() && prior.war().equals(m.treaty.returnedFrom)
                                        && prior.to().equals(terms.from()) && prior.from().equals(m.other(terms.from()));
                            }
                            if(m.reparations || !verified) throw new IllegalArgumentException("Unverified restitution");
                        }
                        for (var plot:terms.plots()) {
                            boolean found=cessions.getOrDefault(plot,List.of()).stream()
                                    .anyMatch(c->c.war().equals(m.id) && c.from().equals(terms.from())
                                            && c.to().equals(m.other(terms.from())) && c.peace()==(m.winner==null));
                            if (!found) throw new IllegalArgumentException("Missing cession history");
                        }
                        if(!terms.plots().isEmpty()) archive.record(m.id,m.treaty.closing,
                                terms.from(),m.other(terms.from()),terms.plots());
                    }
                    if (data.getInt("Version")<5 && !m.treaty.closing.isEmpty())
                        diplomacy.ended(m.a,m.b,m.winner==null?null:m.other(m.winner),m.deadline);
                    history.addLast(m);
                    if(!chronicle.contains(m.id))chronicleImport=true;
                    if (m.treaty.until>0) reserve(m);
                } else {
                    if (reserved.contains(m.a) || reserved.contains(m.b))
                        throw new IllegalArgumentException("Combat during settlement");
                    register(m);
                }
            }
            importChronicle();
        } catch (RuntimeException bad) {
            preserve(raw,bad);
        }
    }

    private void preserve(Tag raw,RuntimeException bad) {
        diplomacy=new WarDiplomacy();
        active.clear();
        objectives.clear();
        byState.clear();
        history.clear();
        cessions.clear();
        archive.clear();
        chronicle=new WarChronicle();
        pending.clear();
        nextSettlement=Long.MAX_VALUE;
        deferred.clear();
        reserved.clear();
        occupations.clear();
        unreadable=raw==null?new CompoundTag():raw.copy();
        com.mojang.logging.LogUtils.getLogger().error("Preserving unreadable war data. Border changes disabled.",bad);
    }
}
