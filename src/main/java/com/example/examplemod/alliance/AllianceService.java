package com.example.examplemod.alliance;

import com.example.examplemod.city.*;
import com.example.examplemod.network.*;
import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.economy.StateTreasuries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Public identity and member-only council/chat are deliberately different projections. No bridge/outbox. */
public final class AllianceService {
    private AllianceService(){}
    public static AllianceBook.CityRef cityRef(City city) {
        var members = new HashSet<UUID>();
        var administrators = new HashSet<UUID>();
        members.add(city.getOwner());
        administrators.add(city.getOwner());
        for (var member : city.getPrimaryMembers()) {
            members.add(member.getPlayerId());
            if (member.isAdmin()) administrators.add(member.getPlayerId());
        }
        return new AllianceBook.CityRef(city.getId(), city.getName(), city.getOwner(), members, administrators);
    }

    public static Map<UUID,AllianceBook.CityRef> directory(CityManager manager){
        var out = new LinkedHashMap<UUID,AllianceBook.CityRef>();
        for (var city : manager.getCities()) out.put(city.getId(), cityRef(city));
        return out;
    }
    public static boolean mayReadPrivate(AllianceBook.Alliance alliance,AllianceBook.CityRef own,UUID actor){return alliance!=null&&own!=null&&own.members().contains(actor)&&alliance.cities.contains(own.id());}
    public static CompoundTag summary(AllianceBook.Alliance a,Map<UUID,AllianceBook.CityRef> cities){
        var t=new CompoundTag();t.putUUID("Id",a.id);t.putString("Name",a.name);t.putString("Description",a.description);t.putInt("Color",a.color);t.putInt("Emblem",a.emblem);t.putLong("Revision",a.revision);
        t.putBoolean("Founded", a.founded);
        if (a.founded) {
            t.putString("ProjectName",a.projectName);
            t.putString("Charter", a.charter);
            if (a.capital != null) t.putUUID("Capital", a.capital);
            if (a.leader != null && a.leaderCity != null) {
                t.putUUID("Leader", a.leader);
                t.putUUID("LeaderCity", a.leaderCity);
                t.putLong("TermEnds", a.termEnds);
            }
        }
        var members=new ListTag();for(UUID id:a.cities){var c=cities.get(id);if(c==null)continue;var m=new CompoundTag();m.putUUID("Id",id);m.putString("Name",c.name());members.add(m);}t.put("Cities",members);return t;
    }
    private static CompoundTag summary(MinecraftServer server, AllianceBook.Alliance a,
                                       Map<UUID,AllianceBook.CityRef> cities) {
        var tag = summary(a, cities);
        if (tag.hasUUID("Leader")) tag.putString("LeaderName", PlayerNames.name(server, a.leader));
        return tag;
    }

    public static void publishFoundation(MinecraftServer server, AllianceBook.Alliance state,
                                         Map<UUID,AllianceBook.CityRef> cities, UUID actor, long now) {
        var capital = cities.get(state.capital);
        if (capital != null) CityGazette.get(server).publish(CityGazette.Kind.ALLIANCE, capital.id(), actor,
                state.name, capital.name(), now);
    }

