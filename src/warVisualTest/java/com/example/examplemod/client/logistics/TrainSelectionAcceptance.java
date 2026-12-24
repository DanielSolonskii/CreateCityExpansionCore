package com.example.examplemod.client.logistics;

import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.screen.PolishedWorldMapScreen;
import java.lang.reflect.Field;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;

/** Exercise the regular atlas hit targets with both server map response shapes. */
public final class TrainSelectionAcceptance {
    private static final UUID OWN = new UUID(64, 1);
    private static final UUID OTHER = new UUID(64, 2);

    private TrainSelectionAcceptance() {}

    public static boolean step(PolishedWorldMapScreen atlas, int ticks) throws Exception {
        var map = (CityMapPanel) field(PolishedWorldMapScreen.class, "map").get(atlas);
        if (ticks == 1) {
            // WarMapProbe's overview hides the inspector.
            atlas.closeAtlasTool();
            field(PolishedWorldMapScreen.class, "panelHidden").setBoolean(atlas, false);
            map.clearSelection();
        }
        if (ticks == 4) {
            LogisticsMapOverlay.reset();
            LogisticsMapOverlay.attach(map.dimensionId());
            snapshot(map, false);
        }
        if (ticks == 10) {
            click(atlas, map, OWN);
            map.clearSelection();
            LogisticsMapOverlay.requestDirectoryForSearch();
            snapshot(map, true);
        }
        if (ticks == 16) click(atlas, map, OTHER);
        if (ticks < 20) return false;
        var selected = map.getSelection();
        var reason = Component.translatable("ccec.center.map.train_view_only").getString();
        if (selected == null || !OTHER.equals(selected.id())
                || selected.details().stream().noneMatch(detail -> reason.equals(detail.getString())))
            throw new AssertionError("Missing explanation on the selected public train");
        if (ticks == 20) {
            int bottom = field(PolishedWorldMapScreen.class, "cardMaxScroll").getInt(atlas);
            field(PolishedWorldMapScreen.class, "cardScroll").setInt(atlas, bottom);
        }
        return ticks >= 24;
    }

    private static void click(PolishedWorldMapScreen atlas, CityMapPanel map, UUID id) {
        var pos = LogisticsMapOverlay.resolveMapSelection(id, map.dimensionId()).pos();
        int x = map.worldToScreenX(pos.getX() + .5);
        int y = map.worldToScreenY(pos.getZ() + .5);
        boolean handled = atlas.mouseClicked(x, y, 0);
        atlas.mouseReleased(x, y, 0);
        if (!handled || map.getSelection() == null || !id.equals(map.getSelection().id()))
            throw new AssertionError("Atlas missed train " + id + " at " + x + "," + y);
    }

    private static void snapshot(CityMapPanel map, boolean full) throws Exception {
        var dimension = map.dimensionId();
        var markers = new ListTag();
        for (var id : new UUID[]{OWN, OTHER}) {
            boolean own = id.equals(OWN);
            var pos = BlockPos.containing(map.centerX() + (own ? -32 : 32) / map.zoom(), 64, map.centerZ());
            var location = new CompoundTag();
            location.putString("Dimension", dimension.toString());
            location.putLong("Pos", pos.asLong());
            var train = new CompoundTag();
            train.putUUID("Id", id);
            train.putString("Kind", "train");
            train.putString("Name", own ? "Медный экспресс" : "Северный грузовой");
            train.putString("Status", "AVAILABLE");
            train.putBoolean("CanOpen", own);
            train.put("Location", location);
            markers.add(train);
        }
        var payload = new CompoundTag();
        payload.put("Markers", markers);
        var response = new CompoundTag();
        // Consume the actual outstanding request, including its access epoch and RailsOnly flag.
        var request = (UUID) field(LogisticsMapOverlay.class, "pending").get(null);
        if (request == null) throw new AssertionError("No outstanding map request, full=" + full);
        response.putUUID("Request", request);
        response.put("Map", payload);
        LogisticsMapOverlay.accept(response);
        if (LogisticsMapOverlay.hasDirectory(dimension) != full
                || LogisticsMapOverlay.resolveMapSelection(OTHER, dimension) == null
                || !LogisticsMapOverlay.canOpenObject(OWN, dimension)
                || LogisticsMapOverlay.canOpenObject(OTHER, dimension))
            throw new AssertionError("Unexpected atlas feed or train permissions, full=" + full);
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
