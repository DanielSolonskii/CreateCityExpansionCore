package com.example.examplemod.economy;

import com.example.examplemod.city.City;
import com.example.examplemod.community.CityAuthority;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Only the city's own journal, with the same actor visibility rules as the in-game treasury. */
public final class MayorTreasury {
    private MayorTreasury() {}

    public static JsonObject view(EconomyManager economy, City city, UUID actor, Function<UUID, String> names) {
        var result = new JsonObject();
        if (actor == null || city == null || !city.hasPrimaryMember(actor) || !CityAuthority.finance(city, actor)) return result;
        var treasury = BankService.treasury(economy, city, actor, names);
        long income = 0, expense = 0;
        var transactions = new JsonArray();
        for (Tag raw : treasury.getList("History", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) raw;
            long delta = entry.getLong("Amount");
            if (delta > 0) income = EconomyMath.saturatingAdd(income, delta, Long.MAX_VALUE);
            else expense = EconomyMath.saturatingAdd(expense, -delta, Long.MAX_VALUE);
            if (transactions.size() >= 15) continue;
            var row = new JsonObject();
            String title = switch (entry.getString("Kind")) {
                case "contribution" -> "Взнос";
                case "withdrawal" -> "Снятие";
                default -> delta > 0 ? "Поступление" : "Расход";
            };
            String name = entry.getString("Note");
            row.addProperty("title", name.isBlank() ? title : title + " · " + name);
            row.addProperty("amount", delta);
            row.addProperty("at", entry.getLong("Time"));
            transactions.add(row);
        }
        result.addProperty("balance", treasury.getLong("Balance"));
        result.addProperty("income", income);
        result.addProperty("expense", expense);
        result.add("transactions", transactions);
        return result;
    }
}
