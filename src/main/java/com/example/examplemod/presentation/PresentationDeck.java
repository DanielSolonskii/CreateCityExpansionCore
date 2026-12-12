package com.example.examplemod.presentation;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/** Only stable catalogue IDs cross the wire or enter a world save. */
record PresentationDeck(List<String> slides, int current) {
    static final int MAX_SLIDES = 64;
    static final int MAX_ID_LENGTH = 64;

    PresentationDeck {
        slides = List.copyOf(slides);
        if (slides.size() > MAX_SLIDES || current < 0 || current >= slides.size()
                || slides.stream().anyMatch(id -> id.length() > MAX_ID_LENGTH || CitySlides.find(id) == null)) {
            throw new IllegalArgumentException("Invalid presentation");
        }
    }

    static PresentationDeck initial(boolean poster) {
        return new PresentationDeck(CitySlides.ALL.stream().limit(poster ? 1 : MAX_SLIDES)
                .map(CitySlides.Slide::id).toList(), 0);
    }

    static PresentationDeck fromEditor(boolean poster, List<String> slides, int current) {
        if (poster && slides.size() != 1) return null;
        try {
            return new PresentationDeck(slides, current);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    PresentationDeck step(boolean backwards) {
        return new PresentationDeck(slides, Math.floorMod(current + (backwards ? -1 : 1), slides.size()));
    }

    CitySlides.Slide slide() {
        return CitySlides.find(slides.get(current));
    }

    void save(CompoundTag tag) {
        var list = new ListTag();
        for (String id : slides) list.add(StringTag.valueOf(id));
        tag.put("Slides", list);
        tag.putInt("Current", current);
    }

    static PresentationDeck load(CompoundTag tag, boolean poster) {
        ListTag list = tag.getList("Slides", Tag.TAG_STRING);
        List<String> slides = new ArrayList<>();
        int current = 0;
        for (int i = 0; i < list.size() && slides.size() < (poster ? 1 : MAX_SLIDES); i++) {
            String id = list.getString(i);
            if (id.length() > MAX_ID_LENGTH || CitySlides.find(id) == null) continue;
            if (i == tag.getInt("Current")) current = slides.size();
            slides.add(id);
        }
        return slides.isEmpty() ? initial(poster) : new PresentationDeck(slides, current);
    }
}