    private static void government(CompoundTag out, AllianceBook book, AllianceBook.Alliance selected,
                                   AllianceBook.CityRef own, UUID actor, Map<UUID,AllianceBook.CityRef> cities,
                                   EconomyManager economy) {
        if (!selected.founded) return;
        out.putBoolean("LeaderRole", actor.equals(selected.leader) && own.id().equals(selected.leaderCity));
        if (own.isAdmin(actor)) out.putLong("CityBalance", economy.treasury(own.id()));
        StateTreasuries funds = economy.states();
        out.putLong("Balance", funds.balance(selected.id));
        out.putLong("DefenceHold",funds.reserved(selected.id));
        out.putLong("DefenceUntil",funds.reserveUntil(selected.id));
        out.putLong("WarDebt", funds.debt(selected.id));
        out.putBoolean("WarObligations", funds.hasWarObligations(selected.id));
        var log = new ListTag();
        for (var entry : funds.history(selected.id)) {
            var row = new CompoundTag();
            var city = cities.get(entry.city());
            row.putString("CityName", city == null ? "—" : city.name());
            row.putLong("Amount", entry.amount());
            row.putLong("Time", entry.time());
            log.add(row);
        }
        out.put("TreasuryLog", log);
        var states = new ListTag();
        var trusted = new ListTag();
        for (var other : book.all()) {
            if (other == selected || !other.founded) continue;
            var row = new CompoundTag();
            row.putUUID("Id", other.id);
            row.putString("Name", other.name);
            row.putBoolean("Mutual", other.trusts.contains(selected.id));
            row.putBoolean("Access", selected.access.getOrDefault(own.id(), Set.of()).contains(other.id));
            states.add(row);
            if (selected.trusts.contains(other.id)) trusted.add(row.copy());
        }
        out.put("States", states);
        out.put("Trusts", trusted);
    }

    /** A final vote removes its proposal before the inbox is updated. Keep the original electorate. */
    public static Set<UUID> ballotRecipients(AllianceBook book, AllianceBook.Alliance state,
            Map<UUID, AllianceBook.CityRef> cities, Map<UUID, AllianceBook.Proposal> before) {
        Set<UUID> recipients = new LinkedHashSet<>();
        for (var proposal : before.values()) {
            if (!state.proposals.containsKey(proposal.id))
                addVoters(recipients, book, state, cities, proposal);
        }
        for (var proposal : state.proposals.values()) {
            if (!before.containsKey(proposal.id))
                addVoters(recipients, book, state, cities, proposal);
        }
        return recipients;
    }

    private static void addVoters(Set<UUID> recipients, AllianceBook book, AllianceBook.Alliance state,
            Map<UUID, AllianceBook.CityRef> cities, AllianceBook.Proposal proposal) {
        for (UUID id : proposal.electorate) {
            var city = cities.get(id);
            if (city == null || !state.cities.contains(id)) continue;
            UUID seat = book.representative(state,city);
            if (proposal.mayors() || seat.equals(city.owner())) recipients.addAll(city.administrators());
            else recipients.add(seat);
        }
    }

    static ListTag inviteCandidates(AllianceBook book, AllianceBook.Alliance privateView,
            Collection<AllianceBook.CityRef> cities, String search) {
        Set<UUID> excluded = new HashSet<>();
        if (privateView != null) {
            excluded.addAll(privateView.invitations.keySet());
            for (var proposal : privateView.proposals.values())
                if (proposal.kind == AllianceBook.Action.INVITE) excluded.add(proposal.target);
        }
        var candidates = new ListTag();
        String filter = search.toLowerCase(Locale.ROOT);
        for (var city : cities) {
            if (excluded.contains(city.id()) || book.city(city.id()) != null
                    || !city.name().toLowerCase(Locale.ROOT).contains(filter)) continue;
            var row = new CompoundTag();
            row.putUUID("Id",city.id());
            row.putString("Name",city.name());
            candidates.add(row);
            if (candidates.size() == 128) break;
        }
        return candidates;
    }

    /** A bounded 9 by 7 preview of this city's own plots and national land. No chunk loads. */
    static void mapSeat(CompoundTag row, City city, UUID country, StateLand land) {
        var seat=city.getPylonPlot();
        row.putString("SeatDimension",seat.dimension().toString());
        row.putInt("SeatX",seat.plotX());
        row.putInt("SeatZ",seat.plotZ());
        var plots=city.getClaimedPlots();
        row.putInt("PrivateCount",plots.size());
        long town=0, territory=0;
        for(int i=0;i<63;i++){
            var cell=seat.offset(i%9-4,i/9-3);
            if(plots.contains(cell))town|=1L<<i;
            else if(country.equals(land.owner(cell)))territory|=1L<<i;
        }
        row.putLong("TownMask",town);
        row.putLong("LandMask",territory);
    }

