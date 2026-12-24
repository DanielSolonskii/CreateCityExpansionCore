package com.example.examplemod.city;

import com.example.examplemod.alliance.AllianceBook;
import java.util.Set;
import java.util.UUID;

/** A city fights under its own UUID. Never insert a single-city participant into the political registry. */
final class WarParty {
    final UUID id,capital;
    final String name;
    final int color;
    final Set<UUID> cities;
    final boolean municipal;
    WarParty(AllianceBook.Alliance state){
        id=state.id;capital=state.capital;name=state.name;color=state.color;cities=state.cities;municipal=false;
    }
    WarParty(City city){
        id=capital=city.getId();name=city.getName();color=city.getColorRgb();cities=Set.of(id);municipal=true;
    }
}
