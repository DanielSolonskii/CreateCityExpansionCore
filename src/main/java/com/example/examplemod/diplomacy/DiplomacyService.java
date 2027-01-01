package com.example.examplemod.diplomacy;

import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.diplomacy.TreatyBook.*;
import com.example.examplemod.economy.EconomyManager;
import java.util.*;
import net.minecraft.commands.Commands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class DiplomacyService {
    private DiplomacyService() {}

    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("diplomacy").executes(context->{
            handle(context.getSource().getPlayerOrException(),null);
            return 1;
        }));
    }

    /** Access checks also test the exact wall clock. This only retires stale records and records history. */
    @SubscribeEvent public static void maintain(ServerTickEvent.Post event) {
        var s=event.getServer();
        if (s.getTickCount()%1200!=0 || s.overworld()==null) return;
        try {
            var book=EconomyManager.get(s.overworld()).treaties();
            if (!book.current().isEmpty()) book.reconcile(CityManager.get(s.overworld()),System.currentTimeMillis());
        } catch (IllegalStateException unavailable) {
            com.mojang.logging.LogUtils.getLogger().warn("Treaty maintenance postponed, storage unavailable",unavailable);
        }
    }

    static void handle(ServerPlayer player, DiplomacyNetwork.Request request) {
        if (player instanceof FakePlayer) return;
        var server=player.getServer();
        var out=new CompoundTag();
        if (request==null) out.putBoolean("Open",true);
        else out.putUUID("Token",request.token());
        var budget=player.getPersistentData();
        long second=net.minecraft.Util.getMillis()/1000;
        if (second!=budget.getLong("TreatyWindow")) {
            budget.putLong("TreatyWindow",second);
            budget.putInt("TreatyRequests",0);
        }
        int count=budget.getInt("TreatyRequests");
        if (count>=8) {
            if (count==8) {
                budget.putInt("TreatyRequests",9);
                out.putString("Result","busy");
                PacketDistributor.sendToPlayer(player,new DiplomacyNetwork.State(out));
            }
            return;
        }
        budget.putInt("TreatyRequests",count+1);
        var cities=CityManager.get(server.overworld());
        UUID actor=player.getUUID();
        var own=cities.getMemberCity(actor);
        if (own==null || !own.hasPrimaryMember(actor)) {
            out.putString("Result","permission");
        } else {
            var cmd=request==null ? new Command(Action.VIEW,null,0,null,null,null,0,0,"") : request.command();
            if (cmd.action()==Action.VIEW && cmd.other()!=null) out.putUUID("Selected",cmd.other());
            long now=System.currentTimeMillis();
            try {
                var economy=EconomyManager.get(server.overworld());
                var book=economy.treaties();
                String result="ok";
                if (!book.available()) result="unavailable";
                else if (cmd.action()!=Action.VIEW) {
                    var author=PlayerNames.name(player);
                    if ((cmd.action()==Action.GRANT || cmd.action()==Action.REVOKE) && cmd.other()!=null
                            && own.hasPrimaryMember(cmd.other())) author+=" → "+PlayerNames.name(server,cmd.other());
                    result=book.apply(cities,actor,own,cmd,author,now);
                    if ("ok".equals(result)) notifyMayor(server,cities,own,book.history().iterator().next());
                } else book.reconcile(cities,now);
                out.putString("Result",result);
                snapshot(server,cities,own,actor,economy,now,out);
            } catch (IllegalStateException unavailable) {
                out.putString("Result","unavailable");
                com.mojang.logging.LogUtils.getLogger().warn("Cannot access diplomacy",unavailable);
            }
        }
        PacketDistributor.sendToPlayer(player,new DiplomacyNetwork.State(out));
    }

    private static void notifyMayor(MinecraftServer server, CityManager cities, City own, CompoundTag event) {
        UUID id=event.getUUID("Owner");
        City other=cities.getCity(id.equals(own.getId()) ? event.getUUID("Guest") : id);
        if (other==null) return;
        var notice=Component.translatable("gui.createcityexpansioncore.treaty.notice",own.getName())
                .withStyle(style->style.withClickEvent(new net.minecraft.network.chat.ClickEvent(
                        net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,"/diplomacy")));
        for (var member : other.getPrimaryMembers()) {
            if (!member.isOwner() && !member.isAdmin()) continue;
            var player=server.getPlayerList().getPlayer(member.getPlayerId());
            if (player!=null) player.sendSystemMessage(notice);
        }
    }

    private static CompoundTag row(UUID id, String name) {
        var t=new CompoundTag();
        t.putUUID("Id",id);
        t.putString("Name",name);
        return t;
    }

    public static void snapshot(MinecraftServer server, CityManager cities, City own, UUID actor,
                                EconomyManager economy, long now, CompoundTag out) {
        if (own==null || !own.hasPrimaryMember(actor) || cities.getCity(own.getId())!=own) return;
        UUID city=own.getId();
        boolean mayor=own.isAdmin(actor);
        out.putUUID("Own",city);
        out.putString("OwnName",own.getName());
        out.putBoolean("Mayor",mayor);
        out.putLong("Now",now);
        if (mayor) out.putLong("Balance",economy.treasury(city));
        var partners=new ListTag();
        cities.getCities().stream().filter(c->!city.equals(c.getId()))
                .sorted(Comparator.comparing(City::getName,String.CASE_INSENSITIVE_ORDER))
                .limit(1024).forEach(c->partners.add(row(c.getId(),c.getName())));
        out.put("Cities",partners);
        var sites=new ListTag();
        for (var site:cities.estates().list(city)) sites.add(row(site.id(),site.name()));
        out.put("Estates",sites);
        var members=new ListTag();
        if (mayor) for (var m:own.getPrimaryMembers()) {
            UUID id=m.getPlayerId();
            if (!actor.equals(id)) members.add(row(id,PlayerNames.name(server,id)));
            if (members.size()>=256) break;
        }
        out.put("Residents",members);
        var current=new ListTag();
        for (var p:economy.treaties().current()) {
            if (!p.party(city)) continue;
            var t=p.describe();
            var owner=cities.getCity(p.owner);
            var guest=cities.getCity(p.guest);
            if (owner!=null) t.putString("OwnerName",owner.getName());
            if (guest!=null) t.putString("GuestName",guest.getName());
            if (p.estate!=null && cities.estates().byId(p.estate)!=null)
                t.putString("EstateName",cities.estates().byId(p.estate).name());
            t.putBoolean("SignedByUs",!city.equals(p.next));
            var builders=new ListTag();
            for (var id:p.builders) builders.add(row(id,PlayerNames.name(server,id)));
            t.put("Builders",builders);
            current.add(t);
        }
        out.put("Treaties",current);
        var history=new ListTag();
        for (var e:economy.treaties().history()) {
            if (!city.equals(e.getUUID("Owner")) && !city.equals(e.getUUID("Guest"))) continue;
            history.add(e.copy());
            if (history.size()>=96) break;
        }
        out.put("History",history);
    }
}
