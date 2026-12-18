package com.example.examplemod.estate;

import com.example.examplemod.city.CityClaims;
import com.example.examplemod.city.CityPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Immutable remote holding. Coordinates are absolute, independent of the city pylon. */
public record Estate(UUID id, UUID cityId, String name, ResourceLocation dimension,
                     BlockPos office, int level, Set<CityPlot> plots) {
    public Estate {
        Objects.requireNonNull(id);
        Objects.requireNonNull(cityId);
        Objects.requireNonNull(dimension);
        office = office.immutable();
        name = name.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 48
                || name.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 0xA7)) {
            throw new IllegalArgumentException("Invalid estate name");
        }
        if (level < 1 || level > 4 || plots.isEmpty() || plots.size() > EstateLimits.MAX_PLOTS) {
            throw new IllegalArgumentException("Invalid estate level or area");
        }
        plots = Set.copyOf(plots);
        for (CityPlot plot : plots) {
            if (!plot.isValid() || !plot.dimension().equals(dimension)) {
                throw new IllegalArgumentException("Invalid estate plot " + plot);
            }
        }
        if (!CityClaims.isConnected(CityPlot.at(dimension, office), plots)) {
            throw new IllegalArgumentException("Estate must be connected to its office");
        }
    }

    CompoundTag encode() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putUUID("City", cityId);
        tag.putString("Name", name);
        tag.putString("Dimension", dimension.toString());
        tag.put("Office", NbtUtils.writeBlockPos(office));
        tag.putInt("Level", level);
        // All plots share the same dimension. Store signed X/Z pairs in stable grid order.
        int[] coordinates = new int[2 * plots.size()];
        int i = 0;
        for (CityPlot plot : plots.stream().sorted().toList()) {
            coordinates[i++] = plot.plotX();
            coordinates[i++] = plot.plotZ();
        }
        tag.putIntArray("Plots", coordinates);
        return tag;
    }

    static Estate decode(CompoundTag tag) {
        if (!tag.hasUUID("Id") || !tag.hasUUID("City") || !tag.contains("Level", Tag.TAG_INT)) {
            throw new IllegalArgumentException("Missing estate identity or level");
        }
        String key = tag.getString("Dimension");
        ResourceLocation dimension = ResourceLocation.tryParse(key);
        if (dimension == null || !dimension.toString().equals(key)) {
            throw new IllegalArgumentException("Invalid estate dimension");
        }
        int[] coordinates = tag.getIntArray("Plots");
        if (coordinates.length % 2 != 0 || coordinates.length > 2 * EstateLimits.MAX_PLOTS) {
            throw new IllegalArgumentException("Invalid estate plot array");
        }
        Set<CityPlot> plots = new HashSet<>();
        for (int i = 0; i < coordinates.length; i += 2) {
            if (!plots.add(new CityPlot(dimension, coordinates[i], coordinates[i + 1]))) {
                throw new IllegalArgumentException("Duplicate estate plot");
            }
        }
        return new Estate(tag.getUUID("Id"), tag.getUUID("City"), tag.getString("Name"), dimension,
                NbtUtils.readBlockPos(tag, "Office").orElseThrow(), tag.getInt("Level"), plots);
    }
}
