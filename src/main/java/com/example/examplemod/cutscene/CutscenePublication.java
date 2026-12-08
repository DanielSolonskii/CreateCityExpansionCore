package com.example.examplemod.cutscene;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;

final class CutscenePublication extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Factory<CutscenePublication> FACTORY = new Factory<>(CutscenePublication::new, CutscenePublication::load);
    private final Map<String, String> revisions = new HashMap<>();

    static CutscenePublication get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "ccec_cutscene_publication");
    }

    List<CutsceneNetwork.CatalogEntry> catalog(MinecraftServer server, boolean admin) throws IOException {
        List<CutsceneNetwork.CatalogEntry> entries = new ArrayList<>();
        for (String id : CutsceneStore.list(server)) {
            boolean ready = false;
            try {
                ready = publishedJson(server, id) != null;
            } catch (IOException | IllegalArgumentException e) {
                LOGGER.debug("Could not verify published cutscene {}", id, e);
            }
            if (admin || ready) {
                entries.add(new CutsceneNetwork.CatalogEntry(id, ready));
            }
        }
        return entries;
    }

    String publishedJson(MinecraftServer server, String id) throws IOException {
        String revision = revisions.get(id);
        if (revision == null) return null;
        Cutscene scene = CutsceneStore.load(server, id);
        if (scene == null) return null;
        String json = CutsceneJson.encode(scene);
        return revision.equals(CutsceneNetwork.revision(json)) ? json : null;
    }

    void setReady(MinecraftServer server, String id, boolean ready) throws IOException {
        CutsceneStore.validateId(id);
        if (!ready) {
            if (revisions.remove(id) != null) setDirty();
            return;
        }
        Cutscene scene = CutsceneStore.load(server, id);
        if (scene == null) throw new IllegalArgumentException("Unknown cutscene");
        CutsceneNetwork.requireContent(scene);
        if (server.levelKeys().stream().noneMatch(level -> level.location().equals(scene.dimension()))) {
            throw new IllegalArgumentException("Unknown cutscene dimension");
        }
        String revision = CutsceneNetwork.revision(CutsceneJson.encode(scene));
        if (!revision.equals(revisions.put(id, revision))) setDirty();
    }

    private static CutscenePublication load(CompoundTag tag, HolderLookup.Provider registries) {
        CutscenePublication data = new CutscenePublication();
        CompoundTag entries = tag.getCompound("Revisions");
        for (String id : entries.getAllKeys()) {
            if (entries.contains(id, Tag.TAG_STRING)) data.revisions.put(id, entries.getString(id));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag entries = new CompoundTag();
        revisions.forEach(entries::putString);
        tag.put("Revisions", entries);
        return tag;
    }
}
