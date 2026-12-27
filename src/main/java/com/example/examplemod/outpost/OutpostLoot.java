package com.example.examplemod.outpost;

import com.example.examplemod.city.City;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import java.util.UUID;

/** Physical delivery at the core. Checks both ingredients before any inventory change. */
final class OutpostLoot {
    static boolean pay(ServerPlayer p, int iron, int coal) {
        var inv = p.getInventory();
        if (p.isCreative() || p.isSpectator() || inv.countItem(Items.IRON_INGOT) < iron || inv.countItem(Items.COAL) < coal)
            return false;
        for (int i = 0; i < inv.getContainerSize() && (iron | coal) != 0; i++) {
            var stack = inv.getItem(i);
            if (iron > 0 && stack.is(Items.IRON_INGOT)) {
                int n = Math.min(iron,stack.getCount());
                stack.shrink(n);
                iron -= n;
            } else if (coal > 0 && stack.is(Items.COAL)) {
                int n = Math.min(coal,stack.getCount());
                stack.shrink(n);
                coal -= n;
            }
        }
        inv.setChanged();
        return true;
    }

    static String apply(OutpostCampaign ctx, ServerPlayer p, OutpostSite site, String action) {
        if (ctx.data.battles.containsKey(site)) return "Во время боя склад и мастерская закрыты.";
        City city = ctx.member(p);
        if (city == null || !site.own(city.getId(),ctx.state(city.getId())) || p.isCreative() || p.isSpectator())
            return "Для этого действия нужен житель стороны-владельца в выживании.";
        UUID actor = p.getUUID();
        boolean command = city.isAdmin(actor) && city.getId().equals(site.garrison);
        if ("collect".equals(action) || "state".equals(action)) {
            boolean national = "state".equals(action);
            if (national) {
                var country = site.state == null ? null : ctx.politics.get(site.state);
                if (country == null || !(actor.equals(country.leader) && country.termEnds > ctx.now
                        || city.getId().equals(country.capital) && city.isAdmin(actor)))
                    return "Государственную долю получает глава или администрация столицы.";
            } else if (!command) return "Запасы получает администрация гарнизона.";
            int count = Math.min(64,national ? site.nationalStock : site.localStock);
            if (count < 1) return "Готовой продукции пока нет.";
            Item product = site.spider ? Items.RAW_IRON : Items.ARROW;
            ItemStack stack = new ItemStack(product,count);
            p.getInventory().add(stack);
            int taken = count - stack.getCount();
            if (taken == 0) return "Освободите место в инвентаре.";
            if (national) site.nationalStock -= taken;
            else site.localStock -= taken;
            ctx.data.setDirty();
            return "Получено " + taken + (site.spider ? " ед. руды." : " стрел.");
        }
        if ("supply".equals(action)) {
            if (site.supplies >= 12 || site.localStock + site.nationalStock > 700) return "Склад заполнен.";
            if (!pay(p,0,8)) return "Для одной партии нужно 8 угля.";
            if (site.supplies++ == 0) site.nextBatch = ctx.now + OutpostRules.PRODUCTION;
            ctx.data.setDirty();
            return "Топливо принято. Партия будет готова через 30 минут после предыдущей.";
        }
        if (!command) return "Мастерской управляет мэр гарнизона или заместитель.";
        if (site.challenger != null) return "На время вызова улучшения зафиксированы.";
        if ("upgrade".equals(action)) {
            if (site.level >= 5) return "Максимальный уровень.";
            if (!pay(p,16*site.level,8*site.level)) return "Нужно " + 16*site.level + " железа и " + 8*site.level + " угля.";
            site.level++;
            ctx.data.setDirty();
            return "Уровень аванпоста повышен до " + site.level + ".";
        }
        int bit = action.equals("a") ? 1 : 2;
        if ("unfit".equals(action)) {
            if (site.fitted == 0) return "Модули не установлены.";
            site.fitted = site.damaged = 0;
            ctx.data.setDirty();
            return "Модули демонтированы без возврата материалов.";
        }
        int cost = OutpostRules.installCost(site,bit);
        if (cost < 0) return "Слот занят или закрыт. Слоты открываются на II и IV уровнях.";
        if (!pay(p,cost,0)) return "Нужно железных слитков — " + cost + ".";
        site.fitted |= bit;
        site.damaged &= ~bit;
        ctx.data.setDirty();
        return "Модуль «" + site.module(bit) + "» включён.";
    }
}
