package com.example.examplemod.city;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.alliance.AllianceService;
import com.example.examplemod.network.StateLandRequestPayload;
import com.example.examplemod.network.StateLandSnapshotPayload;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.Predicate;

/**
 * Sovereignty is separate from build rights. A mark excludes new allocations, but is never
 * entered in either protection index. All edits and the occupancy check run on the server thread.
 */
public final class StateLand {
    public static final int LIMIT = 700;
    static final String KEY = "StateLand";
    private static final int VERSION = 1;
    private final CityManager cities;
    private final Map<CityPlot, UUID> byPlot = new HashMap<>();
    private final Map<UUID, Set<CityPlot>> byState = new LinkedHashMap<>();
    private AllianceBook politics;
    private final WarBook wars = new WarBook(this);
    private long revision;
    private Tag unreadable;

    StateLand(CityManager cities) { this.cities = cities; }

    void bind(AllianceBook book) {
        politics = book;
        if (book != null) book.warLock(wars::frozen);
        reconcile();
        wars.importChronicle();
    }

    WarBook wars() { return wars; }
    AllianceBook politics() { return politics; }
    CityManager cities() { return cities; }
    long revision() { return revision; }
    boolean available() { return unreadable==null && politics!=null && cities.estates().available(); }
    Set<CityPlot> marks(UUID id) { return Collections.unmodifiableSet(byState.getOrDefault(id, Set.of())); }

    public int markedCount(UUID state) {
        return available() && founded(state) ? marks(state).size() : -1;
    }


    private boolean founded(UUID id) {
        var state = politics.get(id);
        return state != null && state.founded;
    }

    /** A dissolution takes effect directly from the live book, even before a new map request. */
    public UUID owner(CityPlot plot) {
        UUID id = byPlot.get(plot);
        return id != null && politics != null && founded(id) ? id : null;
    }

    boolean freeForSettlement(CityPlot plot) {
        if (unreadable != null) return false;
        UUID id = byPlot.get(plot);
        // If political data is unavailable, existing marks remain reserved, never protected.
        return id == null || politics != null && !founded(id);
    }

    /** Only for extending an existing city. Founding, relocation and estates keep their original rules. */
    public Set<Long> freeCityPlots(City city) {
        if (!available()) return Set.of();
        var state = politics.city(city.getId());
        if (state == null || !state.founded || wars.frozen(state.id)) return Set.of();
        var free = new HashSet<Long>();
        for (var plot : marks(state.id)) {
            if (plot.dimension().equals(city.getPylonDimension()) && state.id.equals(owner(plot))
                    && !wars.occupied(plot) && cities.isPublicPlot(plot)) free.add(plot.packedXZ());
        }
        return Set.copyOf(free);
    }

    // Called only after validation and payment. City claims and state marks must never overlap on disk.
    void transferToCity(Collection<CityPlot> plots, Set<Long> free) {
        boolean transferred = false;
        for (var plot : plots) {
            if (!free.contains(plot.packedXZ())) continue;
            var id = byPlot.remove(plot);
            var owned = byState.get(id);
            owned.remove(plot);
            if (owned.isEmpty()) byState.remove(id);
            transferred = true;
        }
        if (transferred) changed();
    }

    private void reconcile() {
        if (politics == null || unreadable != null) return;
        if (byState.entrySet().removeIf(entry -> {
            if (founded(entry.getKey())) return false;
            wars.unmarked(entry.getValue());
            entry.getValue().forEach(byPlot::remove);
            return true;
        })) changed();
    }

    private void changed() {
        revision++;
        cities.setDirty();
    }

    /** Final title-index guard. No mutable game state is touched before every plot has passed. */
    boolean canCede(UUID from,UUID to,Collection<CityPlot> plots) {
        if (!available() || from.equals(to) || !founded(from) || !founded(to)
                || plots.isEmpty() || plots.size()>WarSettlement.MAX_PLOTS
                || new HashSet<>(plots).size()!=plots.size()
                || marks(from).size()<=plots.size() || marks(to).size()+plots.size()>LIMIT) return false;
        for (CityPlot p:plots) if (!from.equals(owner(p)) || !marks(from).contains(p)
                || !cities.isPublicPlot(p) || !cities.territoryAt(p).isWilderness()) return false;
        return true;
    }

