package com.example.examplemod.alliance;

import com.example.examplemod.alliance.AllianceBook.Alliance;
import com.example.examplemod.alliance.AllianceBook.CityRef;
import com.example.examplemod.alliance.AllianceBook.Command;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.storage.DimensionDataStorage;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

import static com.example.examplemod.alliance.AllianceBook.Action.*;

/** Real political aggregate and NBT, with a fail-on-demand treasury. */
final class StateCheck {
    private long now = 1_800_000_000_000L;
    private int checks;
    private AllianceSavedData data = new AllianceSavedData();
    private final Map<UUID,CityRef> cities = new LinkedHashMap<>();
    private final CityRef north=city("North"), east=city("East"), south=city("South"), west=city("West");
    private final Ledger ledger = new Ledger();

    private static final class Ledger implements AllianceBook.Funds {
        long balance;
        UUID paidCity;
        boolean fail;
        final Set<UUID> transfers = new HashSet<>();

        @Override public long balance(UUID state) { return balance; }
        @Override public boolean transfer(UUID request, UUID state, UUID city, long amount, boolean deposit) {
            if (fail || amount<1 || !deposit && balance<amount || !transfers.add(request)) return false;
            balance += deposit ? amount : -amount;
            if (!deposit) paidCity=city;
            return true;
        }
    }

    private CityRef city(String name) {
        UUID owner=UUID.randomUUID();
        var city=new CityRef(UUID.randomUUID(),name,owner,Set.of(owner,UUID.randomUUID()));
        cities.put(city.id(),city);
        return city;
    }

    private UUID resident(CityRef city) {
        return city.members().stream().filter(id->!id.equals(city.owner())).findFirst().orElseThrow();
    }

    private void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    private Command command(Alliance a, AllianceBook.Action kind, UUID target, String text) {
        return new Command(UUID.randomUUID(),kind,a==null?null:a.id,target,a==null?0:a.revision,
                text,"",0xCA9731,2);
    }

    private void send(CityRef city, UUID actor, Command c, String expected) {
        String result=data.book.apply(c,actor,city,cities,"Member",now,ledger);
        check(expected.equals(result),c.action()+" expected "+expected+" got "+result);
    }

    private void send(CityRef city, Alliance a, AllianceBook.Action kind, UUID target, String text, String expected) {
        send(city,city.owner(),command(a,kind,target,text),expected);
    }

    private Alliance project(CityRef first,CityRef second) {
        send(first,null,CREATE,null,first.name(),"created");
        var a=data.book.city(first.id());
        send(first,a,FOUND,first.id(),"Law","need_cities");
        send(first,a,INVITE,second.id(),"","proposed");
        send(second,a,ACCEPT,null,"","ok");
        return a;
    }

    private UUID motion(Alliance a) {
        check(a.proposals.size()==1,"one pending motion");
        return a.proposals.keySet().iterator().next();
    }

    private void vote(CityRef city, Alliance a) { send(city,a,YES,motion(a),"","voted"); }

    private Alliance reload(Alliance a) {
        data=AllianceSavedData.load(data.save(new CompoundTag(),null),null);
        return data.book.get(a.id);
    }

