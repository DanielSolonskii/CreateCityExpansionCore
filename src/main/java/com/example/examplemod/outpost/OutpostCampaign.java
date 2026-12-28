package com.example.examplemod.outpost;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.city.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;
import java.util.*;

final class OutpostCampaign {
    final ServerLevel world;
    final OutpostData data;
    final CityManager cities;
    final AllianceBook politics;
    final long now;

    OutpostCampaign(ServerLevel level) {
        world = level.getServer().overworld();
        data = OutpostData.get(world);
        cities = CityManager.get(world);
        politics = OutpostUsers.politics(cities);
        now = System.currentTimeMillis();
    }

    UUID state(UUID city) {
        var entry = politics == null ? null : politics.city(city);
        return entry != null && entry.founded ? entry.id : null;
    }
    String cityName(UUID city) {
        City entry = city == null ? null : cities.getCity(city);
        return entry == null ? "—" : entry.getName();
    }
    String owner(OutpostSite site) {
        if (!site.occupied()) return "Нейтральный";
        var nation = site.state == null || politics == null ? null : politics.get(site.state);
        return nation == null ? cityName(site.garrison) : nation.name;
    }
    City member(ServerPlayer p) { return cities.getMemberCity(p.getUUID()); }
    boolean fighter(ServerPlayer p) {
        return p != null && p.isAlive() && !p.isRemoved() && p.serverLevel() == world
                && !(p instanceof FakePlayer) && !p.isCreative() && !p.isSpectator() && !KnockdownService.downed(p)
                && !OutpostUsers.peaceful(cities,member(p));
    }
    boolean capacity(UUID city, UUID country) {
        int count = 0;
        for (var site : data.sites.values()) if (site.own(city,country)) count++;
        return count < (country == null ? 1 : 3);
    }
    void announce(String message) {
        world.getServer().getPlayerList().broadcastSystemMessage(Component.literal("§6[Аванпост] §f" + message),false);
    }

    void reconcile(OutpostSite site) {
        if (politics == null) return;
        if (site.challenger != null && (site.closes <= now || cities.getCity(site.challenger) == null
                || !Objects.equals(site.challengerState,state(site.challenger)))) {
            site.cancelChallenge();
            data.setDirty();
        }
        if (!site.occupied()) return;
        var nation = site.state == null ? null : politics.get(site.state);
        UUID before = site.garrison;
        UUID stateBefore = site.state;
        if (nation != null && nation.founded) {
            if (!nation.cities.contains(before) || cities.getCity(before) == null) {
                site.garrison = nation.cities.stream().filter(id -> cities.getCity(id) != null)
                        .min(Comparator.comparing(id -> !id.equals(nation.capital))).orElse(null);
            }
        } else {
            if (cities.getCity(before) == null) site.garrison = null;
            site.state = site.garrison == null ? null : state(site.garrison);
        }
        if (site.garrison == null) {
            site.state = null;
            site.cancelChallenge();
            site.protectedUntil = 0;
            site.localStock = site.nationalStock = site.supplies = 0;
        } else if (site.state == null && site.nationalStock > 0) {
            site.localStock += site.nationalStock;
            site.nationalStock = 0;
        }
        if (!Objects.equals(before,site.garrison) || !Objects.equals(stateBefore,site.state)) {
            if (site.own(site.challenger,site.challengerState)) site.cancelChallenge();
            data.setDirty();
        }
        if (site.supplies > 0 && site.nextBatch <= now) {
            site.produce(now);
            data.setDirty();
        }
    }

    String launch(ServerPlayer p, OutpostSite site, boolean declare, int training) {
        if (data.battles.containsKey(site)) return "Бой уже идёт. Используйте /outpost join.";
        if (!OutpostInstallation.loaded(world,site)) return "Подойдите к ядру и дождитесь загрузки арены.";
        if (training > 0) {
            if (!p.hasPermissions(2) || p.isSpectator() || site.challenger != null) return "Тренировка недоступна.";
            return start(p,site,null,null,training);
        }
        var city = member(p);
        if (!fighter(p) || city == null || !city.isAdmin(p.getUUID())) return "Нужен мэр или заместитель боевого города в выживании.";
        UUID id = city.getId(), country = state(id);
        if (site.own(id,country)) return "Это уже ваш аванпост.";
        if (!capacity(id,country)) return "Лимит владений — одно на город или три на государство.";
        if (site.protectedUntil > now) return "После захвата действует защита до " + OutpostViews.time(site.protectedUntil);
        if (declare) {
            if (!site.occupied()) return "На нейтральной точке можно сразу начать штурм.";
            if (site.challenger != null) return "Штурм уже назначен.";
            for (var other : data.sites.values())
                if (id.equals(other.challenger) || country != null && country.equals(other.challengerState))
                    return "У вашей стороны уже есть назначенный штурм.";
            if (!OutpostLoot.pay(p,8,0)) return "Для вызова нужны 8 железных слитков.";
            site.challenger = id;
            site.challengerState = country;
            site.opens = now + OutpostRules.NOTICE;
            site.closes = site.opens + OutpostRules.HOUR;
            data.setDirty();
            announce(city.getName() + " вызывает " + owner(site) + " на бой за «" + site.variant() + "» с "
                    + OutpostViews.time(site.opens) + " до " + OutpostViews.time(site.closes) + ".");
            return "Вызов принят. Состав обороны зафиксирован.";
        }
        if (!OutpostRules.eligible(site,id,country,now)) return "Для атаки нужен вызов и наступление часа штурма.";
        return start(p,site,id,country,0);
    }

    private String start(ServerPlayer p, OutpostSite site, UUID city, UUID state, int training) {
        var resident = data.residents.get(site);
        if (resident != null) resident.hideBoss();
        var battle = new OutpostBattle(world,site,city,state,training,p);
        data.battles.put(site,battle);
        if (training == 0) {
            site.cancelChallenge();
            data.setDirty();
            announce(cityName(city) + " штурмует «" + site.variant() + "» у " + site.core().toShortString()
                    + ". Бойцы обеих сторон могут вступить через /outpost join.");
        }
        return (training > 0 ? "Тренировка без наград. " : "") + battle.help();
    }

    void finish(OutpostBattle battle, boolean victory) {
        var site = battle.site;
        data.battles.remove(site);
        battle.close();
        if (battle.practice) return;
        reconcile(site);
        if (victory && battle.valid(this) && capacity(battle.city,battle.country)) {
            site.capture(battle.city,battle.country,now,cityName(battle.city));
            announce(cityName(battle.city) + " захватывает «" + site.variant() + "». Владелец — " + owner(site)
                    + ". Уровень " + site.level + ". Защита на 48 часов.");
        } else {
            site.repelled++;
            announce("«" + site.variant() + "» устоял. Захват не состоялся.");
        }
        data.setDirty();
    }
}