    void cede(UUID from,UUID to,List<CityPlot> plots) {
        if (!canCede(from,to,plots)) throw new IllegalStateException("Settlement title changed");
        var old=byState.get(from);
        var next=byState.computeIfAbsent(to,id->new LinkedHashSet<>());
        for (CityPlot p:plots) {
            byPlot.put(p,to);
            old.remove(p);
            next.add(p);
        }
        changed();
    }

    /** Authority is derived from current primary membership and the current representative. */
    StateLandSnapshotPayload request(UUID actor, StateLandRequestPayload request, Predicate<CityPlot> allowed) {
        var dim = request.dimension();
        if (politics == null || unreadable != null || !cities.estates().available())
            return unavailable(dim,"unavailable");
        reconcile();
        City city = cities.getMemberCity(actor);
        var state = city == null ? null : politics.city(city.getId());
        if (state != null && !state.founded) state = null;
        boolean edit = state != null && politics.council(state, AllianceService.directory(cities).get(city.getId()), actor);
        String result = "view";
        if (request.action() != StateLandRequestPayload.Action.VIEW) {
            if (!edit || !state.id.equals(request.stateId())) result = "permission";
            else if (wars.frozen(state.id)) result = "war";
            else if (request.revision() != revision) result = "stale";
            else result = change(state,request,allowed);
        }
        var rows = new ArrayList<StateLandSnapshotPayload.Entry>();
        for (var country : politics.all()) {
            if (!country.founded) continue;
            var cells = byState.getOrDefault(country.id,Set.of());
            rows.add(new StateLandSnapshotPayload.Entry(country.id,country.name,country.color,cells.size(),
                    cells.stream().filter(p -> p.dimension().equals(dim)).toList()));
        }
        return new StateLandSnapshotPayload(dim,revision,state == null ? null : state.id,edit,LIMIT,rows,result,
                publicCityAreas(dim));
    }

    /** This projection contains no access flags, residents, or private map data. Never send half a city. */
    private List<StateLandSnapshotPayload.CityArea> publicCityAreas(ResourceLocation dim) {
        var result = new ArrayList<StateLandSnapshotPayload.CityArea>();
        int remaining = StateLandSnapshotPayload.MAX_CITY_CELLS;
        for (var city : cities.getCities()) {
            if (result.size() == StateLandSnapshotPayload.MAX_CITY_AREAS) break;
            boolean local = dim.equals(city.getPylonDimension());
            if (!local && cities.estates().list(city.getId()).stream().noneMatch(e->dim.equals(e.dimension()))) continue;
            var cells = city.getClaimedPlots().stream().filter(p->dim.equals(p.dimension())).toList();
            if (cells.size()>remaining || cells.size()>LIMIT) continue;
            var state = politics.city(city.getId());
            result.add(new StateLandSnapshotPayload.CityArea(city.getId(),
                    state!=null && state.founded ? state.id : null,cells));
            remaining-=cells.size();
        }
        return result;
    }

    static StateLandSnapshotPayload unavailable(ResourceLocation dim, String result) {
        return new StateLandSnapshotPayload(dim,0,null,false,LIMIT,List.of(),result);
    }

    private String change(AllianceBook.Alliance state, StateLandRequestPayload request, Predicate<CityPlot> allowed) {
        var selection = new LinkedHashSet<>(request.plots());
        if (selection.size() != request.plots().size()) return "invalid";
        var owned = byState.get(state.id);
        if (request.action() == StateLandRequestPayload.Action.RELEASE) {
            if (owned == null || !owned.containsAll(selection)) return "not_owned";
            if (selection.stream().anyMatch(wars::occupied)) return "war";
            wars.unmarked(selection);
            selection.forEach(byPlot::remove);
            owned.removeAll(selection);
            if (owned.isEmpty()) byState.remove(state.id);
            changed();
            return "released";
        }
        if (selection.size() + (owned == null ? 0 : owned.size()) > LIMIT) return "limit";
        for (var cell : selection) {
            if (!allowed.test(cell)) return "border";
            if (!cities.isPlotFree(cell)) return "occupied";
        }
        if (!connected(state,selection)) return "detached";
        byState.computeIfAbsent(state.id,id -> new LinkedHashSet<>()).addAll(selection);
        for (var cell : selection) byPlot.put(cell,state.id);
        changed();
        return "claimed";
    }