    private void stateNames() {
        var a=project(north,east);
        var id=a.id;
        var draft=a.name;
        var other=project(south,west);
        for(String invalid:List.of(" ","x".repeat(49),"§name",other.name)){
            var cmd=new Command(UUID.randomUUID(),FOUND,id,north.id(),a.revision,"Law",invalid,0,0);
            send(north,north.owner(),cmd,invalid.equals(other.name)?"name_taken":"invalid");
        }
        var create=new Command(UUID.randomUUID(),FOUND,id,north.id(),a.revision,"Law","  Northern Isles  ",0,0);
        send(north,north.owner(),create,"proposed");
        a=reload(a);
        check(a.name.equals(draft) && !a.founded && a.proposals.get(motion(a)).stateName.equals("Northern Isles"),
                "draft stays unchanged until ratification");
        vote(east,a);
        a=reload(a);
        check(a.id.equals(id) && a.projectName.equals(draft) && a.name.equals("Northern Isles"),"separate state and project names");
        var summary=AllianceService.summary(a,cities);
        check(summary.getString("Name").equals(a.name) && summary.getString("ProjectName").equals(draft),"public identity");
        send(north,resident(north),command(a,RENAME,null,"Bad"),"council_only");
        send(north,a,RENAME,null,a.name,"invalid");
        send(north,a,RENAME,null,"Isles","proposed");
        other=data.book.get(other.id);
        send(south,other,RENAME,null,"Isles","proposed");
        vote(west,other);
        send(east,a,YES,motion(a),"","name_taken");
        check(a.name.equals("Northern Isles") && a.proposals.get(motion(a)).yes()==1,"duplicate rechecked at final vote");
        send(east,a,NO,motion(a),"","voted");
        send(north,a,RENAME,null,"Harbour Republic","proposed");
        a=reload(a);
        vote(east,a);
        a=reload(a);
        check(a.name.equals("Harbour Republic") && a.projectName.equals(draft) && a.id.equals(id)
                && a.capital.equals(north.id()) && a.charter.equals("Law"),"rename retains project and institutions");
        var saved=data.save(new CompoundTag(),null);
        for(var raw:saved.getList("Alliances",10)) ((CompoundTag)raw).remove("ProjectName");
        var legacy=AllianceSavedData.load(saved,null).book.get(id);
        check(legacy.name.equals(legacy.projectName),"legacy state fallback");
    }

    private Alliance foundation() {
        var names=new StateCheck();
        names.stateNames();
        checks+=names.checks;
        var a=project(north,east);
        send(north,a,CHAT,null,"legacy conversation","sent");
        var old=data.save(new CompoundTag(),null);
        old.putInt("Version",1);
        data=AllianceSavedData.load(old,null);
        a=data.book.get(a.id);
        check(!a.founded && a.chat.size()==1 && a.cities.size()==2,"legacy project retains members and history");
        send(north,a,CONTRIBUTE,null,"100","state_only");
        send(north,a,FOUND,south.id(),"Law","invalid");
        send(north,a,FOUND,north.id(),"  ","invalid");
        send(north,a,FOUND,north.id(),"§invalid","invalid");
        send(east,a,REPRESENTATIVE,resident(east),"","ok");
        send(east,resident(east),command(a,FOUND,east.id(),"Law"),"owner_only");
        send(north,a,FOUND,north.id(),"Law","proposed");
        send(east,resident(east),command(a,YES,motion(a),""),"owner_only");
        send(north,a,RENAME,null,"Swapped","pending");
        send(north,a,HERALDRY,null,"","state_only");
        check(data.book.canVote(a,east,east.owner(),a.proposals.get(motion(a))),"mayor can sign despite a delegate");
        send(east,a,NO,motion(a),"","voted");
        check(!a.founded && a.proposals.isEmpty(),"founding veto leaves project intact");
        send(north,a,FOUND,north.id(),"Law","proposed");
        var oldVote=data.save(new CompoundTag(),null);
        oldVote.getList("Alliances",10).getCompound(0).getList("Proposals",10).getCompound(0).remove("StateName");
        data=AllianceSavedData.load(oldVote,null);
        a=reload(a);
        vote(east,a);
        check(a.founded && a.chat.size()==1 && a.charter.equals("Law"),"pending ratification survives restart");
        send(north,a,FOUND,north.id(),"Law","already_founded");
        return a;
    }

