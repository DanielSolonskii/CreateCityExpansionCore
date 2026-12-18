package com.example.examplemod.city;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import java.util.List;
import java.util.UUID;

/** Public information only: never includes members, treasury, inventories or private infrastructure. */
public record CityPublicProfile(UUID id, String name, ResourceLocation dimension, BlockPos pos,
                                int colour, int residents, int plots, boolean own, boolean editable,
                                long revision, CityIdentity identity, List<EstatePublicProfile> estates) {
    public CityPublicProfile {
        estates = List.copyOf(estates);
        if (estates.size() > 100 || estates.stream().anyMatch(e -> !e.cityId().equals(id)))
            throw new IllegalArgumentException("Invalid estate owner or count");
    }

    public CityPublicProfile(UUID id, String name, ResourceLocation dimension, BlockPos pos,
                             int colour, int residents, int plots, boolean own, boolean editable,
                             long revision, CityIdentity identity) {
        this(id, name, dimension, pos, colour, residents, plots, own, editable, revision, identity, List.of());
    }
}
