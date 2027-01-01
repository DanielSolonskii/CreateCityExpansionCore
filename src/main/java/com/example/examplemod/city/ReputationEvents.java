package com.example.examplemod.city;

import com.example.examplemod.auth.PlayerNames;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static com.example.examplemod.city.ReputationRules.*;
import static com.example.examplemod.city.ReputationScore.Axis.*;
import static com.example.examplemod.city.ReputationData.*;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class ReputationEvents {
    private ReputationEvents() {}

    static boolean eligible(ServerPlayer p) {
        return !(p instanceof FakePlayer) && !p.isCreative() && !p.isSpectator();
    }

    @SubscribeEvent public static void start(ServerStartedEvent event) {
        var server=event.getServer();
        var data=get(server);
        WarService.book(server).reputation=data;
        data.minute(server,System.currentTimeMillis());
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var server=event.getServer();
        if (server.getTickCount()%1200==0) get(server).minute(server,System.currentTimeMillis());
    }

    @SubscribeEvent public static void craft(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var result=event.getCrafting();
        var grid=event.getInventory();
        for (int i=0;i<grid.getContainerSize();i++)
            if (grid.getItem(i).is(result.getItem())) return;
        ReputationProduction.crafted(player.serverLevel(),player.blockPosition(),player,result);
    }

    @SubscribeEvent public static void damage(LivingDamageEvent.Post event) {
        if (event.getNewDamage()<=0 || !(event.getEntity() instanceof ServerPlayer victim)
                || !(event.getSource().getEntity() instanceof ServerPlayer attacker)
                || attacker==victim || !eligible(attacker) || !eligible(victim)) return;
        var data=get(attacker.serverLevel().getServer());
        long now=System.currentTimeMillis();
        var from=attacker.getUUID();
        var to=victim.getUUID();
        if (now-data.attacks.getOrDefault(new Pair(to,from),0L)>=DEFENCE.get()*1000L)
            data.attacks.put(new Pair(from,to),now);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer killer) || !eligible(killer)
                || event.getEntity()==killer) return;
        var server=killer.serverLevel().getServer();
        var cities=CityManager.get(server.overworld());
        var from=killer.getUUID();
        var city=cities.getMemberCity(from);
        if (city==null || !city.hasPrimaryMember(from)) return;
        long now=System.currentTimeMillis();
        var data=get(server);
        var wars=WarService.book(server);
        Cause cause;
        if (event.getEntity() instanceof ServerPlayer victim && eligible(victim)) {
            var to=victim.getUUID();
            var pair=new Pair(from,to);
            boolean defending=now-data.attacks.getOrDefault(new Pair(to,from),0L)<DEFENCE.get()*1000L;
            data.attacks.remove(pair);
            data.attacks.remove(new Pair(to,from));
            if (now-data.kills.getOrDefault(pair,0L)<REPEAT.get()*1000L) return;
            data.kills.put(pair,now);
            cause=wars.combatRole(from,to);
            if (cause==null) {
                var other=cities.getMemberCity(to);
                var politics=cities.stateLand().politics();
                var state=politics==null?null:politics.city(city.getId());
                if (defending) cause=Cause.SELF_DEFENCE;
                else if (other==null || !other.hasPrimaryMember(to)) cause=Cause.KILL;
                else if (city==other) cause=Cause.RESIDENT;
                else if (wars.neutral(other.getId())) cause=Cause.NEUTRAL;
                else if (state!=null && state.cities.contains(other.getId())) cause=Cause.ALLY;
                else if (other==cities.getCityAt(victim.level().dimension().location(),victim.blockPosition())) cause=Cause.HOME;
                else cause=Cause.KILL;
            }
        } else if (event.getEntity() instanceof Villager) cause=Cause.VILLAGER;
        else return;
        charge(data.score(wars,city.getId(),now),AGGRESSION,cause,cost(cause),
                cause!=Cause.SELF_DEFENCE && cause!=Cause.DEFENSIVE," · "+PlayerNames.name(killer));
    }

    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("reputation")
                .executes(ctx->show(ctx.getSource(),null))
                .then(Commands.argument("city",StringArgumentType.greedyString())
                        .executes(ctx->show(ctx.getSource(),StringArgumentType.getString(ctx,"city")))));
    }

    static String status(double points) {
        return points>=900?"Миролюбивый":points>=750?"Стабильный":points>=600?"Вооружённый":
                points>=400?"Милитаризированный":points>=200?"Агрессивный":points>0?"Угроза региону":"Город-изгой";
    }

    private static int show(CommandSourceStack source,String name) {
        var server=source.getServer();
        var cities=CityManager.get(server.overworld());
        var player=source.getPlayer();
        var city=name!=null?cities.getCityByName(name):player==null?null:cities.getMemberCity(player.getUUID());
        if (city==null) {
            source.sendFailure(Component.literal("Город не найден. Укажите /reputation <название города>"));
            return 0;
        }
        var wars=WarService.book(server);
        var data=get(server);
        long now=System.currentTimeMillis();
        var score=data.score(wars,city.getId(),now);
        double rate=schedule().rate(now-score.peacefulSince)*(wars.neutral(city.getId())?NEUTRAL_BONUS.get():1);
        String report="§6"+city.getName()+" §f· "+points(score.total())+" / 1000 · "+status(score.total())
                +"\n§7Потери рейтинга по направлениям"
                +"\n§fМилитаризация −"+points(score.loss(PRODUCTION))
                +"\nАгрессия −"+points(score.loss(AGGRESSION))
                +"\nМеждународная репутация −"+points(score.loss(DIPLOMACY))
                +"\n§aВосстановление "+(score.paused?"приостановлено":"+"+points(rate)+" в сутки");
        if (source.hasPermission(2) || player!=null && city.isAdmin(player.getUUID())) {
            report+="\n§7Активных жителей за неделю "+data.active(city,now);
            for (var entry:ReputationDelivery.history(score,6,id->PlayerNames.name(server,id))) report+="\n"+entry;
        }
        source.sendSystemMessage(Component.literal(report));
        return 1;
    }
}