    public static void handle(ServerPlayer p,AllianceRequestPayload request){
        if(p instanceof net.neoforged.neoforge.common.util.FakePlayer)return;
        var budget=p.getPersistentData();long second=net.minecraft.Util.getMillis()/1000;if(budget.getLong("CCECAllianceWindow")!=second){budget.putLong("CCECAllianceWindow",second);budget.putInt("CCECAllianceRequests",0);}
        int count=budget.getInt("CCECAllianceRequests");var c=request.command();var out=new CompoundTag();out.putUUID("Request",c.request());
        if(count>=8){out.putString("Result","busy");PacketDistributor.sendToPlayer(p,new AllianceStatePayload(out));return;}budget.putInt("CCECAllianceRequests",count+1);
        var server=p.getServer();var manager=CityManager.get(server.overworld());var cities=directory(manager);var realOwn=manager.getMemberCity(p.getUUID());var own=realOwn==null?null:cities.get(realOwn.getId());
        var data = AllianceSavedData.tryGet(server);
        if (data == null) {
            out.putString("Action", c.action().name());
            out.putString("Result", "unavailable");
            PacketDistributor.sendToPlayer(p, new AllianceStatePayload(out));
            return;
        }
        var economy = EconomyManager.get(server.overworld());
        var book=data.book;long now=System.currentTimeMillis();if(book.reconcile(cities,now,economy.states()))data.setDirty();String result="ok";
        boolean mutation=c.action()!=AllianceBook.Action.VIEW&&c.action()!=AllianceBook.Action.DIRECTORY&&c.action()!=AllianceBook.Action.PLAYER;
        var prior=c.alliance()==null?null:book.get(c.alliance());
        var oldInvites=prior==null?Set.<UUID>of():new HashSet<>(prior.invitations.keySet());
        Map<UUID,AllianceBook.Proposal> oldProposals=prior==null?Map.of():Map.copyOf(prior.proposals);
        if(mutation){
            boolean foundedBefore = prior != null && prior.founded;
            boolean targetRequired=switch(c.action()){case INVITE,EXCLUDE,YES,NO,REPRESENTATIVE->true;default->false;};
            if(targetRequired&&c.target()==null)result="invalid";
            else if(c.action()==AllianceBook.Action.CHAT&&budget.getLong("CCECAllianceChatAfter")>now)result="busy";
            else {result=book.apply(c,p.getUUID(),own,cities,PlayerNames.name(p),now,economy.states());if(result.equals("sent"))budget.putLong("CCECAllianceChatAfter",now+700);}
            if(Set.of("ok","created","sent","left","voted","proposed").contains(result))data.setDirty();
            if (c.action()==AllianceBook.Action.ACCEPT && "ok".equals(result) && prior.founded)
                CityGazette.get(server).publish(CityGazette.Kind.ALLY,own.id(),p.getUUID(),own.name(),prior.name,
                        Integer.toString(prior.cities.size()),now);
            if (!foundedBefore && prior != null && prior.founded) publishFoundation(server, prior, cities, p.getUUID(), now);
        }
        if(mutation&&Set.of("ok","proposed","voted","sent").contains(result)&&prior!=null){
            var inbox=com.example.examplemod.community.CommunityInbox.get(server);
            for (UUID city : prior.invitations.keySet()) {
                if (oldInvites.contains(city) || !cities.containsKey(city)) continue;
                for (UUID recipient : cities.get(city).administrators())
                    inbox.add(recipient,c.request(),"alliance_invite",p.getUUID(),null,prior.id,prior.name,now);
            }
            boolean newVote=prior.proposals.keySet().stream().anyMatch(id->!oldProposals.containsKey(id));
            for (UUID recipient : ballotRecipients(book,prior,cities,oldProposals))
                inbox.add(recipient,c.request(),newVote?"council_proposal":"council_closed",p.getUUID(),null,prior.id,prior.name,now);
            if(result.equals("sent"))for(UUID city:prior.cities){var ref=cities.get(city);if(ref!=null)for(UUID member:ref.members())if(!member.equals(p.getUUID()))inbox.add(member,c.request(),"alliance_message",p.getUUID(),null,prior.id,prior.name,now);}
        }
        out.putString("Result",result);out.putString("Action",c.action().name());
        if(own!=null){out.putUUID("OwnCity",own.id());out.putBoolean("Owner",own.isAdmin(p.getUUID()));out.putString("OwnCityName",own.name());var ownAlliance=book.city(own.id());if(ownAlliance!=null){out.putUUID("OwnAlliance",ownAlliance.id);out.put("OwnSummary",summary(server,ownAlliance,cities));}}
        var selected=c.alliance()==null?null:book.get(c.alliance());
        if(c.action()==AllianceBook.Action.CREATE&&own!=null)selected=book.city(own.id());
        if(c.action()==AllianceBook.Action.PLAYER){var target=c.target()==null?null:manager.getMemberCity(c.target());selected=target==null?null:book.city(target.getId());if(c.target()!=null)out.putUUID("Player",c.target());}
        else if(c.action()==AllianceBook.Action.VIEW&&c.target()!=null)selected=book.city(c.target());
        else if(c.action()!=AllianceBook.Action.DIRECTORY&&c.alliance()==null&&selected==null&&own!=null)selected=book.city(own.id());
        if(selected!=null){out.put("Alliance",summary(server,selected,cities));boolean member=c.action()!=AllianceBook.Action.PLAYER&&mayReadPrivate(selected,own,p.getUUID());out.putBoolean("Member",member);out.putBoolean("Council",member&&book.council(selected,own,p.getUUID()));out.putBoolean("Invited",own!=null&&selected.invitations.containsKey(own.id()));
            var members=new ListTag();for(UUID id:selected.cities){var city=cities.get(id);if(city==null)continue;var t=new CompoundTag();t.putUUID("Id",id);t.putString("Name",city.name());UUID representative=book.representative(selected,city);t.putUUID("Representative",representative);
                var memberCity=manager.getCity(id);
                if(member && selected.founded && memberCity!=null)
                    mapSeat(t,memberCity,selected.id,manager.stateLand());
                if(memberCity!=null)t.putInt("CityColor",memberCity.getColorRgb());
                t.putString("RepresentativeName",PlayerNames.name(server,representative));members.add(t);}out.put("Cities",members);
            if(member){
                government(out, book, selected, own, p.getUUID(), cities, economy);
                if(selected.founded){
                    out.putInt("LandUsed",manager.stateLand().markedCount(selected.id));
                    out.putInt("LandLimit",StateLand.LIMIT);
                }
                var proposals=new ListTag();for(var proposal:selected.proposals.values()){
                    var t=new CompoundTag();
                    var sponsor=proposal.sponsor()==null?null:cities.get(proposal.sponsor());
                    t.putString("Sponsor",sponsor==null?"—":sponsor.name());
                    t.putBoolean("CanWithdraw",book.canWithdraw(selected,own,p.getUUID(),proposal));
                    t.putBoolean("Sponsored",own.id().equals(proposal.sponsor()));
                    t.put("Seats",CouncilMinutes.writeSeats(CouncilMinutes.rollCall(proposal,cities)));
                    t.putUUID("Id",proposal.id);
                    t.putString("Kind",proposal.kind.name());
                    t.putString("Text",proposal.text);
                    if(proposal.kind==AllianceBook.Action.FOUND)t.putString("StateName",proposal.stateName);
                    t.putInt("Color", proposal.color);
                    t.putInt("Emblem", proposal.emblem);
                    if(proposal.target!=null){
                        t.putUUID("Target",proposal.target);
                        var city = cities.get(proposal.target);
                        var other = book.get(proposal.target);
                        String name = switch (proposal.kind) {
                            case TRUST, UNTRUST -> other == null ? "—" : other.name;
                            default -> city == null ? "—" : city.name();
                        };
                        t.putString("TargetName", name);
                    }
                    t.putInt("Yes",proposal.yes());t.putInt("No",proposal.no());t.putInt("Needed",proposal.majority());t.putLong("Expires",proposal.expires);t.putInt("Remaining",proposal.electorate.size()-proposal.votes.size());
                    if(proposal.votes.containsKey(own.id()))t.putBoolean("CityVote",proposal.votes.get(own.id()));
                    t.putBoolean("Eligible",proposal.electorate.contains(own.id()));
                    t.putBoolean("CanVote",book.canVote(selected,own,p.getUUID(),proposal));proposals.add(t);}out.put("Proposals",proposals);
                if(c.action()!=AllianceBook.Action.CHAT && c.action()!=AllianceBook.Action.REACT) {
                    var history=new ListTag();
                    for (var minutes : selected.history) {
                        var row=minutes.save();
                        row.putInt("Yes",minutes.yes());
                        row.putInt("No",minutes.no());
                        row.putInt("Needed",minutes.needed());
                        if(minutes.candidate()!=null) row.putString("CandidateName",PlayerNames.name(server,minutes.candidate()));
                        history.add(row);
                    }
                    out.put("CouncilHistory",history);
                }
                var invites=new ListTag();selected.invitations.forEach((id,expiry)->{var t=new CompoundTag();t.putUUID("Id",id);t.putString("Name",cities.get(id).name());t.putLong("Expires",expiry);invites.add(t);});out.put("Outgoing",invites);
                int total=selected.chat.size(),page=Math.min(request.chatPage(),Math.max(0,(total-1)/40));out.putInt("ChatPage",page);out.putInt("ChatTotal",total);var messages=new ListTag();for(int i=Math.max(0,total-(page+1)*40);i<total-page*40;i++){var m=selected.chat.get(i);var t=new CompoundTag();t.putUUID("Id",m.id());t.putUUID("Author",m.author());t.putString("Name",PlayerNames.historical(server,m.author(),m.name()));t.putString("CityName",cities.containsKey(m.city())?cities.get(m.city()).name():"");t.putString("Text",m.text());t.putLong("Time",m.time());m.reactions().writeSummary(t,p.getUUID());messages.add(t);}out.put("Chat",messages);
                if(own.isAdmin(p.getUUID())){var representatives=new ListTag();for(UUID id:own.members()){var t=new CompoundTag();t.putUUID("Id",id);t.putString("Name",PlayerNames.name(server,id));representatives.add(t);if(representatives.size()==64)break;}out.put("Representatives",representatives);}
            }
        }
        var incoming=new ListTag();if(own!=null)for(var a:book.all())if(a.invitations.containsKey(own.id())){incoming.add(summary(a,cities));if(incoming.size()==32)break;}out.put("Incoming",incoming);
        var list=new ArrayList<>(book.all());int page=Math.min(request.page(),Math.max(0,(list.size()-1)/32));out.putInt("DirectoryPage",page);out.putInt("DirectoryTotal",list.size());var directory=new ListTag();for(int i=page*32;i<Math.min(list.size(),(page+1)*32);i++)directory.add(summary(list.get(i),cities));out.put("Directory",directory);
        if(c.action()==AllianceBook.Action.VIEW || c.action()==AllianceBook.Action.DIRECTORY || c.action()==AllianceBook.Action.INVITE)
            out.put("Candidates",inviteCandidates(book,out.getBoolean("Member") ? selected : null,
                    cities.values(),c.action()==AllianceBook.Action.VIEW ? c.text() : ""));
        PacketDistributor.sendToPlayer(p,new AllianceStatePayload(out));
    }
}