    private Alliance council(Alliance a) {
        send(north,a,ELECT,east.id(),"","proposed");
        send(east,resident(east),command(a,YES,motion(a),""),"voted");
        a=reload(a);
        check(a.leader.equals(resident(east)) && a.termEnds==now+AllianceBook.TERM,"elected representative and term persist");
        send(north,a,CAPITAL,east.id(),"","leader_only");
        send(east,resident(east),command(a,CAPITAL,east.id(),""),"proposed");
        vote(north,a);
        check(a.capital.equals(east.id()),"capital change needs consent");
        send(north,a,CHARTER,null,"New law","proposed");
        send(east,resident(east),command(a,YES,motion(a),""),"voted");
        check(a.charter.equals("New law"),"charter amended");
        var arms = new Command(UUID.randomUUID(),HERALDRY,a.id,null,a.revision,"","",0x15752E,1);
        send(east,resident(east),arms,"proposed");
        a=reload(a);
        vote(north,a);
        check(a.color==0x15752E && a.emblem==1,"heraldry ballot survives restart");
        now+=AllianceBook.TERM;
        check(data.book.reconcile(cities,now,ledger) && a.leader==null,"leadership expires on server time");
        send(north,a,ELECT,east.id(),"","proposed");
        send(east,resident(east),command(a,YES,motion(a),""),"voted");
        send(east,a,REPRESENTATIVE,east.owner(),"","ok");
        check(a.leader==null,"replacing the elected representative ends the term");
        return a;
    }

    private Alliance diplomacy(Alliance a) {
        Alliance b=project(south,west);
        send(north,a,TRUST,b.id,"","invalid");
        send(south,b,FOUND,south.id(),"Law","proposed");
        vote(west,b);
        send(north,a,ACCESS,b.id,"","not_trusted");
        send(north,a,TRUST,b.id,"","proposed");
        check(!data.book.reconcile(cities,now,ledger),"state ID must not be resolved as city ID");
        vote(east,a);
        check(a.trusts.contains(b.id) && b.trusts.isEmpty() && a.access.isEmpty(),"trust is directional and grants no access");
        send(north,resident(north),command(a,ACCESS,b.id,""),"owner_only");
        send(north,a,ACCESS,b.id,"","ok");
        a=reload(a); b=data.book.get(b.id);
        check(a.access.equals(Map.of(north.id(), Set.of(b.id))),"no implicit grant from a second city");
        send(north,a,REVOKE_ACCESS,b.id,"","ok");
        check(a.access.isEmpty() && a.trusts.contains(b.id),"city can revoke independently");
        send(north,a,ACCESS,b.id,"","ok");
        send(north,a,UNTRUST,b.id,"","proposed");
        vote(east,a);
        check(a.access.isEmpty() && a.trusts.isEmpty(),"withdrawing trust removes all derived access");
        send(north,a,TRUST,b.id,"","proposed");
        vote(east,a);
        send(east,a,ACCESS,b.id,"","ok");
        send(south,b,DISSOLVE,null,"","proposed");
        vote(west,b);
        check(data.book.get(b.id)==null && a.trusts.isEmpty() && a.access.isEmpty(),"dissolution removes foreign access");
        return a;
    }

