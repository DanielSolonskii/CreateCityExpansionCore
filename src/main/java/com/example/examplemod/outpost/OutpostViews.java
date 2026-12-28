package com.example.examplemod.outpost;

import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import java.time.*;
import java.time.format.DateTimeFormatter;

final class OutpostViews {
    static String time(long millis) {
        return DateTimeFormatter.ofPattern("dd.MM HH:mm 'МСК'").withZone(ZoneOffset.ofHours(3))
                .format(Instant.ofEpochMilli(millis));
    }
    static void send(ServerPlayer p,String text) {
        p.sendSystemMessage(Component.literal("§6[Аванпост] §f" + text));
    }
    static void buttons(ServerPlayer p,String... entries) {
        var row = Component.empty();
        for (int i = 0; i < entries.length; i+=2) {
            String cmd = "/outpost " + entries[i+1];
            row.append(Component.literal("§b[" + entries[i] + "]  ").withStyle(s -> s
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,cmd))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,Component.literal(cmd)))));
        }
        p.sendSystemMessage(row);
    }
    static void list(ServerPlayer p,OutpostCampaign ctx) {
        if (ctx.data.sites.isEmpty()) send(p,"Пока нет установленных аванпостов.");
        for (var site : ctx.data.sites.values()) {
            ctx.reconcile(site);
            send(p,site.variant() + " • " + site.title() + " " + site.level + " • " + ctx.owner(site)
                    + " • " + site.core().toShortString() + (ctx.data.battles.containsKey(site) ? " §cИдёт бой" : "")
                    + (site.challenger == null ? "" : " §cШтурм " + time(site.opens)));
        }
        if (p.hasPermissions(2)) send(p,"Установка — /outpost preview fort или mine, затем /outpost build с теми же параметрами. Второй вариант — alt.");
    }
    static void menu(ServerPlayer p,OutpostCampaign ctx,OutpostSite site) {
        send(p,"§e" + site.variant() + " §7• §f" + site.title() + " • Ур. " + site.level + "/5");
        send(p,"Владелец — " + ctx.owner(site) + " • Гарнизон — " + ctx.cityName(site.garrison)
                + " • Ядро " + site.core().toShortString());
        send(p,"Захватов " + site.captures + " • Оборон " + site.repelled
                + (site.lastVictory.isBlank() ? "" : " • Последний победитель — " + site.lastVictory));
        for (int i=1;i<=2;i++) {
            String status = site.active(i) ? "§aв строю" : (site.damaged & i)!=0 ? "§cповреждён" : "§7не установлен";
            send(p,site.module(i) + " — " + status);
        }
        var fight = ctx.data.battles.get(site);
        if (fight != null) {
            send(p,(fight.practice ? "Тренировка" : "Штурм") + " • " + fight.attackers.size()
                    + " против " + fight.defenders.size() + " • " + (fight.physics.usingSable() ? "Sable" : "Базовая физика"));
            buttons(p,"Вступить","join","Тактика","help","Выйти","leave");
            return;
        }
        if (site.protectedUntil > ctx.now) send(p,"Защита до " + time(site.protectedUntil));
        if (site.challenger != null) send(p,"Штурм • " + ctx.cityName(site.challenger) + " • " + time(site.opens)
                + " — " + time(site.closes));
        var member = ctx.member(p);
        if (member == null || !site.own(member.getId(),ctx.state(member.getId()))) {
            if (!site.occupied() || site.challenger != null) buttons(p,"Начать штурм","attack","Тактика","help");
            else buttons(p,"Вызов за 8 железа","challenge","Тактика","help");
        } else {
            send(p,"На складе " + (site.spider ? "руды" : "стрел") + " • гарнизон " + site.localStock + " • страна "
                    + site.nationalStock + " • оплачено партий " + site.supplies + "/12");
            if (site.supplies > 0) send(p,"Следующая партия • " + time(site.nextBatch));
            buttons(p,"Поставка 8 угля","supply","Забрать долю","collect","Доля страны","state");
            if (site.level < 5) buttons(p,"Улучшить за " + (site.level*16) + " железа и " + (site.level*8) + " угля","upgrade");
            send(p,"Слоты II / IV • установка 12 железа, ремонт 6. Из двух повреждённых первый ремонт бесплатный.");
            if (site.fitted != 0) send(p,"Для смены специализации снять все модули без возврата — /outpost unfit confirm");
            buttons(p,site.module(1),"a",site.module(2),"b","Тактика","help");
        }
        if (p.hasPermissions(2)) buttons(p,"Тренировка I","test 1","Тренировка V","test 5");
    }
}
