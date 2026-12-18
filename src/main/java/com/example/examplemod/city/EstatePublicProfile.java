package com.example.examplemod.city;

import com.example.examplemod.estate.Estate;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.Set;
import java.util.UUID;

/** Public geometry only. Steward, access, history, assets and treasury stay server-side. */
public record EstatePublicProfile(UUID id, UUID cityId, String name, ResourceLocation dimension,
                                  BlockPos office, int level, Set<CityPlot> plots) {
    public EstatePublicProfile {
        // The same domain invariants protect loaded and received geometry, including the office cell.
        var checked = new Estate(id, cityId, name, dimension, office, level, plots);
        name = checked.name();
        office = checked.office();
        plots = checked.plots();
    }

    static EstatePublicProfile from(Estate estate) {
        return new EstatePublicProfile(estate.id(), estate.cityId(), estate.name(), estate.dimension(),
                estate.office(), estate.level(), estate.plots());
    }
}
