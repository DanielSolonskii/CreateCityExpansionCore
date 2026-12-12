package com.example.examplemod.presentation;

import com.example.examplemod.multiblock.BlueprintCatalog;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import net.minecraft.network.chat.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stable slide IDs are shared by saved presentations, item data and network packets. */
public final class CitySlides {
    private static final String PREFIX = "gui.createcityexpansioncore.blueprint.";
    private static final Map<String, Slide> BY_ID = new LinkedHashMap<>();
    public static final List<Slide> ALL;

    static {
        for (Structure structure : Structure.values()) {
            for (Tier tier : Tier.values()) {
                if (tier.level() > structure.maxTier().level()) break;
                Slide slide = new Slide(structure, tier);
                BY_ID.put(slide.id(), slide);
            }
        }
        ALL = List.copyOf(BY_ID.values());
    }

    private CitySlides() {}

    public static Slide find(String id) {
        return BY_ID.get(id);
    }

    public record Slide(Structure structure, Tier tier) {
        public String id() {
            return structure.key() + "_" + tier.level();
        }

        public Component name() {
            return Component.translatable(PREFIX + structure.key() + ".name");
        }

        public Component title() {
            if (structure.maxTier() == Tier.I) return name();
            return name().copy().append(" · ").append(Component.translatable(PREFIX + "tier", tier.name()));
        }

        public Component summary() {
            return Component.translatable(PREFIX + structure.key() + ".summary");
        }

        // Only the client resolving a visible image needs to load its full block plan.
        public BlueprintCatalog.Plan plan() {
            return BlueprintCatalog.plan(structure, tier);
        }
    }
}