    private void treasury(Alliance a) {
        send(north,resident(north),command(a,CONTRIBUTE,null,"5"),"owner_only");
        for (String invalid : List.of("0","-1","1.0","99999999999","1000000001","1e3"))
            send(north,a,CONTRIBUTE,null,invalid,"invalid");
        var deposit=command(a,CONTRIBUTE,null,"500");
        send(north,north.owner(),deposit,"ok");
        send(north,north.owner(),deposit,"duplicate");
        check(ledger.balance==500,"deposit exactly once");
        send(north,a,DISSOLVE,null,"","treasury_not_empty");
        send(north,a,EXCLUDE,east.id(),"","proposed");
        a=reload(a);
        check(a.cities.contains(east.id()) && a.proposals.get(motion(a)).majority()==2,"cannot seize treasury through exclusion");
        send(east,a,NO,motion(a),"","voted");
        send(north,a,PAYOUT,west.id(),"500","invalid");
        send(north,a,PAYOUT,east.id(),"501","insufficient");
        send(north,a,PAYOUT,east.id(),"500","proposed");
        send(north,a,PAYOUT,north.id(),"500","pending");
        var change=new CityRef(north.id(),north.name(),resident(north),north.members());
        cities.put(north.id(),change);
        send(east,a,YES,motion(a),"","stale");
        check(data.book.reconcile(cities,now,ledger) && a.proposals.isEmpty() && ledger.balance==500,
                "new mayor cannot inherit an old spending proposal");
        cities.put(north.id(),north);
        send(north,a,PAYOUT,east.id(),"500","proposed");
        a=reload(a);
        var vote=command(a,YES,motion(a),"");
        ledger.fail=true;
        send(east,east.owner(),vote,"insufficient");
        check(a.history.stream().noneMatch(entry -> entry.id().equals(vote.target())), "failed payout has no verdict");
        check(ledger.balance==500 && a.proposals.get(vote.target()).votes.size()==1,"transfer failure rolls back deciding vote");
        ledger.fail=false;
        send(east,east.owner(),vote,"voted");
        send(east,east.owner(),vote,"duplicate");
        check(a.history.stream().filter(entry -> entry.id().equals(vote.target())).count()==1
                && a.history.getFirst().outcome()==CouncilMinutes.Outcome.PASSED,"retried payout has one verdict");
        check(ledger.balance==0 && ledger.transfers.size()==2 && east.id().equals(ledger.paidCity),"one credit to the selected city");
        send(north,a,CONTRIBUTE,null,"5","ok");
        send(north,a,PAYOUT,east.id(),"5","proposed");
        send(east,a,LEAVE,null,"","left");
        check(a.founded && a.proposals.isEmpty() && north.id().equals(a.capital),"departing capital replaced, pending spending cancelled");
        send(north,a,LEAVE,null,"","treasury_not_empty");
        send(north,a,PAYOUT,north.id(),"5","proposed");
        send(north,a,LEAVE,null,"","left");
        check(data.book.all().isEmpty() && ledger.balance==0,"final city leaves after settlement");
    }

    private void storage() throws IOException {
        net.minecraft.SharedConstants.tryDetectVersion();
        var dir = Files.createTempDirectory("ccec-state-compat-");
        var file = dir.resolve("ccec_alliances.dat");
        try {
            var fresh = AllianceSavedData.fromStorage(new DimensionDataStorage(dir.toFile(),null,null), () -> file);
            var create=command(null,CREATE,null,"New project");
            check(fresh.book.apply(create,north.owner(),north,cities,"Mayor",now).equals("created"),
                    "a new world may establish states");
            var envelope=new CompoundTag();
            var data=fresh.save(new CompoundTag(),null);
            envelope.put("data",data);
            NbtUtils.addCurrentDataVersion(envelope);
            NbtIo.writeCompressed(envelope,file);
            var valid=AllianceSavedData.fromStorage(new DimensionDataStorage(dir.toFile(),null,null), () -> file);
            check(valid.book.city(north.id())!=null,"native storage reads valid state data");
            for (int version : new int[]{3,2,-1}) {
                if (version<0) Files.write(file,new byte[]{1,2,3});
                else {
                    data.putInt("Version",version);
                    if (version==2) data.remove("Alliances");
                    NbtIo.writeCompressed(envelope,file);
                }
                byte[] original=Files.readAllBytes(file);
                var store=new DimensionDataStorage(dir.toFile(),null,null);
                var rejected=AllianceSavedData.fromStorage(store, () -> file);
                check(rejected.book.apply(create,north.owner(),north,cities,"Mayor",now).equals("unavailable"),
                        "future, incomplete and damaged state saves reject all mutations");
                rejected.setDirty();
                store.save();
                net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
                check(!rejected.isDirty() && Arrays.equals(Files.readAllBytes(file),original),
                        "a rejected state file remains byte-identical after a save");
            }
        } finally {
            net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
            Files.deleteIfExists(file);
            Files.deleteIfExists(dir);
        }
    }

