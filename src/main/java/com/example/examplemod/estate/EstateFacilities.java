package com.example.examplemod.estate;

import com.example.examplemod.cargo.CargoPointRegistry;
import com.example.examplemod.cargo.center.CargoLineRegistry;
import com.example.examplemod.cargo.center.CargoRailConnections;
import com.example.examplemod.cargo.center.CargoWarehouseRegistry;
import com.example.examplemod.cargo.center.CenterView;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.passenger.PassengerService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** Server-side view of registered infrastructure. No inventory, block scan or chunk tickets. */
public record EstateFacilities(int projects, int stations, int cargoPoints, List<Entry> entries) {
    private static final int LIMIT = 64;
    private static final Comparator<Entry> ORDER = Comparator.comparing(Entry::kind).reversed()
            .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::pos);

    public record Entry(String kind, String name, BlockPos pos) {
        public Entry {
            pos = pos.immutable();
            name = name.replaceAll("§.|[\\p{Cntrl}§]", "").strip();
            if (name.length() > 48) name = name.substring(0, Character.isHighSurrogate(name.charAt(47)) ? 47 : 48);
        }
    }

    public EstateFacilities {
        entries = List.copyOf(entries);
        if (entries.size() > LIMIT) throw new IllegalArgumentException("Too many estate facilities");
    }

    public static EstateFacilities inspect(ServerPlayer viewer, City city, Estate estate) {
        var server = viewer.serverLevel().getServer();
        if (!server.isSameThread() || viewer.isSpectator() || !estate.cityId().equals(city.getId())
                || !city.hasMember(viewer.getUUID())) return new EstateFacilities(-1, -1, -1, List.of());

        var items = new ArrayList<Entry>();
        for (var project : city.getProjects()) {
            if (!project.cityId().equals(city.getId()) || !inside(estate, project.dimensionId(), project.controllerPos()))
                continue;
            String name = switch (project.projectType()) {
                case INDUSTRIAL_MINE -> "Промышленная шахта";
            };
            items.add(new Entry("PROJECT", name, project.controllerPos()));
        }
        int projects = items.size();
        var stations = new HashMap<UUID, Entry>();
        for (var stop : PassengerService.stops(viewer)) {
            if (inside(estate, stop.dimension(), stop.stationPos()))
                stations.put(stop.id(), new Entry("STATION", stop.name(), stop.stationPos()));
        }

        // A passenger platform and a cargo stop can share the same Create station.
        int stationCount;
        int cargoCount;
        try {
            var cargo = new ArrayList<Entry>();
            var visible = new HashMap<UUID, Boolean>();
            for (var point : CargoPointRegistry.get(server).points()) {
                // A logical point can have several routers. Count it once at a stable local position.
                var anchor = point.routers().stream().filter(ref -> inside(estate, ref.dimension(), ref.pos()))
                        .map(CargoPointRegistry.RouterRef::pos).min(BlockPos::compareTo);
                if (anchor.isPresent() && visible.computeIfAbsent(point.id(), id -> CenterView.visiblePoint(viewer, id)))
                    cargo.add(new Entry("CARGO", point.name(), anchor.get()));
            }
            for (var warehouse : CargoWarehouseRegistry.get(server).all()) {
                var ticker = warehouse.ticker();
                if (inside(estate, ticker.dimension(), ticker.pos()) && CargoWarehouseRegistry.permits(viewer, warehouse))
                    cargo.add(new Entry("CARGO", "Склад · " + warehouse.name(), ticker.pos()));
            }
            for (var binding : CargoLineRegistry.get(server).stations().entrySet()) {
                if (stations.containsKey(binding.getKey())) continue;
                var ref = CargoRailConnections.station(server, binding.getKey());
                if (ref == null) continue;
                var station = ref.station();
                var pos = station.getBlockEntityPos();
                if (!inside(estate, station.getBlockEntityDimension().location(), pos) || station.assembling
                        || station.name.isBlank() || !visible.computeIfAbsent(binding.getValue(), id -> CenterView.visiblePoint(viewer, id)))
                    continue;
                stations.put(binding.getKey(), new Entry("STATION", station.name, pos));
            }
            items.addAll(cargo);
            cargoCount = cargo.size();
            stationCount = stations.size();
        } catch (IllegalStateException unavailable) {
            // CargoOwners deliberately refuses access if its saved data cannot be read.
            // Report unknown totals instead of treating inaccessible infrastructure as absent.
            cargoCount = stationCount = -1;
        }
        items.addAll(stations.values());
        items.sort(ORDER);
        return new EstateFacilities(projects, stationCount, cargoCount, items.subList(0, Math.min(LIMIT, items.size())));
    }

    private static boolean inside(Estate estate, ResourceLocation dimension, BlockPos pos) {
        return estate.dimension().equals(dimension) && estate.plots().contains(CityPlot.at(dimension, pos));
    }
}
