package com.example.examplemod.community;

import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityMember.Role;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.economy.MayorTreasury;
import com.google.gson.JsonObject;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/** Read-only projection for appointed residents. It never requests an owner's snapshot. */
public final class MayorOffice {
    private MayorOffice() {}

    static Role role(City city, UUID actor) {
        if (city == null || actor == null || !city.hasPrimaryMember(actor) || city.isOwner(actor)) return null;
        Role current = CityAuthority.role(city, actor);
        return current == Role.ADMIN || current == Role.ENGINEER || current == Role.TREASURER ? current : null;
    }

    public static JsonObject view(MinecraftServer server, UUID actor, UUID cityId) {
        if (!server.isSameThread() || actor == null || cityId == null) return null;
        City city = CityManager.get(server.overworld()).getMemberCity(actor);
        Role role = role(city, actor);
        if (role == null || !cityId.equals(city.getId())) return null;

        var result = new JsonObject();
        result.addProperty("cityId", cityId.toString());
        result.addProperty("officeRole", role.name());
        if (CityAuthority.review(city, actor)) result.add("projects", new MayorDeskView(server, city).projects(actor));
        if (CityAuthority.finance(city, actor)) result.add("treasury", MayorTreasury.view(
                EconomyManager.get(server.overworld()), city, actor, id -> PlayerNames.name(server, id)));
        return result;
    }
}