    private void threeCities() {
        var a=project(north,east);
        send(north,a,INVITE,south.id(),"","proposed");
        vote(east,a);
        send(south,a,ACCEPT,null,"","ok");
        send(north,a,FOUND,east.id(),"Constitution","proposed");
        vote(east,a);
        check(!a.founded && a.proposals.get(motion(a)).majority()==3,"a majority cannot found a state");
        vote(south,a);
        check(a.founded && a.capital.equals(east.id()),"every founder signs the same terms");
        send(north,a,CHARTER,null,"Amendment","proposed");
        vote(east,a);
        check(a.charter.equals("Amendment"),"ordinary council decisions need a majority");
        send(north,a,DISSOLVE,null,"","proposed");
        vote(east,a);
        send(south,a,NO,motion(a),"","voted");
        check(data.book.get(a.id)==a && a.proposals.isEmpty(),"one mayor can veto dissolution");
        send(north,a,CONTRIBUTE,null,"20","ok");
        send(north,a,PAYOUT,south.id(),"20","proposed");
        now+=AllianceBook.EXPIRY;
        send(east,a,YES,motion(a),"","expired");
        check(ledger.balance==20 && data.book.reconcile(cities,now,ledger) && a.proposals.isEmpty(),
                "expired ballots cannot move any money");
    }

    private void projections() {
        var state=project(north,east);
        var book=data.book;
        send(north,state,INVITE,south.id(),"","proposed");
        check(AllianceService.inviteCandidates(book,state,cities.values(),"").size()==1,
                "invitation already before the council is hidden");
        check(AllianceService.inviteCandidates(book,null,cities.values(),"").size()==2,
                "public list does not reveal the pending invitation");
        vote(east,state);
        check(AllianceService.inviteCandidates(book,state,cities.values(),"Sou").isEmpty(),
                "already invited city is not offered again");
        var delegate=resident(north);
        send(north,state,REPRESENTATIVE,delegate,"","ok");
        send(north,state,FOUND,north.id(),"Law","proposed");
        var before=Map.copyOf(state.proposals);
        vote(east,state);
        check(AllianceService.ballotRecipients(book,state,cities,before).equals(Set.of(north.owner(),east.owner())),
                "final founding result reaches mayors even with a delegate");
        send(east,state,CHARTER,null,"New law","proposed");
        check(AllianceService.ballotRecipients(book,state,cities,Map.of()).equals(Set.of(delegate,east.owner())),
                "ordinary proposals reach representatives");
    }

