package com.example.examplemod.presentation;

import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Exercise the saved IDs and labels without starting a client or loading a world. */
public final class CitySlidesCheck {
    public static void main(String[] args) throws IOException {
        int expected = 0;
        for (Structure structure : Structure.values()) {
            for (int level = 1; level <= structure.maxTier().level(); level++) {
                String id = structure.key() + "_" + level;
                var slide = CitySlides.find(id);
                if (slide == null || slide.structure() != structure || slide.tier().level() != level
                        || !CitySlides.ALL.contains(slide)) {
                    throw new AssertionError("Missing or incorrect slide " + id);
                }
                expected++;
            }
        }
        if (CitySlides.ALL.size() != expected) throw new AssertionError("Duplicate or unsupported slide");
        for (String invalid : List.of("", "mine_0", "mine_6", "agrolab_2", "unknown_1", "../mine_1")) {
            if (CitySlides.find(invalid) != null) throw new AssertionError("Accepted invalid slide " + invalid);
        }
        for (String language : List.of("en_us", "ru_ru")) {
            String path = "/assets/createcityexpansioncore/lang/" + language + ".json";
            try (var stream = CitySlidesCheck.class.getResourceAsStream(path)) {
                if (stream == null) throw new AssertionError("Missing translations " + path);
                var reader = new InputStreamReader(stream, StandardCharsets.UTF_8);
                var labels = JsonParser.parseReader(reader).getAsJsonObject();
                for (var slide : CitySlides.ALL) {
                    verifyLabels(labels, slide.title());
                    verifyLabels(labels, slide.summary());
                }
            }
        }
        System.out.println("PASS: " + expected + " city slides, tier IDs and localized captions");
    }

    private static void verifyLabels(JsonObject labels, Component text) {
        if (text.getContents() instanceof TranslatableContents translated) {
            String key = translated.getKey();
            if (!labels.has(key) || labels.get(key).getAsString().isBlank()) {
                throw new AssertionError("Missing label " + key);
            }
        }
        for (Component sibling : text.getSiblings()) verifyLabels(labels, sibling);
    }
}
