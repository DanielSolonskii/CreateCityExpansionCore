package com.example.examplemod.city;

import com.example.examplemod.alliance.*;
import com.example.examplemod.network.StateLandRequestPayload;
import com.example.examplemod.network.WarNetwork;
import com.example.examplemod.territory.LandGuard;
import com.example.examplemod.city.WarView.*;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import com.example.examplemod.estate.Estate;
import com.example.examplemod.economy.EconomyManager;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import static com.example.examplemod.city.WarView.Action.*;
import static com.example.examplemod.city.WarView.Phase.*;

/** Two real states and a moving, server-authored roster. Synthetic time never skips permission checks. */
public final class WarCheck {
    private static final ResourceLocation DIM=Level.OVERWORLD.location();
    private final AllianceBook politics;
    private final City west, east;
    private final UUID a,b,extra=UUID.randomUUID();
    private final int base;
    private CityManager cities;
    private WarBook wars;
    private final EconomyManager ledger=new EconomyManager();
    private WarBook.Presence online;
    private long now=System.currentTimeMillis();
    private int checks;

    private WarCheck(CityManager manager, AllianceBook politics, int base) {
        this.cities=manager;
        this.base=base;
        this.politics=politics;
        manager.attachPolitics(politics);
        wars=manager.stateLand().wars();
        wars.accounting(ledger.states());
        west=city("Westward",0);
        west.addMember(extra);
        east=city("Eastward",7);
        a=found(west,city("Bay",-8));
        b=found(east,city("Grove",14));
        check(mark(west,false,-1,1,2).equals("claimed") && mark(east,false,3,4,5,6).equals("claimed"),"state border fixture");
        players(1,6);
    }
    private void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }
    private CityPlot cell(int x) { return new CityPlot(DIM,base+x,base); }
    private BlockPos pos(int x) { return new BlockPos(cell(x).centerX(),70,cell(x).centerZ()); }
    private City city(String name,int x) { return cities.createCity(name,UUID.randomUUID(),DIM,pos(x)); }
    private String political(City city,UUID id,AllianceBook.Action action,UUID target) {
        var all=AllianceService.directory(cities);
        var command=new AllianceBook.Command(UUID.randomUUID(),action,id,target,id==null?0:politics.get(id).revision,
                action==AllianceBook.Action.CREATE?city.getName():"Charter","",0xDEB967,0);
        return politics.apply(command,city.getOwner(),all.get(city.getId()),all,"Mayor",now);
    }
    private UUID found(City first,City second) {
        check("created".equals(political(first,null,AllianceBook.Action.CREATE,null)),"create");
        var state=politics.city(first.getId());
        political(first,state.id,AllianceBook.Action.INVITE,second.getId());
        political(second,state.id,AllianceBook.Action.ACCEPT,null);
        political(first,state.id,AllianceBook.Action.FOUND,first.getId());
        political(second,state.id,AllianceBook.Action.YES,state.proposals.keySet().iterator().next());
        check(state.founded,"founded");
        return state.id;
    }

    private String mark(City city,boolean release,int... cells) {
        var land=cities.stateLand();
        return land.request(city.getOwner(),new StateLandRequestPayload(release?StateLandRequestPayload.Action.RELEASE
                :StateLandRequestPayload.Action.CLAIM,DIM,politics.city(city.getId()).id,land.revision(),
                Arrays.stream(cells).mapToObj(this::cell).toList()),p->true).result();
    }
    private WarBook.Position unit(City city,int x) { return new WarBook.Position(city.getOwner(),cell(x)); }
    private void players(int x,int y) { online=wars.new Presence(List.of(unit(west,x),unit(east,y))); }
    private void advance(long millis) {
        while (millis>0) {
            long step=Math.min(1000,millis);
            wars.tick(online,now+=step);
            millis-=step;
        }
    }
    private WarView view() { return wars.view(west.getOwner(),DIM,online,now,"view"); }
    private Battle battle() { return view().mine(); }
    private void command(Action action,UUID actor,String expected) {
        var m=battle();
        String result=wars.action(action,actor,DIM,m==null?null:m.id(),m==null?0:m.revision(),b,online,now);
        check(result.equals(expected),action+" expected "+expected+", got "+result);
    }
    private void start() {
        command(DECLARE,extra,"permission");
        command(DECLARE,west.getOwner(),"ok");
        check(battle().phase()==OFFER && !wars.locked(a),"proposal cannot affect terrain");
        command(ACCEPT,west.getOwner(),"permission");
        online=wars.new Presence(List.of(unit(west,1)));
        command(ACCEPT,east.getOwner(),"offline");
        players(1,6);
        command(ACCEPT,east.getOwner(),"ok");
        check(wars.locked(a) && wars.locked(b) && battle().battleEnds()==0,"war has no time limit");
        check("war".equals(mark(west,true,2)) && "war".equals(mark(east,false,8)),"cannot repaint front");
        check("war".equals(political(east,b,AllianceBook.Action.LEAVE,null)),"cannot leave to evade war");
        check("war".equals(political(west,a,AllianceBook.Action.DISSOLVE,null)),"cannot dissolve to evade war");
        players(3,6);
        advance(WarBook.PREPARE_MS-1);
        check(battle().phase()==PREPARE && battle().target()==null,"preparation cannot bank time");
        players(1,6);
        advance(1);
        check(battle().phase()==READY,"both sides can now enter");
    }

    private void capture(int x) {
        players(x,10);
        wars.tick(online,now);
        check(cell(x).equals(battle().target()),"auto target "+x);
        advance(180_000);
        check(control(cell(x)).equals(b) && battle().heldMillis()==180_000,
                "three minutes exactly is not longer than three minutes");
        advance(50);
        check(control(cell(x)).equals(a) && !cities.isPlotFree(cell(x)) && !wars.contested(DIM,pos(x)),
                "single transfer of control");
    }

    private UUID control(CityPlot plot) {
        var state=wars.view(west.getOwner(),plot.dimension(),online,now,"view");
        return (state.mine().phase()==FINISHED ? state.occupations() : state.mine().cells())
                .stream().filter(c->c.plot().equals(plot)).findFirst().orElseThrow().controller();
    }

    private void fundDefence(long amount) {
        try {
            var config=Class.forName("com.example.examplemod.economy.BankCheck").getDeclaredMethod("config");
            config.setAccessible(true);
            config.invoke(null);
        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
        check(ledger.adminSetTreasury(east.getId(),amount),"seed defence test");
        check(ledger.states().transfer(UUID.randomUUID(),b,east.getId(),amount,true),"fund defence");
    }

    private void armistice() {
        var third=city("Third",8);
        var c=found(third,city("ThirdBay",39));
        fundDefence(10_003);
        command(REPARATIONS,west.getOwner(),"ok");
        command(ACCEPT,east.getOwner(),"ok");
        advance(WarBook.PREPARE_MS);
        for(int i=3;i<=7;i++) capture(i);
        var bid=wars.view(east.getOwner(),DIM,online,now,"view").mine();
        check(bid.quote().equals(new Quote(2000,10003,0,21000)),"20% cap incl restoration, whole credits");
        check("stale".equals(wars.action(SURRENDER,east.getOwner(),DIM,bid.id(),bid.revision(),null,online,now,21000,10003)),
                "uncapped quote rejected");
        var before=cities.save(new CompoundTag(),null);
        command(SURRENDER,east.getOwner(),"ok");
        var result=battle();
        check(result.damages()+result.fine()+result.restoration()==2000 && result.restoration()==95
                && ledger.states().balance(b)==8003 && ledger.states().balance(a)==1905
                && ledger.treasury(east.getId())==95 && ledger.states().debt(b)==0,"proportional settlement without debt");
        // Crash after the economy file was saved. Recover the decision and the original dates.
        cities=CityManager.load(before,null);
        cities.attachPolitics(politics);
        wars=cities.stateLand().wars();
        wars.accounting(ledger.states());
        players(1,6);
        long end=now;
        restartMap();
        check(view().equals(WarCodec.decode(WarCodec.encode(view()))) && view().side(b).truceUntil()==end+7*WarBook.OFFER_MS
                && view().side(b).recoveryUntil()==end+3*WarBook.OFFER_MS && ledger.states().balance(b)==8003,
                "timers survive receipt recovery, reload and payload");
        command(DECLARE,west.getOwner(),"truce");
        check(wars.action(REPARATIONS,east.getOwner(),DIM,null,0,a,online,now).equals("truce"),"reverse direction");
        now=end+WarDiplomacy.RECOVERY_MS-1;
        check(wars.action(DECLARE,third.getOwner(),DIM,null,0,b,online,now).equals("recovering"),"third party blocked");
        check(wars.action(REPARATIONS,east.getOwner(),DIM,null,0,c,online,now).equals("recovering"),"loser cannot attack");
        now++;
        check(wars.action(DECLARE,third.getOwner(),DIM,null,0,b,online,now).equals("ok"),"third party allowed at 72h");
        var offer=wars.view(third.getOwner(),DIM,online,now,"view").mine();
        check(wars.action(ACCEPT,east.getOwner(),DIM,offer.id(),offer.revision(),null,online,now-1).equals("recovering"),
                "recheck protection on acceptance of an outstanding offer");
        check(wars.action(WITHDRAW,third.getOwner(),DIM,offer.id(),offer.revision(),null,online,now).equals("ok"),"withdraw");
        now=end+WarDiplomacy.TRUCE_MS-1;
        command(REPARATIONS,west.getOwner(),"truce");
        now++;
        command(REPARATIONS,west.getOwner(),"ok");
        now--;
        command(ACCEPT,east.getOwner(),"truce");
        now++;
        command(ACCEPT,east.getOwner(),"ok");
        command(SURRENDER,west.getOwner(),"ok");
        check(ledger.states().debt(a)==8095 && battle().fine()==10000 && view().side(a).recoveryUntil()>now,
                "initiator owes full tariff");
        var old=new EconomyManager();
        var zero=new WarInvoice(result.id(),b,a,1905,Map.of(east.getId(),95L),true);
        WarInvoice.load(zero.save()).deliver(old.states());
        check(old.states().warProcessed(result.id()) && old.states().debt(b)==0,"no IOU on cash-only replay");
        System.out.println("PASS: "+checks+" checks including truce, recovery, defence budget and receipts");
    }

    private void scenario() {
        fundDefence(135000);
        var remote=new CityPlot(Level.NETHER.location(),base+3,base);
        var estate=new Estate(UUID.randomUUID(),east.getId(),"Port",remote.dimension(),pos(3),1,Set.of(remote));
        check(cities.estates().reserve(estate,east.getOwner()).name().equals("OK"),"remote estate fixture");
        start();
        check(!cities.estates().release(estate.id(),east.getOwner()),"cannot erase a front");
        check(cities.claimPlot(east,cell(8),east.getOwner())==CityClaimResult.NO_PERMISSION,"no war expansion");
        check(battle().controlledB()==7 && battle().cells().size()==11,"global counts, local map");
        players(4,6);
        advance(5_000);
        check(battle().target()==null,"cannot jump over frontier");
        players(7,6);
        advance(1_000);
        check(battle().target()==null && cities.getProtectionCityAt(cell(7))==east,"no skipping the frontier");
        online=wars.new Presence(List.of(unit(west,1),unit(east,6),
                new WarBook.Position(extra,new CityPlot(Level.NETHER.location(),base+4,base)),
                new WarBook.Position(UUID.randomUUID(),cell(3))));
        advance(1_000);
        check(battle().target()==null,"wrong dimension and unaligned guest ignored");
        online=wars.new Presence(List.of(unit(west,3),unit(east,6),new WarBook.Position(extra,cell(3)),unit(west,3)));
        wars.tick(online,now);
        advance(40_000);
        check(battle().attackers()==2 && battle().heldMillis()==40_000 && wars.contested(DIM,pos(3)),
                "two residents progress at the rate of one, duplicate ignored");
        players(3,3);
        advance(70_000);
        check(battle().heldMillis()==40_000 && battle().defenders()==1,"defender freezes instead of resetting");
        players(3,6);
        wars.tick(online,now);
        advance(10_000);
        check(battle().heldMillis()==50_000,"uncontested progress resumes");
        players(2,6);
        advance(1);
        check(battle().phase()==READY && battle().heldMillis()==0 && !wars.contested(DIM,pos(3)),"last attacker leaving clears");
        players(3,6);
        wars.tick(online,now);
        advance(15_000);
        online=wars.new Presence(List.of(unit(west,3)));
        advance(30_000);
        check(battle().phase()==PAUSED && battle().heldMillis()==15_000,"no unattended capture");
        players(3,6);
        wars.tick(online,now);
        check(battle().phase()==ATTACK && battle().heldMillis()==15_000,"resume after defender reconnect");
        online=wars.new Presence(List.of(unit(east,6)));
        advance(1);
        check(battle().phase()==PAUSED && battle().target()==null && battle().heldMillis()==0,
                "disconnecting attacker cannot save progress");
        players(1,6);
        advance(1);
        long oldRevision=cities.stateLand().revision();
        capture(3);
        check(cities.stateLand().revision()==oldRevision && battle().score()==1
                && b.equals(cities.stateLand().owner(cell(3))) && cities.territoryAt(cell(3)).isWilderness(),
                "occupation never grants private rights or repaints legal borders");
        players(1,3);
        wars.tick(online,now);
        advance(180_001);
        check(control(cell(3)).equals(b) && battle().score()==0,
                "defenders can retake land with no assigned turn");
        capture(3);
        players(4,6);
        wars.tick(online,now);
        advance(10_000);
        roundTrip();
        players(4,6);
        wars.tick(online,now);
        advance(170_001);
        check(battle().score()==2,"progress persists without offline credit");
        capture(5);
        check(battle().phase()==READY && battle().controlledB()==4,"three net cells cannot win");
        capture(6);
        check(battle().phase()==READY && battle().controlledB()==3,"last state mark is not victory");
        capture(7);
        check(cities.getProtectionCityAt(cell(7)).getId().equals(east.getId()),"city keeps legal ownership");
        capture(14);
        check(battle().phase()==READY && battle().controlledB()==1,"detached estate still matters");
        online=wars.new Presence(List.of(new WarBook.Position(west.getOwner(),remote),unit(east,10)));
        wars.tick(online,now);
        check(remote.equals(battle().target()),"cross-world target");
        check(view().equals(WarCodec.decode(WarCodec.encode(view()))),"remote target and time on map");
        advance(180_001);
        check(battle().phase()==FINISHED && a.equals(battle().winner()) && !wars.locked(b)
                && battle().log().getFirst().kind().equals("TRIUMPH"),"victory on final holding");
        check(control(remote).equals(a) && cities.estates().at(remote).id().equals(estate.id()),"estate title intact");
        check(battle().damages()==14_000 && battle().fine()==10_000 && battle().restoration()==3_000
                && ledger.states().balance(b)==108000 && ledger.states().debt(b)==0 && battle().debt()==0,"only final unique losses invoiced");
        check(battle().log().stream().anyMatch(e->e.kind().equals("CAPTURE")),"capture history");
        check("war".equals(mark(east,true,5)),"occupation cannot be erased by unmarking");
        check("war".equals(mark(west,true,1)),"victory preserves borders until a choice");
        check("ok".equals(wars.negotiate(WarSettlement.Command.WAIVE,west.getOwner(),battle().id(),
                battle().revision(),null,online,now)),"voluntary waiver");
        check("released".equals(mark(west,true,1)),"political lock removed for free marks");
        var snapshot=cities.save(new CompoundTag(),null);
        cities=CityManager.load(snapshot.copy(),null);
        cities.attachPolitics(politics);
        wars=cities.stateLand().wars();
        wars.accounting(ledger.states());
        players(1,6);
        check(ledger.states().balance(b)==108000 && control(remote).equals(a) && control(cell(7)).equals(a),
                "occupation persists and invoice delivery is idempotent");
        check(view().equals(WarCodec.decode(WarCodec.encode(view()))),"history, debt and occupations map round trip");
        command(DECLARE,east.getOwner(),"invalid");
        command(DECLARE,west.getOwner(),"truce");
        check("ok".equals(wars.action(NEUTRALIZE,east.getOwner(),DIM,east.getId(),0,null,online,now)),
                "post-war policy remains available");
        restartMap();
        check(wars.occupied(cell(7)) && wars.occupied(remote) && wars.country(east.getOwner())==null,
                "neutrality cannot erase military control over a city or its estate");
        now+=WarDiplomacy.TRUCE_MS;
        check("ok".equals(wars.action(MOBILIZE,east.getOwner(),DIM,east.getId(),now,null,online,now)),
                "policy expires independently of the truce");
        players(1,6); // Rebuild the server roster after changing city participation.
        command(DECLARE,west.getOwner(),"ok");
        check(view().occupations().size()==6,"unaccepted offer cannot free occupied plots");
        command(ACCEPT,east.getOwner(),"ok");
        check(view().occupations().isEmpty() && control(remote).equals(b),"fresh front on rematch");
    }

    private void roundTrip() {
        var before=view();
        var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            var packet=new WarNetwork.State(91,false,before);
            WarNetwork.State.CODEC.encode(buffer,packet);
            check(packet.equals(WarNetwork.State.CODEC.decode(buffer)) && !buffer.isReadable(),"map packet round trip");
            var request=new WarNetwork.Request(93,DIM,SURRENDER,battle().id(),battle().revision(),null);
            WarNetwork.Request.CODEC.encode(buffer,request);
            check(request.equals(WarNetwork.Request.CODEC.decode(buffer)) && !buffer.isReadable(),"commands round trip");
        } finally { buffer.release(); }

        var saved=cities.save(new CompoundTag(),null);
        var damaged=saved.copy();
        var war=damaged.getCompound("StateLand").getCompound("Wars").getList("Battles",10).getCompound(0);
        war.getList("Taken",10).getCompound(0).putLong("Pos",cell(1000).packedXZ());
        var missing=CityManager.load(damaged,null);
        missing.attachPolitics(politics);
        var orphan=missing.stateLand().wars();
        orphan.tick(orphan.new Presence(List.of(unit(east,6),unit(west,4))),now);
        check(!orphan.live() && !orphan.locked(a),"missing plot cancels safely without billing");
        cities=CityManager.load(saved.copy(),null);
        cities.attachPolitics(politics);
        wars=cities.stateLand().wars();
        wars.accounting(ledger.states());
        players(4,6);
        now+=5_000;
        wars.tick(online,now);
        check(battle().heldMillis()==before.mine().heldMillis() && wars.contested(DIM,pos(4))
                && control(cell(3)).equals(a),"restart preserves occupation and timer together");
        saved.getCompound("StateLand").getCompound("Wars").putInt("Version",100);
        var bad=CityManager.load(saved.copy(),null);
        var raw=bad.save(new CompoundTag(),null);
        check(raw.getCompound("StateLand").get("Wars").equals(saved.getCompound("StateLand").get("Wars"))
                && bad.stateLand().wars().locked(a),"future save version preserved");
    }

    private void timeout() {
        command(DECLARE,west.getOwner(),"ok");
        command(DECLINE,east.getOwner(),"ok");
        check(battle().phase()==FINISHED && !wars.locked(a),"decline");
        command(DECLARE,west.getOwner(),"cooldown");
        now+=WarBook.OFFER_MS;
        command(DECLARE,west.getOwner(),"ok");
        command(WITHDRAW,west.getOwner(),"ok");
        command(DECLARE,west.getOwner(),"cooldown");
        now+=WarBook.OFFER_MS;
        command(DECLARE,west.getOwner(),"ok");
        command(DECLINE,east.getOwner(),"ok");
        now+=WarBook.OFFER_MS;
        command(DECLARE,west.getOwner(),"ok");
        wars.tick(online,now+=WarBook.OFFER_MS);
        check(battle().phase()==FINISHED && !wars.live() && view().side(b).refusals()==2,"timeout counts, withdrawal does not");
        now+=WarBook.OFFER_MS;
        command(DECLARE,west.getOwner(),"ok");
        check(battle().phase()==PREPARE,"third bypasses offer");
        command(PEACE_OFFER,west.getOwner(),"ok");
        command(PEACE_ACCEPT,east.getOwner(),"ok");
        command(DECLARE,west.getOwner(),"truce");
        check(view().side(b).recoveryUntil()==0,"no loser after white peace");
        now+=WarDiplomacy.TRUCE_MS;
        start();
        var m=battle();
        check("stale".equals(wars.action(SURRENDER,west.getOwner(),DIM,m.id(),m.revision()-1,null,online,now)),
                "stale command rejected");
        command(SURRENDER,extra,"permission");
        online=wars.new Presence(List.of(unit(east,6)));
        advance(1);
        var paused=cities.save(new CompoundTag(),null);
        cities=CityManager.load(paused,null);
        cities.attachPolitics(politics);
        wars=cities.stateLand().wars();
        wars.accounting(ledger.states());
        online=wars.new Presence(List.of(unit(east,6)));
        wars.tick(online,now+=30L*86_400_000);
        check(battle().phase()==PAUSED && battle().winner()==null && wars.locked(b),"indefinite pause");
        players(1,6);
        advance(1);
        wars.tick(online,now+=30L*86_400_000);
        check(battle().phase()==READY,"no war timeout");
        capture(3);
        command(PEACE_OFFER,west.getOwner(),"ok");
        command(PEACE_ACCEPT,west.getOwner(),"permission");
        command(PEACE_REJECT,east.getOwner(),"ok");
        command(PEACE_OFFER,west.getOwner(),"ok");
        command(PEACE_WITHDRAW,west.getOwner(),"ok");
        command(PEACE_OFFER,east.getOwner(),"ok");
        command(PEACE_ACCEPT,west.getOwner(),"ok");
        check(battle().phase()==FINISHED && battle().winner()==null && control(cell(3)).equals(a)
                && !ledger.states().warProcessed(battle().id()),"mutual peace, no charges, control retained");
    }

    private void restartMap() {
        cities=CityManager.load(cities.save(new CompoundTag(),null).copy(),null);
        cities.attachPolitics(politics);
        wars=cities.stateLand().wars();
        wars.accounting(ledger.states());
        players(1,6);
    }

    private static EconomyManager restartEconomy(CompoundTag snapshot) {
        try {
            var load=EconomyManager.class.getDeclaredMethod("load",CompoundTag.class,
                    net.minecraft.core.HolderLookup.Provider.class);
            load.setAccessible(true);
            return (EconomyManager)load.invoke(null,snapshot.copy(),null);
        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
    }

    /** Simulate a crash after only one SavedData file has reached disk. */
    private void verifyAsymmetricSaves(CompoundTag political,CompoundTag money) {
        for (int pass=0;pass<2;pass++) {
            var manager=CityManager.load(political.copy(),null);
            manager.attachPolitics(politics);
            var polity=manager.stateLand().wars();
            var restored=restartEconomy(money);
            polity.accounting(restored.states());
            check(!polity.live() && !polity.isWartime(west.getOwner())
                    && a.equals(manager.stateLand().owner(cell(3)))
                    && polity.transfers(cell(3)).size()==1 && !polity.occupied(cell(3)),
                    "one signed cession when only one file was current");
            check(restored.states().balance(b)==550 && restored.states().balance(a)==450 && restored.states().debt(b)==0,
                    "one cash payment when only one file was current");
            political=manager.save(new CompoundTag(),null);
            money=restored.save(new CompoundTag(),null);
        }
    }

    private String offer(WarSettlement.Command command,UUID actor,WarSettlement.Terms terms) {
        var m=battle();
        return wars.negotiate(command,actor,m.id(),m.revision(),terms,online,now);
    }

    private void settlement(boolean timeout) {
        start();
        capture(3);
        capture(4);
        var ruler=east.getOwner();
        var bid=wars.view(ruler,DIM,online,now,"view").mine();
        check(bid.quote().equals(new Quote(0,0,0,14000)),"empty defending treasury");
        check(wars.view(extra,DIM,online,now,"view").mine().quote()==null,"rank and file cannot read funds");
        check("stale".equals(wars.action(SURRENDER,ruler,DIM,bid.id(),bid.revision(),null,online,now,0,1)),
                "changed balance invalidates confirmation");
        check("ok".equals(wars.action(SURRENDER,ruler,DIM,bid.id(),bid.revision(),null,online,now,0,0)),
                "exact surrender confirmation");
        var hero=west.getOwner();
        var result=wars.settlement(hero,bid.id(),now);
        check(result.until()==now+86_400_000 && result.limit(b)==1 && !wars.locked(a) && wars.frozen(b)
                && !wars.isWartime(hero),"combat ends, border selection opens");
        var right=new WarSettlement.Terms(b,0,List.of(cell(3)));
        check(result.equals(WarSettlement.read(WarSettlement.write(result))),"all-dimension treaty snapshot");
        command(DECLARE,hero,"busy");
        restartMap();
        check(result.equals(wars.settlement(hero,bid.id(),now)),"frozen settlement after restart");
        if (timeout) {
            now=result.until();
            check(offer(WarSettlement.Command.ANNEX,hero,right).equals("expired")
                    && !wars.frozen(b) && wars.transfers(cell(3)).isEmpty()
                    && cities.stateLand().owner(cell(3)).equals(b) && control(cell(3)).equals(a),"expiry keeps only control");
            restartMap();
            check(!wars.frozen(a) && !wars.live() && ledger.states().debt(b)==0,"deadline did not post twice");
            return;
        }
        check(offer(WarSettlement.Command.ANNEX,ruler,right).equals("permission"),"loser cannot decide");
        check(offer(WarSettlement.Command.WAIVE,extra,null).equals("permission"),"officer role required");
        check(offer(WarSettlement.Command.ANNEX,hero,new WarSettlement.Terms(b,0,List.of(cell(4)))).equals("detached"),
                "no leapfrogging");
        check(offer(WarSettlement.Command.ANNEX,hero,new WarSettlement.Terms(b,0,List.of(cell(3),cell(4)))).equals("limit"),
                "quota enforced");
        long revision=cities.stateLand().revision();
        check(offer(WarSettlement.Command.ANNEX,hero,right).equals("ok")
                && cities.stateLand().revision()==revision+1 && cities.stateLand().owner(cell(3)).equals(a)
                && !wars.occupied(cell(3)) && wars.occupied(cell(4)),"transfer only selected cell");
        check(offer(WarSettlement.Command.ANNEX,hero,right).equals("expired"),"replay rejected");
        restartMap();
        var change=wars.transfers(cell(3)).getFirst();
        check(change.from().equals(b) && change.to().equals(a) && !change.peace()
                && change.fromName().equals(politics.get(b).name) && change.toName().equals(politics.get(a).name)
                && WarSettlement.readChange(WarSettlement.write(change)).equals(change),"cession provenance");
        check(ledger.states().debt(b)==0 && wars.transfers(cell(3)).size()==1,"single invoice and title");
        now+=WarDiplomacy.TRUCE_MS;
        command(DECLARE,hero,"ok");
        command(ACCEPT,ruler,"ok");
        advance(WarBook.PREPARE_MS);
        check(control(cell(3)).equals(a) && control(cell(4)).equals(b),"rematch preserves cession but clears occupation");
        players(1,3);
        wars.tick(online,now);
        advance(180_001);
        check(control(cell(3)).equals(b),"revenge possible on new frontier");
        command(SURRENDER,hero,"ok");
        var back=new WarSettlement.Terms(a,0,List.of(cell(3)));
        check(offer(WarSettlement.Command.ANNEX,ruler,back).equals("ok"),"former owner recovered title");
        restartMap();
        check(cities.stateLand().owner(cell(3)).equals(b) && wars.transfers(cell(3)).size()==2
                && wars.transfers(cell(3)).getFirst().to().equals(b),"two wars retained in chronological chain");
    }

    private void negotiations() {
        start();
        capture(3);
        players(4,6);
        advance(2000);
        var leader=west.getOwner();
        var other=east.getOwner();
        var proposal=new WarSettlement.Terms(b,600,List.of(cell(3)));
        check("ok".equals(offer(WarSettlement.Command.PROPOSE,leader,proposal)),"demand a mixed peace");
        var old=battle();
        for (int i=0;i<12;i++) {
            players(4,4);
            advance(1000);
            players(4,6);
            advance(1000);
        }
        check(old.revision()==battle().revision() && battle().log().stream().anyMatch(e->e.kind().equals("CAPTURE")),
                "24 tactical transitions preserve signature and history");
        check("funds".equals(offer(WarSettlement.Command.ACCEPT,other,proposal)) && wars.locked(b)
                && cities.stateLand().owner(cell(3)).equals(b),"unfunded peace cannot transfer land");
        // The JVM-only harness does not boot NeoForge's server configuration.
        try {
            var config=Class.forName("com.example.examplemod.economy.BankCheck").getDeclaredMethod("config");
            config.setAccessible(true);
            config.invoke(null);
        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
        check(ledger.adminSetTreasury(east.getId(),1000),"seed test city treasury");
        check(ledger.states().transfer(UUID.randomUUID(),b,east.getId(),1000,true),"fund state with existing city funds");
        command(PEACE_ACCEPT,other,"stale");
        var counter=new WarSettlement.Terms(b,450,List.of(cell(3)));
        check("ok".equals(offer(WarSettlement.Command.PROPOSE,other,counter)),"counteroffer");
        check("stale".equals(wars.negotiate(WarSettlement.Command.ACCEPT,leader,old.id(),old.revision(),
                proposal,online,now)),"old signature invalid");
        check("stale".equals(offer(WarSettlement.Command.ACCEPT,leader,proposal)),"changed details need re-confirmation");
        check("permission".equals(offer(WarSettlement.Command.ACCEPT,other,counter)),"no self-signing");
        restartMap();
        check(wars.settlement(leader,old.id(),now).terms().equals(counter),"negotiation survives restart");
        var oldMap=cities.save(new CompoundTag(),null);
        var oldMoney=ledger.save(new CompoundTag(),null);
        check("ok".equals(offer(WarSettlement.Command.ACCEPT,leader,counter)),
                "sign current counter with no repeated consent");
        check(ledger.states().balance(b)==550 && ledger.states().balance(a)==450 && battle().fine()==0
                && wars.transfers(cell(3)).getFirst().peace(),"negotiated cash only, no automatic fine");
        check("expired".equals(offer(WarSettlement.Command.ACCEPT,leader,counter)),"closed treaty cannot be replayed");
        verifyAsymmetricSaves(oldMap,ledger.save(new CompoundTag(),null));
        verifyAsymmetricSaves(cities.save(new CompoundTag(),null),oldMoney);
        restartMap();
        check(cities.stateLand().owner(cell(3)).equals(a) && ledger.states().balance(b)==550
                && ledger.states().balance(a)==450 && wars.transfers(cell(3)).size()==1 && !wars.frozen(a),
                "peace transfer and receipt survive restart");
    }

    private void longArchive() {
        // A day's worth of unrelated wars cannot retire an open settlement.
        var debtors=new ArrayList<UUID>();
        start();
        capture(3);
        command(SURRENDER,east.getOwner(),"ok");
        UUID reserved=battle().id();
        for (int i=0;i<18;i++) {
            int offset=30+5*i;
            String suffix=String.valueOf((char)('A'+i));
            var north=city("North"+suffix,offset);
            var south=city("South"+suffix,offset+1);
            var c=found(north,city("NorthBay"+suffix,offset+2));
            var d=found(south,city("SouthBay"+suffix,offset+3));
            debtors.add(c);
            var group=wars.new Presence(List.of(unit(north,offset),unit(south,offset+1)));
            check("ok".equals(wars.action(DECLARE,north.getOwner(),DIM,null,0,d,group,++now)),"other war");
            var offer=wars.view(north.getOwner(),DIM,group,now,"view").mine();
            check("ok".equals(wars.action(ACCEPT,south.getOwner(),DIM,offer.id(),offer.revision(),c,group,++now)),"other accepts");
            var started=wars.view(north.getOwner(),DIM,group,now,"view").mine();
            check("ok".equals(wars.action(SURRENDER,north.getOwner(),DIM,started.id(),started.revision(),d,group,++now)),
                    "other pays fine");
        }
        var overdue=new EconomyManager();
        var snapshot=cities.save(new CompoundTag(),null);
        for (int i=0;i<2;i++) {
            cities=CityManager.load(snapshot.copy(),null);
            cities.attachPolitics(politics);
            wars=cities.stateLand().wars();
            wars.accounting(overdue.states());
            players(1,6);
            check(debtors.stream().mapToLong(overdue.states()::debt).sum()==180000 && overdue.states().debt(b)==0,
                    "ledger catch-up includes archived wars exactly once");
            check(wars.frozen(a) && wars.settlement(west.getOwner(),reserved,now).until()>now
                    && battle().id().equals(reserved) && view().battles().size()==17,"pending map remains in archive");
            snapshot=cities.save(new CompoundTag(),null);
        }
        check(offer(WarSettlement.Command.ANNEX,west.getOwner(),new WarSettlement.Terms(b,0,List.of(cell(3)))).equals("ok")
                && view().battles().size()==16 && battle().id().equals(reserved),"late agreement at front of archive");
    }

    private static void testSettlements() {
        WarSettlementCheck.run();
        var winner=new WarCheck(new CityManager(),new AllianceBook(),100);
        winner.settlement(false);
        var expired=new WarCheck(new CityManager(),new AllianceBook(),150);
        expired.settlement(true);
        var peace=new WarCheck(new CityManager(),new AllianceBook(),200);
        peace.negotiations();
        var archive=new WarCheck(new CityManager(),new AllianceBook(),255);
        archive.longArchive();
        System.out.println("PASS: "+(winner.checks+expired.checks+peace.checks+archive.checks)+" surrender, settlement, peace, restart and rematch assertions");
    }

    private WarBook.Position combatant(UUID id,int x,int height,boolean alive,boolean idle) {
        return new WarBook.Position(id,cell(x),new BlockPos(cell(x).centerX(),height,cell(x).centerZ()),
                null,alive,idle,false);
    }

    private void fieldScenarios() {
        start();
        UUID neutral=UUID.randomUUID();
        var attackers=new ArrayList<>(List.of(west.getOwner(),extra));
        var defenders=new ArrayList<>(List.of(east.getOwner()));
        for (int i=0;i<9;i++) {
            UUID id=UUID.randomUUID();
            east.addMember(id);
            defenders.add(id);
            if (i<8) {
                id=UUID.randomUUID();
                west.addMember(id);
                attackers.add(id);
            }
        }
        for (var pair:List.of(new int[]{1,1},new int[]{2,5},new int[]{5,5},new int[]{10,10},new int[]{10,1})) {
            var group=new ArrayList<WarBook.Position>();
            for (int i=0;i<pair[0];i++) group.add(combatant(attackers.get(i),3,74,true,false));
            for (int i=0;i<pair[1];i++) group.add(combatant(defenders.get(i),3,74,true,false));
            group.add(combatant(neutral,3,74,true,false));
            online=wars.new Presence(group);
            advance(2_000);
            check(battle().defenders()==pair[1] && battle().attackers()==pair[0] && battle().heldMillis()==0,
                    "contested roster "+Arrays.toString(pair));
            check(wars.signal(neutral,online,now,null,"")==null,"neutral gets no recruitment HUD");
            check(wars.signal(east.getOwner(),online,now,null,"").directive().equals("defend"),"personal defence");
        }
        var attacker=combatant(west.getOwner(),3,74,true,false);
        var second=combatant(extra,14,74,true,false);
        online=wars.new Presence(List.of(attacker,second,combatant(east.getOwner(),3,-26,true,false)));
        wars.tick(online,now);
        advance(15_000);
        check(battle().defenders()==0 && battle().heldMillis()==15_000 && battle().target().equals(cell(3)),
                "basement 100 below cannot stall surface or move the front");
        check(wars.signal(east.getOwner(),online,now,null,"").directive().equals("blocked"),"blocked floor advice");
        check(wars.signal(extra,online,now,null,"").directive().equals("elsewhere"),"other assault redirected");
        online=wars.new Presence(List.of(attacker,combatant(east.getOwner(),3,74,true,true)));
        advance(1_000);
        check(battle().defenders()==0 && battle().heldMillis()==16_000,"idle user cannot block");
        online=wars.new Presence(List.of(combatant(west.getOwner(),3,74,true,true),second,unit(east,6)));
        advance(50);
        check(battle().target().equals(cell(14)) && battle().heldMillis()==0,"idle attacker cannot hold or lock front");
        players(1,6);
        advance(50);
        online=wars.new Presence(List.of(attacker,unit(east,6)));
        wars.tick(online,now);
        advance(179_000);
        online=wars.new Presence(List.of(attacker));
        advance(50);
        check(battle().phase()==PAUSED && battle().heldMillis()==179_000,"no unattended last second");
        check(wars.signal(west.getOwner(),online,now,null,"").directive().equals("link")
                && wars.signal(west.getOwner(),online,now,null,"").waitSeconds()==30,"shared defender grace shown");
        wars.tick(online,now+=86_400_000);
        var late=combatant(defenders.get(1),203,74,true,false);
        online=wars.new Presence(List.of(attacker,late));
        wars.tick(online,now);
        long due=now+120_000;
        check(battle().phase()==PAUSED && battle().battleEnds()==due,"resident 10km away starts 2-minute rally");
        check(wars.signal(late.player(),online,now,null,"").waitSeconds()==120,"both sides see same timer");
        advance(1_050);
        check(battle().heldMillis()==179_000 && battle().controlledA()==5,"no lost cell 1.05s after return");
        for (int i=0;i<16;i++) {
            online=wars.new Presence(List.of(attacker));
            advance(1_000);
            online=wars.new Presence(List.of(attacker,late));
            advance(1_000);
            check(battle().battleEnds()==due,"reconnect cannot refill rally");
        }
        restartMap();
        online=wars.new Presence(List.of());
        advance(2_000);
        check(battle().target().equals(cell(3)) && battle().heldMillis()==179_000,
                "dedicated server startup does not count as abandoning the point");
        online=wars.new Presence(List.of(attacker,late));
        wars.tick(online,now);
        check(battle().battleEnds()==due && battle().phase()==PAUSED,"rally persisted");
        advance(due-now);
        check(battle().phase()==ATTACK && battle().heldMillis()==179_000,"resume without rally credit");
        var defender=combatant(east.getOwner(),3,74,true,false);
        online=wars.new Presence(List.of(attacker,defender));
        advance(50);
        check(battle().defenders()==1 && battle().heldMillis()==179_000,"last second defence");
        online=wars.new Presence(List.of(attacker,combatant(east.getOwner(),3,74,false,false)));
        advance(50);
        check(battle().phase()==ATTACK && battle().defenders()==0,"dead connected defender does not freeze hold");
        advance(1_000);
        check(battle().heldMillis()==180_000 && battle().score()==0,"strict threshold after death");
        advance(50);
        check(battle().score()==1 && control(cell(3)).equals(a),"death screen cannot veto one contested objective");
        advance(50);
        check(battle().phase()==PAUSED && battle().target()==null,"no follow-up chain through death screen");
        online=wars.new Presence(List.of(attacker,late));
        advance(50);
        check(battle().phase()==READY && battle().battleEnds()==0,"short respawn no extra rally");
        System.out.println("PASS: "+checks+" field rosters, idle, simultaneous attacks, reconnection and rally assertions");
    }

    private void previousSave() {
        start();
        var legacy=cities.save(new CompoundTag(),null);
        var data=legacy.getCompound(StateLand.KEY).getCompound("Wars");
        data.putInt("Version",3);
        data.getList("Battles",net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).remove("Dominance");
        data.remove("CityPolicies");
        data.remove("Refusals");
        var prior=CityManager.load(legacy,null);
        prior.attachPolitics(politics);
        var book=prior.stateLand().wars();
        var snap=book.view(west.getOwner(),DIM,book.new Presence(List.of(unit(west,1),unit(east,6))),now,"view");
        check(snap.mine()!=null && snap.mine().id().equals(battle().id()) && !snap.mine().reparations()
                && snap.policy().mayor() && !snap.policy().neutral() && snap.side(b).refusals()==0
                && snap.mine().dominance()!=null && !snap.mine().dominance().active()
                && cell(7).equals(snap.mine().dominance().second().capital()),
                "v3 active war remains territorial without new restrictions");
        var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            for (var action:List.of(NEUTRALIZE,MOBILIZE,REPARATIONS,DECLARE,ULTIMATUM)) {
                var message=new WarNetwork.Request(27,DIM,action,action.policy()?west.getId():null,2,action.policy()?null:b);
                WarNetwork.Request.CODEC.encode(buffer,message);
                check(message.equals(WarNetwork.Request.CODEC.decode(buffer)) && !buffer.isReadable(),"new command round trip");
            }
        } finally { buffer.release(); }
        System.out.println("PASS: "+checks+" checks including v3 war migration and policy packets");
    }

    private void peacefulCities() {
        var policy=view().policy();
        check(policy.mayor() && !policy.neutral(),"mayor can choose");
        check(wars.action(NEUTRALIZE,extra,DIM,west.getId(),0,null,online,now).equals("permission"),"mayor only");
        command(DECLARE,west.getOwner(),"ok");
        check(wars.action(NEUTRALIZE,east.getOwner(),DIM,east.getId(),0,null,online,now).equals("busy"),"no dodging offer");
        command(WITHDRAW,west.getOwner(),"ok");
        now+=WarBook.OFFER_MS;
        var remote=new CityPlot(Level.NETHER.location(),base+3,base);
        var estate=new Estate(UUID.randomUUID(),east.getId(),"Port",remote.dimension(),pos(3),1,Set.of(remote));
        check(cities.estates().reserve(estate,east.getOwner()).name().equals("OK"),"estate");
        check(wars.action(NEUTRALIZE,east.getOwner(),DIM,east.getId(),0,null,online,now).equals("ok"),"neutral mayor");
        restartMap();
        var viewer=wars.view(east.getOwner(),DIM,online,now,"view");
        check(viewer.policy().neutral() && viewer.own()==null && !viewer.commander()
                && viewer.equals(WarCodec.decode(WarCodec.encode(viewer))),"neutral after reload");
        check(wars.action(MOBILIZE,east.getOwner(),DIM,east.getId(),viewer.policy().until(),null,online,now)
                .equals("policy_wait"),"cannot change immediately");
        var partner=politics.get(b).cities.stream().filter(id->!id.equals(east.getId())).findFirst().orElseThrow();
        var partnerMayor=cities.getCity(partner).getOwner();
        online=wars.new Presence(List.of(unit(west,1),unit(east,3),unit(cities.getCity(partner),6)));
        check(view().side(b).online()==1 && !view().side(b).neutral(),"other city still participates");
        command(DECLARE,west.getOwner(),"ok");
        command(ACCEPT,east.getOwner(),"permission");
        command(ACCEPT,partnerMayor,"ok");
        check(!wars.isWartime(east.getOwner()) && wars.isWartime(extra) && wars.isWartime(partnerMayor),
                "only combatants keep their inventory");
        check(battle().cells().stream().noneMatch(c->c.plot().equals(cell(7)))
                && wars.settlement(partnerMayor,battle().id(),now).cells().stream().noneMatch(c->c.plot().equals(remote)),
                "city and estate excluded");
        check(wars.action(NEUTRALIZE,partnerMayor,DIM,partner,0,null,online,now).equals("busy"),"no wartime change");
        command(PEACE_OFFER,partnerMayor,"ok");
        command(PEACE_ACCEPT,west.getOwner(),"ok");
        check(wars.action(NEUTRALIZE,partnerMayor,DIM,partner,0,null,online,now).equals("ok"),"last peaceful city");
        check(view().side(b).neutral(),"whole state neutral");
        command(DECLARE,west.getOwner(),"neutral");
        command(REPARATIONS,west.getOwner(),"neutral");
        now+=WarDiplomacy.POLICY_MS;
        check(wars.action(MOBILIZE,east.getOwner(),DIM,east.getId(),viewer.policy().until(),null,online,now)
                .equals("ok") && !view().side(b).neutral(),"re-entry after a week");
        System.out.println("PASS: "+checks+" checks of neutral mayors, cities, command and states");
    }

    private void challenges() {
        check("released".equals(mark(west,true,-1)),"two public cells");
        command(DECLARE,west.getOwner(),"ok");
        check(battle().reparations(),"small country is protected even on territorial request");
        command(DECLINE,east.getOwner(),"ok");
        restartMap();
        command(REPARATIONS,west.getOwner(),"cooldown");
        check(view().side(b).refusals()==1 && view().side(b).retryAt()==now+WarBook.OFFER_MS,"cooldown persists");
        check(wars.view(east.getOwner(),DIM,online,now,"view").side(a).refusals()==0,"directional");
        now+=WarBook.OFFER_MS-1;
        command(DECLARE,west.getOwner(),"cooldown");
        now++;
        command(REPARATIONS,west.getOwner(),"ok");
        command(DECLINE,east.getOwner(),"ok");
        restartMap();
        check(view().side(b).refusals()==2 && view().equals(WarCodec.decode(WarCodec.encode(view()))),"two persisted");
        command(DECLARE,west.getOwner(),"cooldown");
        now+=WarBook.OFFER_MS;
        online=wars.new Presence(List.of(unit(west,1)));
        check("stale".equals(wars.action(DECLARE,west.getOwner(),DIM,null,0,b,online,now,-1,-1)),"old confirmation cannot force war");
        check("ok".equals(wars.action(DECLARE,west.getOwner(),DIM,null,2,b,online,now,-1,-1)),"third challenge");
        check(battle().phase()==PAUSED && wars.locked(b) && battle().reparations(),"third starts, offline cannot lose");
        command(DECLINE,east.getOwner(),"permission");
        restartMap();
        check(battle().reparations() && view().side(b).refusals()==0,"war resets refusals");
        advance(WarBook.PREPARE_MS+2000);
        capture(3);
        check(wars.settlement(west.getOwner(),battle().id(),now).limit(b)==0,"cash only");
        check(offer(WarSettlement.Command.PROPOSE,west.getOwner(),new WarSettlement.Terms(b,0,List.of(cell(3)))).equals("limit"),
                "no hidden land in cash deal");
        command(SURRENDER,east.getOwner(),"ok");
        restartMap();
        check(battle().fine()==0 && battle().damages()==0 && ledger.states().debt(b)==0
                && view().occupations().isEmpty() && !wars.frozen(b) && wars.transfers(cell(3)).isEmpty(),
                "payment only, no residual control");
        command(REPARATIONS,west.getOwner(),"truce");
        now+=WarDiplomacy.TRUCE_MS;
        check(mark(west,false,-1).equals("claimed"),"large country again");
        command(REPARATIONS,west.getOwner(),"ok");
        command(ACCEPT,east.getOwner(),"ok");
        check(battle().reparations() && wars.settlement(west.getOwner(),battle().id(),now).limit(a)==0,
                "large countries may choose cash");
        System.out.println("PASS: "+checks+" checks of refusals, forced wars and reparations");
    }

    private void protectionEdges() {
        fundDefence(100_000);
        var funds=ledger.states();
        command(DECLARE,west.getOwner(),"ok");
        command(WITHDRAW,west.getOwner(),"ok");
        check(funds.reserved(b)==0,"withdraw unfreezes first challenge");
        now+=WarBook.OFFER_MS;
        start();
        check(funds.transfer(UUID.randomUUID(),b,east.getId(),80_000,false),"spend operating balance");
        var quote=wars.view(east.getOwner(),DIM,online,now,"view").mine().quote();
        check(quote.total()==10_000 && quote.available()==20_000,"quote cannot shrink after payout");
        restartMap();
        command(SURRENDER,east.getOwner(),"ok");
        check(funds.balance(b)==10_000 && funds.balance(a)==10_000 && funds.reserved(b)==0 && funds.debt(b)==0,
                "charge actual tariff from peak reserve and release remainder");
        now+=WarDiplomacy.TRUCE_MS;
        start();
        online=wars.new Presence(List.of(unit(west,1)));
        wars.tick(online,now);
        now+=WarBook.OFFER_MS;
        wars.tick(online,now);
        check(battle().field().quiet(),"quiet after one day");
        command(REQUEST_END,west.getOwner(),"invalid");
        now+=2*WarBook.OFFER_MS;
        command(REQUEST_END,west.getOwner(),"ok");
        check(wars.joined(east.getOwner(),now),"notice after return");
        players(1,6);
        advance(610_000);
        online=wars.new Presence(List.of(unit(west,1)));
        advance(1);
        check(!battle().field().quiet() && !battle().field().requested(),"ten active minutes cancel filing");
        now+=7*WarBook.OFFER_MS;
        command(END_ABSENCE,west.getOwner(),"invalid");
        command(PEACE_OFFER,west.getOwner(),"ok");
        command(PEACE_ACCEPT,east.getOwner(),"ok");
        check(funds.reserved(b)==0,"peace releases all funds");
        System.out.println("PASS: "+checks+" treasury withdrawal, limited surrender and active return checks");
    }

    private void continuity() {
        var funds=ledger.states();
        fundDefence(100_000);
        command(DECLARE,west.getOwner(),"ok");
        check(funds.reserved(b)==20_000 && !funds.transfer(UUID.randomUUID(),b,east.getId(),80_001,false),
                "reserve before first decision, even on a previously proposed transfer");
        check(funds.transfer(UUID.randomUUID(),b,east.getId(),60_000,false) && funds.reserved(b)==20_000,"free balance usable");
        command(DECLINE,east.getOwner(),"ok");
        long expiry=now+2*WarBook.OFFER_MS;
        check(funds.reserveUntil(b)==expiry,"refusal hold");
        now+=WarBook.OFFER_MS;
        command(REPARATIONS,west.getOwner(),"ok");
        command(WITHDRAW,west.getOwner(),"ok");
        check(funds.reserveUntil(b)==expiry,"withdraw does not remove prior refusal");
        var copy=restartEconomy(ledger.save(new CompoundTag(),null)).states();
        copy.expireReserves(expiry-1);
        check(copy.reserved(b)==20_000,"restart with hold");
        copy.expireReserves(expiry);
        check(copy.reserved(b)==0,"expiry boundary");
        fundDefence(110_000);
        check(funds.balance(b)==150_000 && funds.reserved(b)==30_000,"high water grows");
        check(funds.transfer(UUID.randomUUID(),b,east.getId(),120_000,false),"spend to limit");
        now=expiry;
        command(REPARATIONS,west.getOwner(),"ok");
        command(ACCEPT,east.getOwner(),"ok");
        check(funds.reserveUntil(b)==Long.MAX_VALUE,"indefinite war hold");
        advance(WarBook.PREPARE_MS);
        players(3,6);
        wars.tick(online,now);
        advance(20_000);
        var attacker=unit(west,3);
        online=wars.new Presence(List.of(attacker));
        wars.tick(online,now);
        advance(12_000);
        check(battle().field().remaining()==18_000,"shared grace spent once");
        restartMap();
        players(3,6);
        wars.tick(online,now);
        online=wars.new Presence(List.of(attacker));
        wars.tick(online,now);
        advance(17_000);
        check(battle().field().remaining()==1000,"reconnect and restart do not replenish");
        advance(1000);
        check(battle().field().status().equals("alone") && battle().heldMillis()==20_000,"only current assault resumes");
        advance(161_000);
        check(battle().score()==1 && battle().phase()==PAUSED && battle().target()==null,"one cell then freeze");
        online=wars.new Presence(List.of(unit(west,4)));
        advance(185_000);
        check(battle().score()==1,"no offline chain");
        now+=3*WarBook.OFFER_MS;
        wars.tick(online,now);
        check(battle().field().quiet() && view().equals(WarCodec.decode(WarCodec.encode(view()))),"quiet replicated");
        command(END_ABSENCE,west.getOwner(),"invalid");
        command(REQUEST_END,west.getOwner(),"ok");
        command(END_ABSENCE,west.getOwner(),"invalid");
        restartMap();
        advance(45_000);
        online=wars.new Presence(List.of(unit(west,1)));
        wars.tick(online,now);
        check(battle().field().requested(),"brief login cannot cancel request");
        now+=4*WarBook.OFFER_MS;
        command(END_ABSENCE,west.getOwner(),"ok");
        check(battle().winner().equals(a) && funds.balance(a)==2000 && funds.debt(b)==0
                && funds.reserved(b)==0 && !wars.frozen(a),"limited compensation, no border decision");
        restartMap();
        check(funds.balance(a)==2000 && battle().damages()==2000,"paid once on restart");
        System.out.println("PASS: "+checks+" reserve, unattended assault and absence checks");
    }

    private void rejoin() {
        start();
        players(3,6);
        wars.tick(online,now);
        advance(30_000);
        UUID id=west.getOwner(), enemy=east.getOwner();
        wars.left(id,true,now);
        online=wars.new Presence(List.of(unit(east,6)));
        advance(3000);
        check(battle().field().remaining()==12_000 && battle().heldMillis()==30_000,"attacker disconnect");
        wars.joined(id,now);
        players(3,6);
        advance(9000);
        check(wars.signal(id,online,now,null,"").directive().equals("joining") && battle().heldMillis()==30_000,"readiness");
        advance(1000);
        check(battle().attackers()==1 && battle().heldMillis()==30_000,"return within grace");
        wars.left(id,true,now);
        online=wars.new Presence(List.of(unit(east,6)));
        advance(3100);
        check(battle().target()==null,"spent attacker budget cannot reset");
        players(3,6);
        wars.tick(online,now);
        advance(1000);
        check(!wars.hit(id,extra,now) && wars.hit(id,enemy,now),"only opposing players");
        check(wars.signal(id,online,now,null,"").waitSeconds()==20,"combat tag");
        wars.left(id,true,now);
        online=wars.new Presence(List.of(unit(east,6)));
        advance(1);
        check(battle().target()==null && battle().log().stream().anyMatch(e->e.kind().equals("COMBAT_EXIT")),"combat exit");
        restartMap();
        wars.joined(id,now);
        players(3,6);
        advance(15_000);
        wars.joined(id,now);
        advance(14_999);
        check(battle().target()==null,"second login cannot shorten combat penalty");
        advance(1);
        check(battle().target()!=null,"combat penalty expires");
        wars.left(id,true,now);
        online=wars.new Presence(List.of(unit(east,3)));
        advance(1);
        check(battle().target()==null,"real defender immediately breaks abandoned hold");
        System.out.println("PASS: "+checks+" reconnect, combat logout and eligibility checks");
    }

    /** Ten enduring identities, including both mayors on each side. All orders use WarBook.
     * Only the wall clock, positions and casualties are scripted. No edits to match state. */
    private final class Drill {
        final long zero=now;
        final UUID[] ids=new UUID[10];
        final int[] locations=new int[10];
        static final int OFF=-999, PORT=99;
        final CityPlot port=new CityPlot(Level.NETHER.location(),base+3,base);
        final UUID grove=cities.getProtectionCityAt(cell(14)).getId();

        Drill() {
            ids[0]=west.getOwner();
            ids[1]=cities.getProtectionCityAt(cell(-8)).getOwner();
            ids[2]=extra;
            ids[5]=east.getOwner();
            ids[6]=cities.getCity(grove).getOwner();
            for(int i=0;i<10;i++) if(ids[i]==null) {
                ids[i]=UUID.randomUUID();
                (i<5?west:east).addMember(ids[i]);
            }
            check(Set.of(ids).size()==10,"ten different identities");
            deploy(0,0,0);
            check(view().side(a).online()==5 && view().side(b).online()==5,"five residents per state");
        }
        CityPlot tile(int x) { return x==PORT?port:cell(x); }
        void deploy(int x,int westCount,int eastCount) {
            for(int i=0;i<10;i++)locations[i]=i<5?(i<westCount?x:-17):(i-5<eastCount?x:20);
            sample();
        }
        void sample() {
            var rows=new ArrayList<WarBook.Position>();
            for(int i=0;i<10;i++) if(locations[i]!=OFF) rows.add(new WarBook.Position(ids[i],tile(locations[i])));
            online=wars.new Presence(rows);
            wars.tick(online,now);
        }
        void leave(int i) {
            var cell=tile(locations[i]);
            wars.left(ids[i],cell,new BlockPos(cell.centerX(),70,cell.centerZ()),now);
            locations[i]=OFF;
        }
        void join(int i,int x) {
            wars.joined(ids[i],now);
            locations[i]=x;
        }
        void seconds(int n) {
            for(int i=0;i<n*20;i++)wars.tick(online,now+=50);
        }
        void record(String label) {
            var v=view();
            var m=v.mine();
            check(v.equals(WarCodec.decode(WarCodec.encode(v))),"wire snapshot "+label);
            for(int i=0;i<10;i++) if(locations[i]!=OFF) {
                var other=wars.view(ids[i],DIM,online,now,"view");
                check(other.mine().id().equals(m.id()) && other.mine().cells().equals(m.cells())
                        && other.mine().heldMillis()==m.heldMillis() && other.mine().field().equals(m.field())
                        && (other.commander() || other.mine().quote()==null),"consistent and private "+label);
            }
            var bank=ledger.states();
            String point=m.target()==null?"-":m.target().equals(port)?"port":String.valueOf(m.target().plotX()-base);
            var controllers=new StringBuilder();
            var owners=new StringBuilder();
            for(int x:new int[]{-8,-1,0,1,2,3,4,5,6,7,14,PORT}) {
                UUID owner=cities.stateLand().owner(tile(x));
                if(owner==null)owner=x<=2?a:b;
                UUID control=m.phase()==OFFER || m.phase()==FINISHED?null:control(tile(x));
                if(m.phase()==FINISHED) for(var c:wars.view(ids[0],tile(x).dimension(),online,now,"view").occupations())
                    if(c.plot().equals(tile(x))) control=c.controller();
                owners.append(owner.equals(a)?'A':'B');
                controllers.append((control==null?owner:control).equals(a)?'A':'B');
            }
            System.out.printf("MAP|%s|%s|%s%n",label,owners,controllers);
            System.out.printf("DRILL|%d|%s|%s|%d|%d|%d|%d|%s|%d|%d|%d|%s|%d|%d|%d%n",
                    now-zero,label,m.phase(),v.side(a).online(),v.side(b).online(),m.controlledA(),m.controlledB(),
                    point,m.attackers(),m.defenders(),m.heldMillis(),m.field().status(),
                    bank.balance(a),bank.balance(b),bank.reserved(b));
        }
        void finishCell(int x,UUID side,String label) {
            var m=battle();
            check(tile(x).equals(m.target()) && m.turn().equals(side) && m.defenders()==0,"open assault "+label);
            long remaining=WarBook.HOLD_MS-m.heldMillis();
            check(remaining%50==0 && remaining>=0,"clock "+label);
            seconds((int)(remaining/1000));
            for(int i=0;i<remaining%1000;i+=50)wars.tick(online,now+=50);
            check(battle().heldMillis()==180000 && !side.equals(control(tile(x))),"cannot capture at exactly three minutes "+label);
            wars.tick(online,now+=50);
            check(side.equals(control(tile(x))),"capture "+label);
            if(!"probe".equals(label))record(label);
        }
        void play() {
            var estate=new Estate(UUID.randomUUID(),east.getId(),"Port",port.dimension(),pos(3),1,Set.of(port));
            check(cities.estates().reserve(estate,ids[5]).name().equals("OK"),"foreign dimension estate");
            fundDefence(100000);
            var bank=ledger.states();
            command(DECLARE,ids[2],"permission");
            command(DECLARE,ids[0],"ok");
            record("challenge");
            command(DECLINE,ids[5],"ok");
            check(!bank.transfer(UUID.randomUUID(),b,east.getId(),80001,false),"cannot empty state after refusal");
            now+=WarBook.OFFER_MS-1;
            command(DECLARE,ids[0],"cooldown");
            now++;
            command(DECLARE,ids[0],"ok");
            command(DECLINE,ids[5],"ok");
            record("second-refusal");
            now+=WarBook.OFFER_MS;
            command(DECLARE,ids[0],"ok");
            check(battle().phase()==PREPARE && !battle().reparations(),"forced territorial war");
            check(bank.transfer(UUID.randomUUID(),b,east.getId(),60000,false) && bank.reserved(b)==20000,"fund operating expenses");
            record("forced");
            deploy(3,5,0);
            seconds(119);
            check(battle().target()==null,"no preparation credit");
            deploy(4,5,0);
            seconds(1);
            check(battle().target()==null && battle().phase()==READY,"no leap over 3");
            deploy(3,5,0);
            seconds(45);
            check(battle().heldMillis()==45000,"five attackers no multiplier");
            deploy(3,5,5);
            seconds(25);
            check(battle().defenders()==5 && battle().attackers()==5 && battle().heldMillis()==45000,"five against five");
            record("five-on-five");
            check(wars.hit(ids[0],ids[5],now),"opponents in combat");
            wars.casualty(ids[5],ids[0],true,now);
            wars.casualty(ids[5],ids[0],true,now);
            locations[5]=OFF; // dead, awaiting respawn
            leave(0);
            sample();
            join(0,3);
            sample();
            seconds(5);
            locations[5]=7;
            sample();
            seconds(10);
            check(battle().attackers()==4 && battle().heldMillis()==45000,"combat login excluded");
            deploy(3,5,0);
            seconds(15);
            check(battle().attackers()==5 && battle().heldMillis()==60000,"fifth returns");
            record("tag-ended");
            finishCell(3,a,"first-capture");
            deploy(3,0,4);
            finishCell(3,b,"liberation");
            deploy(3,3,0);
            finishCell(3,a,"retaken");
            deploy(4,1,0);
            seconds(68);
            leave(0);
            sample();
            seconds(3);
            join(0,4);
            sample();
            seconds(10);
            check(battle().heldMillis()==68000 && battle().attackers()==1,"recovered within 15s");
            record("attacker-back");
            restartMap();
            sample();
            check(battle().heldMillis()==68000 && view().side(a).online()==5,"roster after save");
            finishCell(4,a,"after-restart");
            deploy(5,3,0);
            seconds(120);
            for(int i=5;i<10;i++)leave(i);
            sample();
            seconds(10);
            join(9,5);
            sample();
            seconds(10);
            check(battle().defenders()==1 && battle().heldMillis()==120000,"reconnect does not erase progress");
            leave(9);
            sample();
            seconds(5);
            check(battle().field().remaining()<=5050 && battle().field().remaining()>=5000,"one shared grace");
            record("grace");
            seconds(6);
            check(battle().field().status().equals("alone"),"no more grace");
            finishCell(5,a,"last-offline");
            Arrays.fill(locations,0,5,6);
            sample();
            seconds(15);
            check(battle().target()==null && battle().phase()==PAUSED,"cannot chain an offline attack");
            record("blocked-next");
            for(int i=5;i<10;i++)join(i,20);
            sample();
            seconds(11);
            check(battle().target().equals(cell(6)),"fresh assault after readiness");
            command(PEACE_OFFER,ids[5],"ok");
            command(PEACE_REJECT,ids[0],"ok");
            record("rejected");
            finishCell(6,a,"last-mark");
            check(battle().controlledB()==3,"city and estate still standing");
            deploy(7,4,0);
            finishCell(7,a,"capital");
            check(cities.getProtectionCityAt(cell(7)).getId().equals(east.getId()),"private city intact");
            deploy(14,3,0);
            finishCell(14,a,"second-city");
            check(battle().controlledB()==1,"estate prevents premature triumph");
            deploy(PORT,5,0);
            finishCell(PORT,a,"triumph");
            var result=battle();
            check(a.equals(result.winner()) && result.log().getFirst().kind().equals("TRIUMPH"),"victory");
            long local=result.restoration();
            long award=result.fine()+result.damages();
            check(award+local==20000 && bank.balance(a)==award && bank.balance(b)==20000
                    && bank.debt(b)==0 && bank.reserved(b)==0,"single capped invoice");
            check(ledger.treasury(east.getId())+ledger.treasury(grove)==60000+local
                    && cities.estates().at(port).id().equals(estate.id()),"money conserved and estate title retained");
            var stats=wars.campaign(result.id()).page(0,UUID::toString);
            check(stats.soldiers().size()==10 && stats.captures()==9 && stats.returned()==1,"whole campaign history");
            check(stats.soldiers().stream().mapToInt(WarCampaign.Soldier::artillery).sum()==1,"duplicate death filtered");
            for(var s:stats.soldiers())System.out.printf("SOLDIER|%d|%d|%d|%d|%d|%d|%d|%d|%d%n",
                    Arrays.asList(ids).indexOf(s.player()),s.attack(),s.defence(),s.captures(),s.returns(),s.assists(),s.kills(),s.losses(),s.artillery());
            System.out.printf("BILL|%d|%d|%d|%d|%d|%d%n",result.fine(),result.damages(),local,
                    ledger.treasury(east.getId())-60000,ledger.treasury(grove),now-zero-2*WarBook.OFFER_MS);
            check(offer(WarSettlement.Command.ANNEX,ids[0],new WarSettlement.Terms(b,0,List.of(cell(3)))).equals("ok"),"one legal cession");
            restartMap();
            sample();
            check(cities.stateLand().owner(cell(3)).equals(a) && cities.stateLand().owner(cell(4)).equals(b)
                    && bank.balance(a)==award && bank.debt(b)==0 && view().side(b).recoveryUntil()==now+3*WarBook.OFFER_MS,
                    "title, occupation, receipts and recovery after restart");
            command(DECLARE,ids[0],"truce");
            record("settlement");
            now+=7*WarBook.OFFER_MS-1;
            command(DECLARE,ids[0],"truce");
            now++;
            command(DECLARE,ids[0],"ok");
            command(WITHDRAW,ids[0],"ok");
            System.out.println("PASS: "+checks+" assertions for complete ten-player war");
        }
    }

    // Exercise real council votes, roster changes and persistence, not just client-side guards.
    private String treasuryVote(City city,AllianceBook.Action action,UUID target,String amount) {
        var all=AllianceService.directory(cities);
        return politics.apply(new AllianceBook.Command(UUID.randomUUID(),action,b,target,politics.get(b).revision,
                amount,"",0,0),city.getOwner(),all.get(city.getId()),all,"Mayor",now,ledger.states());
    }
    private void adversarial(int probe) {
        var team=new Drill();
        var hero=team.ids[0];
        var rival=team.ids[5];
        var funds=ledger.states();
        switch(probe) {
            case 0 -> {
                fundDefence(100000);
                for(int i=0;i<2;i++) {
                    command(REPARATIONS,hero,"ok");
                    command(DECLINE,rival,"ok");
                    now+=WarBook.OFFER_MS;
                }
                now+=WarBook.OFFER_MS+1;
                team.sample();
                String draft=treasuryVote(east,AllianceBook.Action.PAYOUT,east.getId(),"100000");
                String vote=politics.get(b).proposals.isEmpty()?"blocked":treasuryVote(cities.getCity(team.grove),
                        AllianceBook.Action.YES,politics.get(b).proposals.keySet().iterator().next(),"");
                String third=wars.action(DECLARE,hero,DIM,null,2,b,online,now,0,0);
                check("proposed".equals(draft) && "voted".equals(vote) && funds.balance(b)==0,"expired funds are spendable");
                check("stale".equals(third) && view().side(b).refusals()==0 && !wars.live(),
                        "expired reserve cannot leave a permanent forced challenge");
                command(DECLARE,hero,"ok");
                check(battle().phase()==OFFER,"new cycle requires consent again");
            }
            case 1 -> {
                fundDefence(100000);
                int repeated=0;
                for(int i=0;i<5;i++) {
                    if(!wars.action(DECLARE,hero,DIM,null,0,b,online,now,0,0).equals("ok"))break;
                    repeated++;
                    now+=23*3600000L;
                    if(i==4)break;
                    command(WITHDRAW,hero,"ok");
                }
                check(repeated==1 && funds.reserved(b)==0 && !wars.view(rival,DIM,online,now,"view").policy().locked(),
                        "withdrawal cannot repeatedly lock treasury or policy");
                restartMap();
                command(REPARATIONS,hero,"cooldown");
                now+=WarBook.OFFER_MS-1;
                command(DECLARE,hero,"cooldown");
                now++;
                command(REPARATIONS,hero,"ok");
                check(view().side(b).refusals()==0,"withdrawal is not a refusal");
            }
            case 2 -> {
                command(DECLARE,hero,"ok");
                String remove=mark(east,true,3);
                online=wars.new Presence(List.of(combatant(hero,1,70,true,true),unit(east,6)));
                command(ACCEPT,rival,"offline");
                team.sample();
                var m=battle();
                String accept=wars.action(ACCEPT,rival,DIM,m.id(),m.revision(),null,online,now);
                check("war".equals(remove) && view().side(b).neighbor() && "ok".equals(accept),
                        "cannot erase border between offer and acceptance");
            }
            case 3 -> {
                start();
                team.deploy(3,5,0);
                team.finishCell(3,a,"probe");
                for(int i=5;i<10;i++)team.leave(i);
                team.sample();
                now+=3*WarBook.OFFER_MS;
                team.sample();
                command(REQUEST_END,hero,"ok");
                now+=4*WarBook.OFFER_MS;
                team.join(5,6);
                team.sample();
                var m=battle();
                var panel=wars.signal(rival,online,now,null,"");
                boolean during=team.ids[2]!=null && wars.isWartime(team.ids[2]);
                String close=wars.action(END_ABSENCE,hero,DIM,m.id(),m.revision(),null,online,now);
                check(online.online(b)==1 && panel!=null && "joining".equals(panel.directive()) && !during
                        && "invalid".equals(close),"cannot close during opponent login delay");
                team.seconds(10);
                command(END_ABSENCE,hero,"invalid");
            }
            case 4 -> {
                start();
                team.deploy(3,1,0);
                team.seconds(90);
                for(int i=5;i<10;i++)team.leave(i);
                team.sample();
                team.seconds(31);
                team.join(5,3);
                team.sample();
                team.seconds(5);
                team.leave(5);
                team.sample();
                team.seconds(4);
                System.out.printf("PROBE|flicker|status=%s progress=%d guard=%d%n",battle().field().status(),
                        battle().heldMillis(),battle().defenders());
                check(battle().heldMillis()>=99000 && battle().defenders()==0,"login flicker cannot freeze the assault");
            }
            case 5 -> {
                start();
                team.deploy(3,5,1);
                team.seconds(10);
                for(int i=0;i<4;i++)team.leave(i);
                team.sample();
                check(battle().attackers()==1,"remaining fighter keeps the assault");
                check(wars.hit(team.ids[4],rival,now),"combat before retreat");
                team.leave(4);
                team.sample();
                check(battle().target()==null && battle().heldMillis()==0,"last combat logout reset");
                System.out.println("PROBE|combat|last attacker logged out, no preserved capture");
            }
            case 7 -> {
                for(int i=0;i<2;i++){
                    command(REPARATIONS,hero,"ok");
                    command(DECLINE,rival,"ok");
                    now+=WarBook.OFFER_MS;
                }
                for(int i=5;i<10;i++)team.leave(i);
                team.sample();
                restartMap();
                team.sample();
                check(view().side(b).forcedCash() && view().equals(WarCodec.decode(WarCodec.encode(view()))),
                        "forced cash restriction survives restart and network");
                String third=wars.action(DECLARE,hero,DIM,null,2,b,online,now,0,0);
                check("ok".equals(third) && battle().phase()==PAUSED && battle().reparations(),
                        "two financial refusals cannot authorize territorial seizure");
                team.sample();
                now+=3*WarBook.OFFER_MS;
                team.sample();
                command(REQUEST_END,hero,"ok");
                fundDefence(50_000);
                check("ok".equals(offer(WarSettlement.Command.PROPOSE,hero,
                        new WarSettlement.Terms(b,1_000,List.of()))),"unanswered settlement");
                now+=4*WarBook.OFFER_MS;
                var m=battle();
                String finish=wars.action(END_ABSENCE,hero,DIM,m.id(),m.revision(),null,online,now);
                check("ok".equals(finish) && battle().phase()==FINISHED && battle().winner()==null
                        && view().side(b).recoveryUntil()==0 && view().side(b).truceUntil()>now
                        && funds.reserved(b)==0 && funds.balance(b)==50_000 && funds.balance(a)==0,
                        "no passive victory, unsigned payment or recovery lock without territorial advantage");
            }
            case 8 -> {
                start();
                for(int i=0;i<4;i++){
                    boolean westTakes=i%2==0;
                    team.deploy(3,westTakes?5:0,westTakes?0:5);
                    team.seconds(180);
                    wars.tick(online,now+=50);
                    if(i==1) restartMap();
                }
                var m=battle();
                var stats=wars.campaign(m.id()).page(0,UUID::toString);
                check(m.score()==0 && stats.captures()==4 && m.quote().tariff()==10_000
                        && stats.soldiers().stream().mapToInt(WarCampaign.Soldier::assists).sum()==10,
                        "keep all four front changes, one personal credit per side on a repeated cell");
            }
            case 9 -> {
                fundDefence(100000);
                String draft=treasuryVote(east,AllianceBook.Action.PAYOUT,east.getId(),"100000");
                command(DECLARE,hero,"ok");
                String vote=treasuryVote(cities.getCity(team.grove),AllianceBook.Action.YES,
                        politics.get(b).proposals.keySet().iterator().next(),"");
                System.out.printf("PROBE|locked|draft=%s vote=%s balance=%d held=%d%n",
                        draft,vote,funds.balance(b),funds.reserved(b));
                check(funds.balance(b)==100000 && funds.reserved(b)==20000,"late council vote cannot drain reserve");
            }
            case 10 -> {
                var third=city("Third",8);
                var c=found(third,city("ThirdBay",39));
                fundDefence(100_000);
                command(DECLARE,hero,"ok");
                command(DECLINE,rival,"ok");
                long until=funds.reserveUntil(b);
                online=wars.new Presence(List.of(unit(east,6),unit(third,8)));
                check("ok".equals(wars.action(DECLARE,third.getOwner(),DIM,null,0,b,online,now)),"second neighbour");
                var offer=wars.view(rival,DIM,online,now,"view").mine();
                check("ok".equals(wars.action(ACCEPT,rival,DIM,offer.id(),offer.revision(),null,online,now)),
                        "independent challenge");
                var match=wars.view(rival,DIM,online,now,"view").mine();
                check(wars.settlement(rival,match.id(),now).treasury()==80_000,"show spendable peace balance");
                check("funds".equals(wars.negotiate(WarSettlement.Command.PROPOSE,rival,match.id(),match.revision(),
                        new WarSettlement.Terms(b,80_001,List.of()),online,now)),"cannot funnel another neighbour's reserve into peace");
                var demand=new WarSettlement.Terms(b,80_001,List.of());
                check("ok".equals(wars.negotiate(WarSettlement.Command.PROPOSE,third.getOwner(),match.id(),match.revision(),
                        demand,online,now)),"counterparty may ask without reading private funds");
                match=wars.view(rival,DIM,online,now,"view").mine();
                check("funds".equals(wars.negotiate(WarSettlement.Command.ACCEPT,rival,match.id(),match.revision(),
                        demand,online,now)),"check reserve again before signing a demand");
                var free=new WarSettlement.Terms(b,80_000,List.of());
                check("ok".equals(wars.negotiate(WarSettlement.Command.PROPOSE,rival,match.id(),match.revision(),free,online,now)),
                        "available balance may be negotiated");
                var proposed=wars.view(rival,DIM,online,now,"view").mine();
                check("ok".equals(wars.negotiate(WarSettlement.Command.ACCEPT,third.getOwner(),match.id(),proposed.revision(),
                        free,online,now)),"confirmed free amount");
                restartMap();
                check(funds.balance(c)==80_000 && funds.balance(b)==20_000 && funds.reserved(b)==20_000
                        && funds.reserveUntil(b)==until && !funds.transfer(UUID.randomUUID(),b,east.getId(),1,false),
                        "peace with another party cannot remove an existing reserve");
            }
            case 6 -> {
                start();
                team.deploy(0,0,0);
                for(int i=5;i<10;i++)team.leave(i);
                team.sample();
                now+=WarBook.OFFER_MS-1;
                team.sample();
                check(wars.isWartime(hero),"ordinary pause keeps insurance");
                now++;
                team.sample();
                check(!wars.isWartime(hero),"lull threshold removes insurance");
                now+=29*WarBook.OFFER_MS;
                team.sample();
                check(battle().phase()==PAUSED && battle().field().quiet() && !wars.isWartime(team.ids[2])
                        && !wars.hit(team.ids[2],UUID.randomUUID(),now),"no perpetual keepInventory during a lull");
                restartMap();
                check(!wars.isWartime(hero),"restart cannot revive lapsed wartime insurance");
            }
        }
    }

    private void superiority() {
        var teams=new Drill();
        fundDefence(100_000);
        start();
        command(ULTIMATUM,west.getOwner(),"invalid");
        for(int x=3;x<=7;x++) {
            teams.deploy(x,5,0);
            advance(180_001);
            check(control(cell(x)).equals(a),"5v5 occupation "+x);
        }
        teams.deploy(0,0,0);
        var d=battle().dominance();
        check(d.lead(a)==18 && d.lead(b)==-18 && d.second().threshold()==12
                && d.qualifies(a) && !d.qualifies(b) && !d.blockade(a),"capital and state weights");
        command(ULTIMATUM,extra,"permission");
        command(ULTIMATUM,east.getOwner(),"invalid");
        teams.deploy(14,1,0);
        check(battle().phase()==ATTACK,"leader can press on instead of claiming victory");
        command(ULTIMATUM,west.getOwner(),"invalid");
        teams.deploy(0,0,0);
        command(ULTIMATUM,west.getOwner(),"ok");
        command(ULTIMATUM,west.getOwner(),"invalid");
        teams.deploy(14,5,0);
        check(battle().target()==null,"issuer cannot monopolize the only battlefield");
        advance(60_000);
        check(battle().dominance().elapsed()==60_000,"numbers never accelerate the clock");
        var oldCapital=politics.get(b).capital;
        politics.get(b).capital=teams.grove;
        restartMap();
        teams.deploy(0,0,0);
        check(cell(7).equals(battle().dominance().second().capital()) && battle().dominance().lead(a)==18,
                "civilian relocation cannot move an objective on reload");
        politics.get(b).capital=oldCapital;
        check(battle().dominance().elapsed()==60_000 && battle().dominance().issuer().equals(a),"restore ultimatum");
        online=wars.new Presence(List.of(unit(west,1)));
        advance(20_000);
        check(battle().dominance().elapsed()==60_000,"offline cannot win");
        teams.deploy(7,0,5);
        check(cell(7).equals(battle().target()) && b.equals(battle().turn()),"counterattack gets the battlefield");
        advance(181_000);
        check(control(cell(7)).equals(b) && !battle().dominance().active()
                && battle().log().stream().anyMatch(e->e.kind().equals("REPULSE")),"liberation cancels ultimatum");
        teams.deploy(7,3,0);
        advance(180_001);
        teams.deploy(0,0,0);
        check(battle().dominance().qualifies(a) && !battle().dominance().active(),"requires fresh command");
        command(ULTIMATUM,west.getOwner(),"ok");
        advance(WarDominance.DURATION-1);
        check(battle().phase()==READY && battle().dominance().remaining()==1,"no early victory");
        advance(1);
        check(battle().phase()==FINISHED && battle().winner().equals(a) && battle().controlledB()==1
                && battle().log().getFirst().kind().equals("SUPREMACY"),"superiority leaves an unconquered city");
        check(battle().damages()+battle().fine()+battle().restoration()==20_000 && battle().debt()==0
                && view().side(b).truceUntil()>now,"same defender cap and truce");
        restartMap();
        check(battle().winner().equals(a) && battle().dominance().lead(a)==18,"persist final result");
        System.out.println("PASS: "+checks+" checks of 5v5 superiority, recovery, timing and treasury");
    }

    private void blockade() {
        check(mark(east,false,java.util.stream.IntStream.range(15,711).toArray()).equals("claimed"),"700 marks");
        start();
        for(int x=3;x<=7;x++)capture(x);
        check(battle().dominance().second().threshold()==40 && !battle().dominance().qualifies(a),
                "one captured capital is insufficient");
        capture(14);
        players(1,10);
        var d=battle().dominance();
        check(d.lead(a)==24 && d.blockade(a) && d.qualifies(a),"two centers enable blockade below threshold");
        var home=d.first();
        var fallen=new WarDominance.Side(a,home.size(),home.capital(),home.centers(),1,10,1,true);
        var lostHome=new WarDominance(fallen,d.second(),null,0);
        check(lostHome.lead(a)>0 && !lostHome.qualifies(a),"a lost home capital prevents a blockade");
        var neutral=new WarDominance.Side(a,home.size(),null,java.util.Set.of(),0,0,0,false);
        check(!new WarDominance(neutral,d.second(),null,0).qualifies(a),"a neutral capital cannot support a blockade");
        var outposts=new WarDominance.Side(b,702,null,java.util.Set.of(),20,40,0,false);
        check(new WarDominance(home,outposts,null,0).qualifies(a) && !new WarDominance(fallen,outposts,null,0).qualifies(a),
                "ordinary land meets the ceiling but counter-losses count");
        check(WarDominance.points(Kind.ESTATE,false)==4 && WarDominance.points(Kind.CITY,false)==6,
                "estate and ordinary city values");
        command(ULTIMATUM,west.getOwner(),"ok");
        advance(WarDominance.DURATION);
        check(battle().phase()==FINISHED && battle().winner().equals(a)
                && battle().log().getFirst().kind().equals("BLOCKADE"),"blockade ends large war");
        System.out.println("PASS: "+checks+" checks of blockade on 700 state cells");
    }

    private void ultimatum() {
        command(REPARATIONS,west.getOwner(),"ok");
        command(ACCEPT,east.getOwner(),"ok");
        players(-17,10);
        advance(WarBook.PREPARE_MS);
        for(int x=2;x>=0;x--) {
            players(-17,x);
            wars.tick(online,now);
            advance(180_001);
            check(control(cell(x)).equals(b),"defender counteroffensive");
        }
        players(-17,10);
        var old=battle();
        command(ULTIMATUM,east.getOwner(),"ok");
        check("stale".equals(wars.action(ULTIMATUM,east.getOwner(),DIM,old.id(),old.revision(),null,online,now)),
                "replay cannot restart clock");
        var signal=wars.signal(west.getOwner(),online,now,null,"");
        check(signal.directive().equals("counter") && signal.waitSeconds()==480,"defending HUD has full response time");
        check(WarCodec.decode(WarCodec.encode(view())).mine().dominance().equals(battle().dominance()),
                "timer and frozen objectives survive view codec");
        advance(WarDominance.DURATION-180_001);
        players(0,10);
        wars.tick(online,now);
        advance(180_001);
        check(battle().phase()==READY && !battle().dominance().active() && control(cell(0)).equals(a),
                "liberation at the exact deadline beats victory");
        players(-17,0);
        wars.tick(online,now);
        advance(180_001);
        command(ULTIMATUM,east.getOwner(),"ok");
        advance(WarDominance.DURATION);
        check(battle().phase()==FINISHED && battle().winner().equals(b) && battle().reparations()
                && view().occupations().isEmpty() && battle().debt()==17_000,
                "defender can win reparations without annexation, initiator pays full tariff");
        System.out.println("PASS: "+checks+" checks of defender ultimatum, last-tick rescue and cash-only terms");
    }

    private void heritage(boolean release,boolean cash) {
        start();
        capture(3);
        command(SURRENDER,east.getOwner(),"ok");
        var give=new WarSettlement.Terms(b,0,List.of(cell(3)));
        check("ok".equals(offer(WarSettlement.Command.ANNEX,west.getOwner(),give)),"establish provenance");
        var original=battle().id();
        var first=wars.atlas(DIM,null,0);
        check(first.total()==1 && first.complete() && first.moved().equals(List.of(cell(3)))
                && first.owner(cell(3),false).equals(b) && first.owner(cell(3),true).equals(a)
                && first.owner(cell(4),true).equals(b) && first.owner(cell(7),true)==null,"pre/post public marks");
        check(wars.atlas(Level.NETHER.location(),null,0)==null && wars.atlas(DIM,cell(2),0)==null,"atlas filtering");
        check(WarHeritage.Frame.read(first.write()).equals(first),"historical frame NBT");
        var stored=cities.save(new CompoundTag(),null).getCompound(StateLand.KEY).getCompound("Wars");
        var migrated=stored.copy();
        migrated.remove("HistoricBorders");
        var oldBook=new WarBook(cities.stateLand());
        oldBook.restore(migrated);
        check(first.equals(oldBook.atlas(DIM,null,0)),"pre-upgrade closing map is recovered");
        var trimmed=stored.copy();
        trimmed.put("Battles",new net.minecraft.nbt.ListTag());
        var longTerm=new WarBook(cities.stateLand());
        longTerm.restore(trimmed);
        check(first.equals(longTerm.atlas(DIM,null,0)),"archived map independent of short campaign journal");
        var damaged=trimmed.copy();
        damaged.getList("HistoricBorders",net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).remove("War");
        var intact=new WarBook(cities.stateLand());
        intact.restore(damaged);
        check(!intact.atlas(DIM,null,0).complete() && !intact.frozen(a)
                && intact.transfers(cell(3)).size()==1,"bad optional outline cannot block the war book");
        trimmed.remove("HistoricBorders");
        var oldest=new WarBook(cities.stateLand());
        oldest.restore(trimmed);
        var fragment=oldest.atlas(DIM,null,0);
        check(!fragment.complete() && fragment.owner(cell(4),false)==null
                && fragment.owner(cell(3),true).equals(a),"unknown past titles are never filled with current data");
        var other=new CityPlot(Level.NETHER.location(),base+3,base);
        var journal=new WarHeritage();
        var moves=Map.of(cell(3),List.of(first.event()),
                cell(4),List.of(new WarSettlement.Change(original,cell(4),b,a,now,false)),
                other,List.of(new WarSettlement.Change(original,other,b,a,now,false)));
        var pair=journal.frame(moves,DIM,cell(4),0);
        check(pair.total()==1 && pair.moved().equals(List.of(cell(3),cell(4)))
                && journal.frame(moves,other.dimension(),null,0).moved().equals(List.of(other)),
                "one transfer is a single frame, same coordinates in other worlds stay separate");
        var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            var req=new com.example.examplemod.network.CampaignNetwork.AtlasRequest(4,DIM,cell(3),0);
            var rep=new com.example.examplemod.network.CampaignNetwork.AtlasReply(4,DIM,first);
            var requests=com.example.examplemod.network.CampaignNetwork.AtlasRequest.CODEC;
            var replies=com.example.examplemod.network.CampaignNetwork.AtlasReply.CODEC;
            requests.encode(buffer,req); replies.encode(buffer,rep);
            check(requests.decode(buffer).equals(req) && replies.decode(buffer).equals(rep) && !buffer.isReadable(),"archive packets");
        } finally { buffer.release(); }
        if(release) {
            check("released".equals(mark(west,true,3)) && "claimed".equals(mark(west,false,3)),"release and repaint");
        }
        now+=WarDiplomacy.TRUCE_MS;
        restartMap();
        check(wars.atlas(DIM,cell(3),100).event().war().equals(original),"restore historical record");
        command(cash?REPARATIONS:DECLARE,west.getOwner(),"ok");
        command(ACCEPT,east.getOwner(),"ok");
        players(1,6);
        advance(WarBook.PREPARE_MS);
        var back=new WarSettlement.Terms(a,0,List.of(cell(3)));
        var v=wars.settlement(east.getOwner(),battle().id(),now);
        check(v.equals(WarSettlement.read(WarSettlement.write(v))),"return preview codec");
        if(release || cash) {
            check(v.heritage().isEmpty() && !offer(WarSettlement.Command.PROPOSE,east.getOwner(),back).equals("ok"),
                    "released or cash-only title is never a return");
            return;
        }
        check(v.heritage().equals(Set.of(cell(3))) && "ok".equals(v.check(back)),"strict most-recent claim");
        // Isolate geography from the war's normal eligibility checks. Even a recorded claim
        // and a nonzero quota must never bypass the map constraints.
        var edge=new java.util.ArrayList<Cell>();
        java.util.function.Supplier<String> preview=()->new WarSettlement.View(v.war(),a,b,0,null,0,null,null,
                1,1,edge,0,0,Set.of(cell(3))).check(back);
        edge.add(new Cell(cell(3),a,a,Kind.STATE,true));
        edge.add(new Cell(cell(2),a,a,Kind.STATE,true));
        edge.add(new Cell(cell(4),b,b,Kind.STATE,true));
        check("control".equals(preview.get()),"two remaining donor marks are protected");
        edge.add(new Cell(cell(1),a,a,Kind.STATE,true));
        check("ok".equals(preview.get()),"a third donor mark opens one voluntary return");
        edge.set(0,new Cell(cell(3),a,a,Kind.ESTATE,true));
        check("private".equals(preview.get()),"even a historical estate cannot be returned as state land");
        edge.set(0,new Cell(cell(3),a,a,Kind.STATE,true));
        edge.set(2,new Cell(cell(4).offset(0,1),b,b,Kind.STATE,true));
        check("detached".equals(preview.get()),"diagonal recipient contact is insufficient");
        edge.set(2,new Cell(cell(4),b,b,Kind.STATE,true));
        edge.set(3,new Cell(cell(3).offset(0,1),a,a,Kind.STATE,true));
        check("split".equals(preview.get()),"returning a bridge cannot split the donor");
        edge.set(3,new Cell(cell(1),a,a,Kind.STATE,true));
        for(int i=1;i<StateLand.LIMIT;i++) edge.add(new Cell(cell(4+i),b,b,Kind.STATE,true));
        check("capacity".equals(preview.get()),"a full 700-mark atlas cannot receive a return");
        check("control".equals(offer(WarSettlement.Command.PROPOSE,east.getOwner(),
                new WarSettlement.Terms(a,1,List.of(cell(3))))),"cash and unoccupied return cannot be bundled");
        check("control".equals(offer(WarSettlement.Command.PROPOSE,east.getOwner(),
                new WarSettlement.Terms(a,0,List.of(cell(2),cell(3))))),"only one plot");
        check("permission".equals(offer(WarSettlement.Command.PROPOSE,extra,back)),"no unauthorized proposal");
        check("ok".equals(offer(WarSettlement.Command.PROPOSE,east.getOwner(),back))
                && cities.stateLand().owner(cell(3)).equals(a),"proposal changes nothing");
        check("permission".equals(offer(WarSettlement.Command.ACCEPT,east.getOwner(),back)),"no self-sign");
        restartMap();
        check("ok".equals(offer(WarSettlement.Command.ACCEPT,west.getOwner(),back)),"both signatures");
        check(!"ok".equals(offer(WarSettlement.Command.ACCEPT,west.getOwner(),back)),"no replay");
        restartMap();
        var second=wars.atlas(DIM,cell(3),0);
        check(second.returns()==1 && second.event().peace() && second.total()==2 && second.donor().size()==4
                && second.owner(cell(3),true).equals(b) && wars.atlas(DIM,null,1).event().war().equals(original),
                "reclaim survives restart with both maps");
        check(battle().phase()==FINISHED && battle().winner()==null && cities.stateLand().owner(cell(3)).equals(b)
                && wars.transfers(cell(3)).size()==2 && !wars.occupied(cell(3))
                && ledger.states().debt(a)==0 && ledger.states().debt(b)==0 && view().side(b).truceUntil()>now,
                "signed restoration uses existing peace and title pipeline");
    }

    private void municipalWars(){
        City port=city("Port",30),hill=city("Hill",31),jetty=city("Jetty",32);
        UUID common=found(port,hill),p=port.getId(),h=hill.getId(),j=jetty.getId();
        UUID mayor=port.getOwner(),other=hill.getOwner();
        ledger.adminSetTreasury(h,50_000);
        online=wars.new Presence(List.of(unit(port,30),unit(hill,31),unit(jetty,32)));
        var desk=wars.view(mayor,DIM,online,now,"view",p);
        check(desk.commander() && desk.own().equals(p) && desk.side(h).city() && desk.side(h).neighbor()
                && common.equals(desk.side(h).parent()),"mayor scope with adjacent sister city");
        check(desk.side(h).online()==1 && desk.side(p).online()==1,"member city preview counts");
        UUID deputy=UUID.randomUUID();
        port.addMember(deputy, CityMember.Role.ADMIN);
        var deputyView=wars.view(deputy,DIM,online,now,"view",p);
        check(deputyView.commander() && deputyView.policy().mayor(), "deputy can command city and set policy");
        port.setMemberRole(deputy, CityMember.Role.RESIDENT);
        check(!wars.view(deputy,DIM,online,now,"view",p).policy().mayor()
                && wars.action(DECLARE,deputy,DIM,p,0,h,online,now).equals("permission"),
                "demoted deputy cannot command city");
        check(wars.action(REPARATIONS,mayor,DIM,h,0,p,online,now).equals("permission"),"forged mayor identity");
        check(wars.action(REPARATIONS,mayor,DIM,null,0,h,online,now).equals("invalid"),"country cannot target itself");
        check(wars.action(REPARATIONS,mayor,DIM,p,0,b,online,now).equals("invalid"),"no city versus state");
        check(wars.action(DECLARE,mayor,DIM,p,0,h,online,now).equals("ok"),"sister city challenge");
        var offer=wars.view(other,DIM,online,now,"view").mine();
        check(offer!=null && offer.reparations() && offer.a().equals(p) && offer.b().equals(h),"forced cash");
        var gazette=new CityGazette();
        gazette.manifesto(WarIntel.project(wars.view(mayor,DIM,online,now,"ok",p)),mayor,"Alex","Harbour toll");
        var publicOffer=gazette.community(java.util.Set.of(),null).getFirst();
        check(publicOffer.seal().war().equals(offer.id()) && publicOffer.seal().reparations()
                && publicOffer.story().subject().equals(port.getName()) && publicOffer.story().place().equals(hill.getName()),
                "municipal manifesto identifies the cities and the actual forced cash goal");
        check(wars.frozen(common) && wars.fixed(port) && wars.fixed(hill) && !wars.fixed(jetty),"freeze only participants");
        check(ledger.states().reserved(h)==10_000 && !ledger.spendTreasury(h,40_001) &&
                ledger.spendTreasury(h,40_000),"city reserve blocks spending");
        online=wars.new Presence(List.of(unit(port,30),unit(hill,31),unit(jetty,32)));
        check(wars.action(ACCEPT,other,DIM,offer.id(),offer.revision(),null,online,now).equals("ok"),"mayor accepts");
        var war=wars.view(mayor,DIM,online,now,"view").mine();
        check(war.cells().size()==2 && war.cells().stream().allMatch(c->c.kind()==WarView.Kind.CITY)
                && wars.isWartime(mayor) && wars.isWartime(other) && !wars.isWartime(jetty.getOwner()),"only two city fronts");
        advance(WarBook.PREPARE_MS+1000);
        online=wars.new Presence(List.of(unit(port,31),unit(hill,33)));
        advance(WarBook.HOLD_MS+3000);
        var result=wars.view(mayor,DIM,online,now,"view",p).mine();
        check(result!=null && result.phase()==FINISHED && p.equals(result.winner()) && result.reparations(),"municipal triumph");
        check(ledger.treasury(p)==10_000 && ledger.treasury(h)==0 && ledger.states().debt(h)==0
                && ledger.states().balance(common)==0 && !wars.occupied(cell(31)) && cities.getProtectionCityAt(cell(31))==hill,
                "cash-only settlement with city account");
        check(p.equals(wars.represented(mayor,result.id())) && h.equals(wars.represented(other,result.id()))
                && common.equals(wars.country(mayor)) && !wars.isWartime(mayor),"ended city war remembers the right side only for reports");
        var loaded=restartEconomy(ledger.save(new CompoundTag(),null));
        check(loaded.treasury(p)==10000 && loaded.states().balance(p)==10000 && loaded.states().reserved(h)==0,
                "city account restored once");
        var debtId=UUID.randomUUID();
        loaded.states().settleWar(debtId,h,p,1000,10000,Map.of());
        check(loaded.states().debt(h)==11000,"initiator owes full debt");
        loaded.adminSetTreasury(h,12000);
        loaded.states().settleWar(debtId,h,p,1000,10000,Map.of());
        check(loaded.treasury(h)==1000 && loaded.treasury(p)==21000 && loaded.states().debt(h)==0,
                "future city receipt pays debt once");
        check("truce".equals(wars.action(REPARATIONS,mayor,DIM,p,0,h,online,now)),"municipal truce");
        now+=8*WarBook.OFFER_MS;
        check("ok".equals(wars.action(REPARATIONS,mayor,DIM,null,0,j,online,now)),"state vs independent");
        var next=wars.view(jetty.getOwner(),DIM,online,now,"view").mine();
        check(next.a().equals(common) && next.b().equals(j) && next.reparations(),"independent city can answer");
        var stateView=WarIntel.project(wars.view(mayor,DIM,online,now,"ok",common));
        gazette.manifesto(stateView,mayor,"Alex","");
        var publicStateOffer=gazette.community(java.util.Set.of(),null).getFirst();
        check(publicStateOffer.seal().war().equals(next.id()) && publicStateOffer.story().detail().isEmpty()
                && publicStateOffer.story().subject().equals(stateView.side(common).name())
                && publicStateOffer.story().place().equals(jetty.getName()),"state-to-city manifesto without custom text");
        check("ok".equals(wars.action(DECLINE,jetty.getOwner(),DIM,next.id(),next.revision(),null,online,now)),"independent decline");
        check("cooldown".equals(wars.action(REPARATIONS,other,DIM,h,0,j,online,now)),"scope cannot sidestep refusal");
        System.out.println("PASS: city war, mayor, state, municipal treasury, capture, truce and shared cooldown");
    }

    public static void run() {
        int archiveChecks=0;
        for(int i=0;i<3;i++) {
            var atlas=new WarCheck(new CityManager(),new AllianceBook(),3700+100*i);
            atlas.heritage(i==1,i==2);
            archiveChecks+=atlas.checks;
        }
        System.out.println("PASS: "+archiveChecks+" checks across 3 historical map and restitution scenarios");
        new WarCheck(new CityManager(),new AllianceBook(),2450).ultimatum();
        new WarCheck(new CityManager(),new AllianceBook(),2600).superiority();
        new WarCheck(new CityManager(),new AllianceBook(),2800).blockade();
        new WarCheck(new CityManager(),new AllianceBook(),1140).new Drill().play();
        for(int i=0;i<=10;i++)new WarCheck(new CityManager(),new AllianceBook(),1300+100*i).adversarial(i);
        new WarCheck(new CityManager(),new AllianceBook(),880).protectionEdges();
        new WarCheck(new CityManager(),new AllianceBook(),920).continuity();
        new WarCheck(new CityManager(),new AllianceBook(),960).rejoin();
        new WarCheck(new CityManager(),new AllianceBook(),810).armistice();
        new WarCheck(new CityManager(),new AllianceBook(),720).previousSave();
        new WarCheck(new CityManager(),new AllianceBook(),660).peacefulCities();
        new WarCheck(new CityManager(),new AllianceBook(),740).challenges();
        WarCampaignCheck.run();
        WarZoneCheck.run();
        new WarCheck(new CityManager(),new AllianceBook(),450).fieldScenarios();
        testSettlements();
        new WarCheck(new CityManager(),new AllianceBook(),4500).municipalWars();
        var first=new WarCheck(new CityManager(),new AllianceBook(),-12);
        first.scenario();
        var second=new WarCheck(new CityManager(),new AllianceBook(),50);
        second.timeout();
        System.out.println("PASS: "+(first.checks+second.checks)+" timed state war, contested occupation, map and recovery assertions");
    }

    public static void server(GameTestHelper h) {
        var server=h.getLevel().getServer();
        var world=server.overworld();
        var f=new WarCheck(CityManager.get(world),AllianceSavedData.get(server).book,2100);
        f.start();
        WarZoneCheck.server(h);
        WarReconCheck.server(h);
        var drill=f.new Drill();
        drill.deploy(3,5,5);
        drill.seconds(2);
        h.assertTrue(f.battle().attackers()==5 && f.battle().defenders()==5 && f.battle().heldMillis()==0,
                "five actual residents per side contest one objective");
        var hidden=WarIntel.project(f.view());
        var rivalView=WarIntel.project(f.wars.view(drill.ids[5],DIM,f.online,f.now,"view"));
        var observer=WarIntel.project(f.wars.view(UUID.randomUUID(),DIM,f.online,f.now,"view"));
        h.assertTrue(hidden.mine().attackers()==5 && hidden.mine().defenders()==1 && hidden.side(f.b).online()==1
                && rivalView.mine().defenders()==5 && rivalView.mine().attackers()==1 && rivalView.side(f.a).online()==1
                && observer.battles().getFirst().attackers()==1 && observer.battles().getFirst().defenders()==1
                && observer.battles().getFirst().target().equals(f.cell(3))
                && hidden.mine().cells().equals(f.battle().cells()),"public front and asymmetric troop redaction");
        var message=f.wars.signal(drill.ids[0],f.online,f.now,null,"");
        h.assertTrue(message.disputed() && !message.urgent() && message.status().counted() && message.status().insured()
                && !message.running(),"five versus five is frozen and counted, insurance independent of dispute");
        h.assertTrue(message.allies()==5 && message.foes()==1 && message.intel().empty()
                && f.wars.canLocate(drill.ids[0],drill.ids[1]) && !f.wars.canLocate(drill.ids[0],drill.ids[6])
                && !f.wars.canLocate(UUID.randomUUID(),drill.ids[6]),"no enemy GPS or exact count through HUD or friends");
        var live=f.wars.campaign(f.battle().id()).page(0,UUID::toString);
        h.assertTrue(live.soldiers().size()==10 && WarIntel.roster(live,f.a).soldiers().size()==5
                && WarIntel.roster(live,null).soldiers().isEmpty(),"wartime campaign conceals foreign rosters");
        h.assertTrue(!f.wars.supply(drill.ids[0],drill.ids[1],f.cell(3),f.now),"two seconds cannot earn a medal");
        drill.seconds(16);
        h.assertTrue(!f.wars.supply(drill.ids[0],drill.ids[5],f.cell(3),f.now)
                && !f.wars.supply(drill.ids[0],drill.ids[1],f.cell(4),f.now)
                && f.wars.supply(drill.ids[0],drill.ids[1],f.cell(3),f.now),"only allies at the active objective");
        for(int i=0;i<4;i++)h.assertTrue(f.wars.fortify(drill.ids[5],f.cell(3),f.pos(3).east(i),p->true,f.now)==(i==3),
                "count connected wall sections once");
        drill.deploy(3,4,5);
        drill.seconds(7);
        f.wars.casualty(drill.ids[9],drill.ids[4],true,f.now,"LongShot");
        var gear=new ArrayList<Runnable>();
        for(int i=0;i<5;i++)gear.add(WarInventoryCheck.verify(h,world,drill.ids[i],drill.ids[5+i]));
        drill.deploy(0,0,0);
        f.players(3,6);
        f.wars.tick(f.online,f.now);
        var impact=f.pos(3);
        var blast=new ArrayList<>(List.of(f.pos(0),f.pos(7),impact,f.pos(10)));
        LandGuard.filterExplosion(world,blast);
        h.assertTrue(!landShield(world,impact) && blast.equals(List.of(impact,f.pos(10))),"only claims protected");
        com.example.examplemod.estate.CannonDamageCheck.verifyWar(h,world,f.pos(0),f.pos(7),impact,f.pos(10));
        h.assertTrue(f.battle().heldMillis()==0 && f.battle().score()==0,"artillery does not score a capture");
        f.capture(3);
        h.assertTrue(!landShield(world,impact),"captured cell is public immediately");
        f.capture(4);
        f.capture(5);
        f.capture(6);
        f.capture(7);
        h.assertTrue(landShield(world,f.pos(7)) && f.control(f.cell(7)).equals(f.a),"occupied city stays protected");
        drill.deploy(0,0,0);
        f.command(ULTIMATUM,f.west.getOwner(),"ok");
        drill.seconds(10);
        h.assertTrue(f.battle().dominance().elapsed()==10_000 && landShield(world,f.pos(7)),
                "ten residents do not accelerate the ultimatum or lose protection");
        f.online=f.wars.new Presence(List.of(f.unit(f.west,1)));
        f.wars.tick(f.online,++f.now);
        f.wars.tick(f.online,f.now+=WarBook.OFFER_MS);
        h.assertTrue(f.battle().field().quiet(),"one day without a defender");
        h.assertTrue(f.battle().dominance().elapsed()==10_000,"absence gives no victory credit");
        WarInventoryCheck.lull(h,world,drill.ids[0]);
        f.players(1,6);
        f.command(SURRENDER,f.east.getOwner(),"ok");
        h.assertTrue(!f.battle().dominance().active(),"surrender cancels the ultimatum");
        var notices=f.wars.dispatch(f.now);
        var firstId=f.battle().id();
        var gazette=f.wars.chronicle(f.west.getOwner(),f.a,firstId,0);
        h.assertTrue(gazette.issue()!=null && gazette.issue().war().equals(firstId)
                && gazette.issue().transferred()==0 && gazette.report() && !gazette.issue().roll().isEmpty(),
                "public gazette includes decorated combatants but no premature annexation");
        h.assertTrue((f.wars.distinctions(firstId,drill.ids[0])&WarChronicle.Medal.SUPPLY.bit)!=0
                && (f.wars.distinctions(firstId,drill.ids[5])&WarChronicle.Medal.ENGINEER.bit)!=0,
                "both sides retain their service medals");
        h.assertTrue(gazette.issue().roll().stream().anyMatch(m->m.player().equals(drill.ids[4])
                && m.name().equals("LongShot") && (m.marks()&WarChronicle.Medal.ARTILLERY.bit)!=0),
                "distant artillery credited by server identity");
        h.assertTrue(notices.size()==1 && notices.getFirst().war().equals(firstId) && notices.getFirst().pending()
                && notices.getFirst().transfers()==0 && notices.getFirst().event().kind().equals("VICTORY")
                && f.wars.dispatch(f.now).isEmpty(),"surrender is one public event, not an annexation");
        var page=f.wars.campaign(firstId).page(0,UUID::toString);
        h.assertTrue(WarIntel.roster(page,null).equals(page) && f.wars.canLocate(drill.ids[0],drill.ids[6]),
                "post-war service roll and opt-in markers restored");
        var victory=WarEpilogue.describe(f.battle(),page,f.wars.settlement(f.west.getOwner(),firstId,f.now),f.a);
        h.assertTrue(victory.pending() && victory.area()==0 && victory.tone()==WarEpilogue.Tone.VICTORY
                && victory.assessed()==f.battle().damages()+f.battle().fine()+f.battle().restoration(),
                "report is a read-only projection of actual charges");
        gear.forEach(Runnable::run);
        System.out.println("PASS: ten wartime ServerPlayer inventory and respawn profiles, ordinary neutral drops");
        h.assertTrue(!f.wars.locked(f.a) && f.a.equals(f.battle().winner())
                && f.battle().debt()==0 && f.view().side(f.b).truceUntil()>f.now && landShield(world,f.pos(7)),"protected surrender keeps privates");
        var annex=new WarSettlement.Terms(f.b,0,List.of(f.cell(3)));
        h.assertTrue("ok".equals(f.offer(WarSettlement.Command.ANNEX,f.west.getOwner(),annex))
                && f.cities.stateLand().owner(f.cell(3)).equals(f.a) && !landShield(world,impact)
                && landShield(world,f.pos(7)),"post-war title never becomes a private or touches occupied cities");
        var historical=f.wars.atlas(DIM,null,0);
        var shifted=f.wars.dispatch(f.now);
        var revised=f.wars.chronicle(f.west.getOwner(),f.a,firstId,0);
        h.assertTrue(revised.total()==gazette.total() && revised.issue().transferred()==1
                && revised.issue().roll().equals(gazette.issue().roll()) && revised.tours()==gazette.tours(),
                "boundary correction is not a second decoration");
        var legacyGazette=new CompoundTag();
        f.wars.saveInto(legacyGazette);
        legacyGazette.getCompound("Wars").remove("WarChronicle");
        var reloaded=new WarBook(f.cities.stateLand());
        reloaded.restore(legacyGazette.get("Wars"));
        h.assertTrue(reloaded.chronicle(f.west.getOwner(),f.a,firstId,0).equals(revised),
                "pre-chronicle worlds reconstruct retained issues");
        var delayed=new CityManager();
        delayed.stateLand().wars().restore(legacyGazette.get("Wars"));
        delayed.attachPolitics(f.politics);
        h.assertTrue(delayed.stateLand().wars().chronicle(f.west.getOwner(),f.a,firstId,0).equals(revised),
                "migration waits for political names when cities load first");
        f.cities.attachPolitics(f.politics);
        var after=WarEpilogue.describe(f.battle(),f.wars.campaign(firstId).page(0,UUID::toString),
                f.wars.settlement(f.east.getOwner(),firstId,f.now),f.b);
        h.assertTrue(shifted.size()==1 && shifted.getFirst().war().equals(firstId)
                && shifted.getFirst().event().kind().equals("ANNEX") && shifted.getFirst().transfers()==1
                && after.tone()==WarEpilogue.Tone.DEFEAT && after.duration()==victory.duration()
                && after.area()==2500 && !after.pending() && after.assessed()==victory.assessed(),
                "settlement updates borders without a second victory or extra payment");
        h.assertTrue(historical.owner(f.cell(3),true).equals(f.a) && historical.owner(f.cell(3),false).equals(f.b)
                && historical.owner(f.cell(7),true)==null,"history contains state marks only");
        f.now+=WarDiplomacy.TRUCE_MS;
        drill.deploy(0,0,0);
        f.command(DECLARE,f.west.getOwner(),"ok");
        f.command(ACCEPT,f.east.getOwner(),"ok");
        drill.seconds(120);
        var restore=new WarSettlement.Terms(f.a,0,List.of(f.cell(3)));
        h.assertTrue("ok".equals(f.offer(WarSettlement.Command.PROPOSE,f.east.getOwner(),restore))
                && f.a.equals(f.cities.stateLand().owner(f.cell(3))),"return needs the current owner's signature");
        h.assertTrue("ok".equals(f.offer(WarSettlement.Command.ACCEPT,f.west.getOwner(),restore))
                && f.b.equals(f.cities.stateLand().owner(f.cell(3))) && f.wars.atlas(DIM,null,0).returns()==1
                && !landShield(world,impact) && landShield(world,f.pos(7)),"agreed return preserves private access");
        var returned=f.wars.dispatch(f.now);
        var peace=WarEpilogue.describe(f.battle(),f.wars.campaign(f.battle().id()).page(0,UUID::toString),
                f.wars.settlement(f.east.getOwner(),f.battle().id(),f.now),null);
        h.assertTrue(returned.size()==1 && returned.getFirst().event().kind().equals("PEACE")
                && !returned.getFirst().war().equals(firstId) && returned.getFirst().transfers()==1
                && peace.tone()==WarEpilogue.Tone.PEACE && peace.assessed()==0 && peace.area()==2500,
                "one signed peace report for the rematch and return");
        System.out.println("PASS: 5v5 contested war, victory and defeat reports, annexation, rematch and signed historic return");
    }

    private static boolean landShield(net.minecraft.server.level.ServerLevel world, BlockPos pos) {
        return LandGuard.protectedAt(world,pos);
    }
}
