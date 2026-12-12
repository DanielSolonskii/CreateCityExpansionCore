package com.example.examplemod.passenger;

import com.simibubi.create.content.trains.RailwaySavedData;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** One private working copy per player. Only an explicit launch writes a train schedule. */
final class TrainRouteDraft {
    private static final String KEY = "ccec_tablet_route_v1";

    record Draft(UUID train, UUID line, UUID generation, String name, int dwell, List<UUID> stops) {
        Draft { stops = List.copyOf(stops); }
    }

    static Draft get(ServerPlayer actor) {
        var saved = actor.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(KEY);
        if (!saved.hasUUID("Train")) return null;
        var ids = saved.getList("Stops", Tag.TAG_INT_ARRAY);
        if (ids.size() > PassengerTimetable.MAX_STOPS || saved.hasUUID("Line") != saved.hasUUID("Generation")) return null;
        var stops = new ArrayList<UUID>();
        for (var entry : ids) {
            if (((net.minecraft.nbt.IntArrayTag)entry).getAsIntArray().length != 4) return null;
            stops.add(NbtUtils.loadUUID(entry));
        }
        return new Draft(saved.getUUID("Train"), saved.hasUUID("Line") ? saved.getUUID("Line") : null,
                saved.hasUUID("Generation") ? saved.getUUID("Generation") : null,
                saved.getString("Name"), saved.getInt("Dwell"), stops);
    }

    private static Draft store(ServerPlayer actor, Draft draft) {
        var personal = actor.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (draft == null) personal.remove(KEY);
        else {
            var tag = new CompoundTag();
            tag.putUUID("Train",draft.train());
            if (draft.line()!=null) {
                tag.putUUID("Line",draft.line());
                tag.putUUID("Generation",draft.generation());
            }
            tag.putString("Name",draft.name());
            tag.putInt("Dwell",draft.dwell());
            var list = new ListTag();
            for (var id : draft.stops()) list.add(NbtUtils.createUUID(id));
            tag.put("Stops",list);
            personal.put(KEY,tag);
        }
        actor.getPersistentData().put(Player.PERSISTED_NBT_TAG,personal);
        return draft;
    }

    static void clear(ServerPlayer actor) { store(actor,null); }

    static Train train(ServerPlayer actor, UUID id) {
        var train = RailwaySavedData.load(actor.getServer()).getTrains().get(id);
        if (train == null) throw new IllegalArgumentException("train_changed");
        return train;
    }

    /** Selecting again refreshes a stale assignment and preserves edits to the same generation. */
    static Draft select(ServerPlayer actor, UUID trainId) {
        var route = PassengerService.routeForTrain(actor,trainId);
        var old = get(actor);
        if (old != null && old.train().equals(trainId) && matches(old,route)) return old;
        if (route != null) return store(actor,new Draft(trainId,route.line(),route.generation(),route.name(),route.dwellSeconds(),route.stops()));
        return store(actor,new Draft(trainId,null,null,train(actor,trainId).name.getString(64),20,List.of()));
    }

    private static boolean matches(Draft draft, PassengerService.TrainRoute route) {
        return route == null ? draft.line() == null : route.line().equals(draft.line()) && route.generation().equals(draft.generation());
    }

    static List<PassengerService.Stop> platforms(ServerPlayer actor, Train train) {
        if (train.graph == null) return List.of();
        return PassengerService.stops(actor).stream().filter(stop ->
                stop.dimension().equals(actor.level().dimension().location())
                        && train.graph.getPoint(EdgePointType.STATION,stop.id()) != null).toList();
    }

    static Draft mark(ServerPlayer actor, BlockPos pos) {
        var draft = get(actor);
        if (draft == null) throw new IllegalArgumentException("select_train_first");
        if (!matches(draft,PassengerService.routeForTrain(actor,draft.train()))) throw new IllegalArgumentException("stale");
        var train = train(actor,draft.train());
        if (!(actor.level().getBlockEntity(pos) instanceof StationBlockEntity block) || block.getStation()==null)
            throw new IllegalArgumentException("look");
        UUID station = block.getStation().id;
        if (draft.stops().contains(station)) throw new IllegalArgumentException("duplicate_stop");
        if (draft.stops().size() >= PassengerTimetable.MAX_STOPS) throw new IllegalArgumentException("stops");
        if (train.graph == null || train.graph.getPoint(EdgePointType.STATION,station) == null)
            throw new IllegalArgumentException("different_network");
        var stop = PassengerService.markRoutePlatform(actor,pos);
        var stops = new ArrayList<>(draft.stops());
        stops.add(stop.id());
        return store(actor,new Draft(draft.train(),draft.line(),draft.generation(),draft.name(),draft.dwell(),stops));
    }

    static void apply(ServerPlayer actor, Draft expected, String name, int dwell, List<UUID> stops, boolean start, boolean remove) {
        if (expected == null || !Objects.equals(expected,get(actor))
                || !matches(expected,PassengerService.routeForTrain(actor,expected.train()))) throw new IllegalArgumentException("stale");
        if (remove) {
            if (start || expected.line()==null) throw new IllegalArgumentException("stale");
            PassengerService.removeTrainRoute(actor,expected.train(),expected.line(),expected.generation());
            clear(actor);
            return;
        }
        name = name.strip();
        if (name.isBlank() || name.length()>64 || name.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 0xa7))
            throw new IllegalArgumentException("line_name");
        if (dwell < 10 || dwell > 120 || stops.size() > PassengerTimetable.MAX_STOPS
                || new HashSet<>(stops).size() != stops.size()) throw new IllegalArgumentException("stops");
        var available = new HashSet<UUID>();
        for (var stop : platforms(actor,train(actor,expected.train()))) available.add(stop.id());
        if (!available.containsAll(stops)) throw new IllegalArgumentException("platform");
        if (start) {
            PassengerService.saveTrainRoute(actor,expected.train(),expected.line(),expected.generation(),name,stops,dwell);
            clear(actor);
            select(actor,expected.train());
        } else store(actor,new Draft(expected.train(),expected.line(),expected.generation(),name,dwell,stops));
    }

    private TrainRouteDraft() {}
}
