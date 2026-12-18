package com.example.examplemod.territory;

import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.estate.Estate;

import java.util.UUID;

/** Per-action lookup. Never cache roles, cross-city access or the landowner on a player. */
public record TerritoryContext(City city, Estate estate, boolean quarantined) {
    public static final TerritoryContext WILDERNESS = new TerritoryContext(null, null, false);
    public static final TerritoryContext QUARANTINED = new TerritoryContext(null, null, true);

    public boolean isWilderness() {
        return city == null && !quarantined;
    }

    public boolean allows(CityManager manager, UUID actor, boolean modify) {
        if (quarantined) return false;
        if (city == null || manager.allowsTerritoryAction(city, actor, modify)) return true;
        if (estate == null || manager.estates().byId(estate.id()) != estate) return false;
        if (!city.hasPrimaryMember(actor)) return manager.hasEstatePermit(estate,actor);
        return modify && (manager.estates().access(estate.id()).permits(actor)
                    || manager.estates().government(estate.id()).governs(actor));
    }

    public String label() {
        if (city == null) return "";
        return estate == null ? city.getName() : estate.name() + " · " + city.getName();
    }
}