    private void decisions() {
        var a=project(north,east);
        check(a.history.getFirst().kind()==INVITE && a.history.getFirst().yes()==1,"instant decision recorded");
        send(north,a,RESOLUTION,null,"Railway","state_only");
        send(north,a,INVITE,south.id(),"","proposed");
        send(north,a,FOUND,north.id(),"Rules","proposed");
        var founding=a.proposals.values().stream().filter(p -> p.kind==FOUND).findFirst().orElseThrow().id;
        send(east,a,YES,founding,"","voted");
        check(a.history.size()==3 && a.history.getFirst().kind()==FOUND
                && a.history.stream().filter(d -> d.outcome()==CouncilMinutes.Outcome.CANCELLED).count()==1,
                "founding retires competing invitations without cancelling itself");
        var legacy=data.save(new CompoundTag(),null);
        legacy.getList("Alliances",10).getCompound(0).remove("CouncilHistory");
        check(AllianceSavedData.load(legacy,null).book.get(a.id).history.isEmpty(),"legacy states start with no minutes");
        send(north,a,RESOLUTION,null,"   ","invalid");
        send(north,a,RESOLUTION,null,"§test","invalid");
        send(north,a,RESOLUTION,null,"x".repeat(257),"invalid");
        send(north,resident(north),command(a,RESOLUTION,null,"Bridge"),"council_only");
        send(north,a,RESOLUTION,null,"Bridge","proposed");
        send(north,a,RESOLUTION,null,"Railway","pending");
        send(east,a,RESOLUTION,null,"bridge","pending");
        a=reload(a);
        var id=motion(a);
        var p=a.proposals.get(id);
        var seats=CouncilMinutes.rollCall(p,cities);
        check(north.id().equals(p.sponsor()) && seats.getFirst().vote()==1 && seats.getLast().vote()==0,
                "live roll call and automatic sponsor vote survive save");
        send(east,a,WITHDRAW,id,"","permission");
        send(north,resident(north),command(a,WITHDRAW,id,""),"permission");
        send(north,a,WITHDRAW,id,"","ok");
        check(a.history.getFirst().outcome()==CouncilMinutes.Outcome.WITHDRAWN,"withdraw before a second vote");
        send(east,a,YES,id,"","expired");
        send(east,a,RESOLUTION,null,"Station","proposed");
        send(north,a,NO,motion(a),"","voted");
        var rejected=a.history.getFirst();
        check(rejected.outcome()==CouncilMinutes.Outcome.REJECTED && rejected.no()==1
                && rejected.sponsor().equals("East"),"rejection names the proposing city");
        send(east,a,RESOLUTION,null,"Station","proposed");
        now+=AllianceBook.EXPIRY+1000;
        check(data.book.reconcile(cities,now,ledger) && a.history.getFirst().outcome()==CouncilMinutes.Outcome.EXPIRED
                && a.history.getFirst().closed()==now-1000,"expiry at deadline");
        send(north,a,INVITE,south.id(),"","proposed");
        vote(east,a);
        send(north,a,RESOLUTION,null,"Bridge","proposed");
        send(south,a,ACCEPT,null,"","ok");
        check(a.history.getFirst().outcome()==CouncilMinutes.Outcome.CANCELLED && a.history.getFirst().seats().size()==2,
                "joining a state invalidates old ballots");
        send(north,a,RESOLUTION,null,"Bridge","proposed");
        id=motion(a);
        var withdrawal=command(a,WITHDRAW,id,"");
        send(south,a,NO,id,"","voted");
        send(north,north.owner(),withdrawal,"stale");
        send(north,a,WITHDRAW,id,"","permission");
        vote(east,a);
        var passed=a.history.getFirst();
        check(passed.yes()==2 && passed.no()==1 && passed.needed()==2 && passed.outcome()==CouncilMinutes.Outcome.PASSED
                && ledger.transfers.isEmpty() && a.charter.equals("Rules"),"unfunded agreement has no side effects");
        send(north,a,RENAME,null,"New state","proposed");
        vote(east,a);
        check(a.history.getFirst().previousName().equals("North"),"old name recorded before the change");
        send(north,a,RESOLUTION,null,"Square","proposed");
        send(north,a,REPRESENTATIVE,resident(north),"","ok");
        check(a.history.getFirst().outcome()==CouncilMinutes.Outcome.CANCELLED,"new delegate does not inherit ballot");
        send(south,a,LEAVE,null,"","left");
        a=reload(a);
        check(a.history.contains(passed) && a.history.contains(rejected),"historical votes keep the original seats");
        check(!AllianceService.summary(a,cities).contains("CouncilHistory"),"minutes excluded from public profile");
        send(north,a,REPRESENTATIVE,north.owner(),"","ok");
        for(int i=0;i<CouncilMinutes.LIMIT+1;i++){
            send(north,a,RESOLUTION,null,"Resolution "+i,"proposed");
            vote(east,a);
        }
        a=reload(a);
        check(a.history.size()==CouncilMinutes.LIMIT && a.history.getLast().text().equals("Resolution 1"),
                "archive drops oldest entries");
    }

    static void run() {
        var test=new StateCheck();
        var projections=new StateCheck();
        var decisions=new StateCheck();
        decisions.decisions();
        projections.projections();
        test.treasury(test.diplomacy(test.council(test.foundation())));
        test.threeCities();
        try { test.storage(); } catch(IOException ex) { throw new AssertionError(ex); }
        System.out.println("PASS: "+(test.checks+projections.checks+decisions.checks)+" state founding, council, trust, government and treasury checks");
    }
}
