package com.example.examplemod.client.map;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** Local, world-scoped presentation settings. Pins never send gameplay commands. */
public final class AtlasPreferences {
    public record Pin(int x, int z) {}
    public double centerX, centerZ, zoom = 1.25;
    public int mode, openingPolicy;
    public boolean panelHidden;
    public Pin lastParcel;
    public int politicalLayers=-1;
    public String hiddenOres="";
    public int territoryMode;
    public boolean plotGrid;
    public boolean positioned, grid, minimap, reducedMotion;
    /** True once the atlas has written a layer mask that actually knew about the TRACKS layer. */
    public boolean tracksPreference;
    public final int[] overlays = {-1, -1, -1, -1};
    public final List<Pin> pins = new ArrayList<>();
    public static final int MAX_PINS = 64;

    /** Pins belong to a player/world/dimension, never to a movable map anchor. */
    public static AtlasPreferences loadWorld(Path path, String world) {
        Properties values = read(path);
        if (values.containsKey(world + ".pins")) return load(path, world);
        AtlasPreferences result = load(path, world);
        for (String key : values.stringPropertyNames().stream().sorted().toList()) {
            if (!key.startsWith(world + ":") || !key.endsWith(".pins")) continue;
            String legacy = key.substring(0, key.length() - ".pins".length());
            try { Long.parseLong(legacy.substring(world.length() + 1)); }
            catch (NumberFormatException ignored) { continue; }
            AtlasPreferences old = load(path, legacy);
            if (!result.positioned && old.positioned) {
                result.centerX = old.centerX; result.centerZ = old.centerZ; result.zoom = old.zoom;
                result.positioned = true; result.mode = old.mode; result.grid = old.grid; result.minimap = old.minimap;
                System.arraycopy(old.overlays, 0, result.overlays, 0, old.overlays.length);
            }
            for (Pin pin : old.pins) if (result.pins.size() < MAX_PINS && !result.pins.contains(pin)) result.pins.add(pin);
        }
        return result;
    }

    public static AtlasPreferences load(Path path, String world) {
        AtlasPreferences result = new AtlasPreferences();
        Properties values = read(path);
        String prefix = world + ".";
        try {
            result.centerX = Double.parseDouble(values.getProperty(prefix + "x", "0"));
            result.centerZ = Double.parseDouble(values.getProperty(prefix + "z", "0"));
            result.zoom = Double.parseDouble(values.getProperty(prefix + "zoom", "1.25"));
            result.positioned = Boolean.parseBoolean(values.getProperty(prefix + "positioned", "false"));
            result.mode = Math.max(0, Math.min(3, Integer.parseInt(values.getProperty(prefix + "mode", "0"))));
            result.openingPolicy = Math.clamp(Integer.parseInt(values.getProperty(prefix+"opening", "0")),0,4);
            result.panelHidden = Boolean.parseBoolean(values.getProperty(prefix+"panelHidden","false"));
            result.politicalLayers = Integer.parseInt(values.getProperty(prefix+"politicalLayers","-1"));
            result.hiddenOres = values.getProperty(prefix+"hiddenOres","");
            var parcel=values.getProperty(prefix+"lastParcel","").split(",");
            if(parcel.length==2) {
                try {result.lastParcel=new Pin(Integer.parseInt(parcel[0]),Integer.parseInt(parcel[1]));}
                catch(NumberFormatException ignored) { /* Discard just the invalid bookmark. */ }
            }
            result.reducedMotion=Boolean.parseBoolean(values.getProperty(prefix+"reducedMotion","false"));
            result.grid = Boolean.parseBoolean(values.getProperty(prefix + "grid", "false"));
            result.territoryMode=Math.clamp(Integer.parseInt(values.getProperty(prefix+"territoryMode","0")),0,2);
            result.plotGrid=Boolean.parseBoolean(values.getProperty(prefix+"plotGrid","false"));
            result.minimap = Boolean.parseBoolean(values.getProperty(prefix + "minimap", "false"));
            result.tracksPreference = Boolean.parseBoolean(values.getProperty(prefix + "tracksPreference", "false"));
            for (int i = 0; i < result.overlays.length; i++) result.overlays[i] = Integer.parseInt(values.getProperty(prefix + "layers." + i, "-1"));
            if (!Double.isFinite(result.centerX) || !Double.isFinite(result.centerZ)
                    || !Double.isFinite(result.zoom)) result.positioned = false;
            for (String pin : values.getProperty(prefix + "pins", "").split(";")) {
                if (pin.isBlank() || result.pins.size() >= MAX_PINS) continue;
                String[] coords = pin.split(",");
                if (coords.length == 2) result.pins.add(new Pin(Integer.parseInt(coords[0]), Integer.parseInt(coords[1])));
            }
        } catch (IllegalArgumentException ignored) {
            // Corrupt local settings must not prevent opening the map.
            result.positioned = false;
        }
        return result;
    }

    public void save(Path path, String world) throws IOException {
        Properties values = read(path);
        String prefix = world + ".";
        values.setProperty(prefix + "x", Double.toString(centerX));
        values.setProperty(prefix + "z", Double.toString(centerZ));
        values.setProperty(prefix + "zoom", Double.toString(zoom));
        values.setProperty(prefix + "positioned", Boolean.toString(positioned));
        values.setProperty(prefix + "mode", Integer.toString(mode));
        values.setProperty(prefix+"opening",Integer.toString(openingPolicy));
        values.setProperty(prefix+"panelHidden",Boolean.toString(panelHidden));
        values.setProperty(prefix+"politicalLayers",Integer.toString(politicalLayers));
        values.setProperty(prefix+"hiddenOres",hiddenOres);
        if(lastParcel!=null)values.setProperty(prefix+"lastParcel",lastParcel.x()+","+lastParcel.z());
        values.setProperty(prefix+"reducedMotion",Boolean.toString(reducedMotion));
        values.setProperty(prefix + "grid", Boolean.toString(grid));
        values.setProperty(prefix+"territoryMode",Integer.toString(territoryMode));
        values.setProperty(prefix+"plotGrid",Boolean.toString(plotGrid));
        values.setProperty(prefix + "minimap", Boolean.toString(minimap));
        values.setProperty(prefix + "tracksPreference", Boolean.toString(tracksPreference));
        for (int i = 0; i < overlays.length; i++) values.setProperty(prefix + "layers." + i, Integer.toString(overlays[i]));
        StringBuilder coordinates = new StringBuilder();
        for (Pin pin : pins.stream().limit(MAX_PINS).toList()) coordinates.append(pin.x()).append(',').append(pin.z()).append(';');
        values.setProperty(prefix + "pins", coordinates.toString());
        Files.createDirectories(path.getParent());
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        try (var writer = Files.newBufferedWriter(temporary)) { values.store(writer, "CCEC local atlas view"); }
        Files.move(temporary, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static Properties read(Path path) {
        Properties result = new Properties();
        if (Files.isRegularFile(path)) try (var reader = Files.newBufferedReader(path)) {
            result.load(reader);
        } catch (IOException | IllegalArgumentException ignored) { }
        return result;
    }
}
