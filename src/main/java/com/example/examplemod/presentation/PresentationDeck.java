package com.example.examplemod.presentation;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/** Only stable catalogue IDs cross the wire or enter a world save. */
record PresentationDeck(List<String> slides, int current) {
    static final int MAX_SLIDES = 1 + 64; // Cover plus all 64 user-selected structures.
    static final int MAX_ID_LENGTH = 64;

    PresentationDeck {
        slides = List.copyOf(slides);
        boolean hasCover = !slides.isEmpty() && CitySlides.COVER.id().equals(slides.getFirst());
        if (slides.size() > (hasCover ? MAX_SLIDES : 1) || current < 0 || current >= slides.size()) {
            throw new IllegalArgumentException("Invalid presentation");
        }
        for (int i = hasCover ? 1 : 0; i < slides.size(); i++) {
            String id = slides.get(i);
            if (id.length() > MAX_ID_LENGTH || CitySlides.find(id) == null) {
                throw new IllegalArgumentException("Expected a structure slide");
            }
        }
    }

    static PresentationDeck initial(boolean poster) {
        if (poster) return new PresentationDeck(List.of(CitySlides.ALL.getFirst().id()), 0);
        var slides = new ArrayList<String>();
        slides.add(CitySlides.COVER.id());
        CitySlides.ALL.stream().limit(MAX_SLIDES - 1).map(CitySlides.Slide::id).forEach(slides::add);
        return new PresentationDeck(slides, 0);
    }

    static PresentationDeck fromEditor(boolean poster, List<String> slides, int current) {
        if (slides.isEmpty()) return null;
        boolean hasCover = CitySlides.COVER.id().equals(slides.getFirst());
        if (poster == hasCover) return null;
        try {
            return new PresentationDeck(slides, current);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    PresentationDeck step(boolean backwards) {
        return new PresentationDeck(slides, Math.floorMod(current + (backwards ? -1 : 1), slides.size()));
    }

    CitySlides.Page slide() {
        return CitySlides.page(slides.get(current));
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
        if (!poster) slides.add(CitySlides.COVER.id());
        // Old saves only contain structures. Open the cover at the start, preserving
        // a presentation already in progress. Never count a stored cover twice.
        boolean hasCover = !list.isEmpty() && CitySlides.COVER.id().equals(list.getString(0));
        int current = 0;
        for (int i = 0; i < list.size() && slides.size() < (poster ? 1 : MAX_SLIDES); i++) {
            String id = list.getString(i);
            if (id.length() > MAX_ID_LENGTH || CitySlides.find(id) == null) continue;
            if (i > 0 && i == tag.getInt("Current")) current = slides.size();
            slides.add(id);
        }
        if (slides.isEmpty() || (!poster && !hasCover && slides.size() == 1)) return initial(poster);
        return new PresentationDeck(slides, current);
    }
}