    /** Flood from all legal anchors. A disconnected island cannot ride along with a valid cell. */
    private boolean connected(AllianceBook.Alliance state, Set<CityPlot> selection) {
        var frontier = new ArrayDeque<CityPlot>();
        var remaining = new HashSet<>(selection);
        for (var cell : selection) {
            for (var edge : cell.neighbours()) {
                var city = cities.getProtectionCityAt(edge);
                if (state.id.equals(byPlot.get(edge)) || city != null && state.cities.contains(city.getId())) {
                    remaining.remove(cell);
                    frontier.add(cell);
                    break;
                }
            }
        }
        while (!frontier.isEmpty()) {
            for (var edge : frontier.remove().neighbours())
                if (remaining.remove(edge)) frontier.add(edge);
        }
        return remaining.isEmpty();
    }

    /** Restore after cities and estates. Reject the complete section on any malformed overlap. */
    void restore(Tag raw) {
        if (raw == null) return;
        try {
            if (!(raw instanceof CompoundTag data) || !data.contains("Version",Tag.TAG_INT)
                    || data.getInt("Version") != VERSION || !data.contains("Revision",Tag.TAG_LONG)
                    || data.getLong("Revision") < 0 || data.getLong("Revision") == Long.MAX_VALUE
                    || !(data.get("States") instanceof ListTag states) || states.size() > AllianceBook.MAX_ALLIANCES)
                throw new IllegalArgumentException("Invalid state land storage");
            revision = data.getLong("Revision");
            wars.restore(data.get("Wars"));
            for (var entry : states) {
                if (!(entry instanceof CompoundTag row) || !row.hasUUID("Id")
                        || !(row.get("Dimensions") instanceof ListTag dimensions) || dimensions.isEmpty())
                    throw new IllegalArgumentException("Invalid state land owner");
                UUID id = row.getUUID("Id");
                Set<CityPlot> cells = new LinkedHashSet<>();
                if (byState.putIfAbsent(id,cells) != null) throw new IllegalArgumentException("Duplicate state");
                for (Tag item : dimensions) {
                    if (!(item instanceof CompoundTag area) || !area.contains("Plots",Tag.TAG_LONG_ARRAY))
                        throw new IllegalArgumentException("Invalid state land area");
                    var dim = ResourceLocation.parse(area.getString("Dimension"));
                    long[] packed = area.getLongArray("Plots");
                    if (dim.getPath().isEmpty() || packed.length == 0 || packed.length > LIMIT - cells.size())
                        throw new IllegalArgumentException("Invalid state land size or dimension");
                    for (long pos : packed) {
                        var plot = new CityPlot(dim,(int)(pos >> 32),(int)pos);
                        if (!cities.isPlotFree(plot) || !cells.add(plot))
                            throw new IllegalArgumentException("Invalid or occupied state land plot " + plot);
                        byPlot.put(plot,id);
                    }
                }
            }
        } catch (RuntimeException ex) {
            LogUtils.getLogger().error("Preserving unreadable state borders. Land allocation disabled.", ex);
            unreadable = raw.copy();
            byPlot.clear();
            byState.clear();
        }
    }

    void saveInto(CompoundTag root) {
        if (unreadable != null) {
            root.put(KEY,unreadable.copy());
            return;
        }
        reconcile();
        if (revision == 0 && byState.isEmpty() && wars.empty()) {
            root.remove(KEY);
            return;
        }
        var data = new CompoundTag();
        data.putInt("Version",VERSION);
        data.putLong("Revision",revision);
        wars.saveInto(data);
        var states = new ListTag();
        byState.forEach((id, plots) -> {
            var row = new CompoundTag();
            row.putUUID("Id",id);
            Map<ResourceLocation,List<Long>> grouped = new LinkedHashMap<>();
            for (var cell : plots) grouped.computeIfAbsent(cell.dimension(),key -> new ArrayList<>()).add(cell.packedXZ());
            var dimensions = new ListTag();
            grouped.forEach((dim,coordinates) -> {
                var area = new CompoundTag();
                area.putString("Dimension",dim.toString());
                area.putLongArray("Plots",coordinates);
                dimensions.add(area);
            });
            row.put("Dimensions",dimensions);
            states.add(row);
        });
        data.put("States",states);
        root.put(KEY,data);
    }
}
