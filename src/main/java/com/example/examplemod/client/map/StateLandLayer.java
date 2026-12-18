package com.example.examplemod.client.map;

import com.example.examplemod.city.CityColors;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.network.StateLandRequestPayload;
import com.example.examplemod.network.StateLandRequestPayload.Action;
import com.example.examplemod.network.StateLandSnapshotPayload;
import com.example.examplemod.network.StateLandSnapshotPayload.Entry;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.lang.ref.WeakReference;
import java.util.*;

/** Public state borders attached to one open atlas and its confirmed world. */
public final class StateLandLayer {
    private static WeakReference<StateLandLayer> current = new WeakReference<>(null);
    private final Map<CityPlot,Entry> owner = new HashMap<>();
    private final Map<UUID,StateLandGeometry.Shape> shapes = new HashMap<>();
    private ResourceLocation dimension;
    private UUID world, view;
    private long epoch, refreshAt, deadline;
    private Action pending;
    private StateLandSnapshotPayload snapshot;
    private Entry own;
    private final WarFrontOverlay front = new WarFrontOverlay();
    private boolean hidden, editor;
    private String result = "";
    private long resultAt;

    public void sync(CityMapPanel map) {
        sync(map,false);
    }

    /** The city inspector's visibility preference must not hide the dedicated political tab. */
    public void sync(CityMapPanel map,boolean politics) {
        ResourceLocation dim = map.dimensionId();
        UUID worldId = CityPublicDirectory.worldId(dim);
        if (worldId == null) return;
        if (current.get()!=this || !worldId.equals(world) || !dim.equals(dimension)
                || !Objects.equals(view, CityPublicDirectory.viewId()) || epoch!=CityPublicDirectory.accessEpoch()) {
            current = new WeakReference<>(this);
            dimension = dim;
            world = worldId;
            view = CityPublicDirectory.viewId();
            epoch = CityPublicDirectory.accessEpoch();
            clear();
            refreshAt = 0;
            pending = null;
            result = "";
        }
        long now = Util.getMillis();
        if (pending!=null && now>=deadline) {
            clear();
            pending = null;
            result = "timeout";
            resultAt = now;
            refreshAt = now+3_000;
        }
        if (politics || !hidden || editor) {
            if (pending==null && now>=refreshAt) refresh();
            front.sync(dimension,this);
        }
    }

    private void clear() {
        snapshot=null;
        own=null;
        owner.clear();
        shapes.clear();
    }

    private boolean active() {
        return current.get()==this && world!=null && world.equals(CityPublicDirectory.worldId(dimension))
                && epoch==CityPublicDirectory.accessEpoch() && Objects.equals(view, CityPublicDirectory.viewId());
    }

    public void refresh() {
        if (!active() || pending!=null || Minecraft.getInstance().getConnection()==null) return;
        pending = Action.VIEW;
        deadline = Util.getMillis()+9_000;
        PacketDistributor.sendToServer(StateLandRequestPayload.view(dimension));
    }

    public boolean submit(Action action, List<CityPlot> plots, long revision) {
        if (!active() || !editor || pending!=null || snapshot==null || !snapshot.canEdit() || own==null
                || action==Action.VIEW || plots.isEmpty() || snapshot.revision()!=revision) return false;
        pending = action;
        deadline = Util.getMillis()+9_000;
        result = "";
        PacketDistributor.sendToServer(new StateLandRequestPayload(action,dimension,own.id(),revision,plots));
        return true;
    }

    public static void accept(StateLandSnapshotPayload value) {
        var layer = current.get();
        if (layer==null || !layer.active() || layer.pending==null || !value.dimension().equals(layer.dimension)) return;
        if ("view".equals(value.result()) && layer.pending!=Action.VIEW) return;
        layer.received(value);
    }

    private void received(StateLandSnapshotPayload value) {
        pending = null;
        refreshAt = Util.getMillis()+30_000;
        if (!value.result().equals("view")) {
            result = value.result();
            resultAt = Util.getMillis();
        }
        if (value.result().equals("unavailable") || value.result().equals("busy")) {
            if (value.result().equals("unavailable")) clear();
            refreshAt = Util.getMillis()+5_000;
            return;
        }
        if (snapshot==null || !snapshot.states().equals(value.states())) {
            clear();
            for (var row : value.states()) {
                for (var plot : row.plots()) owner.put(plot,row);
                if (!row.plots().isEmpty()) shapes.put(row.id(),StateLandGeometry.shape(row.plots()));
            }
        }
        snapshot=value;
        own=null;
        for (var row : snapshot.states()) if (row.id().equals(snapshot.ownState())) own=row;
    }

    public StateLandSnapshotPayload snapshot() { return snapshot; }
    public Entry own() { return own; }
    public WarFrontOverlay front() { return front; }
    public Entry at(CityPlot plot) { return owner.get(plot); }
    StateLandGeometry.Shape shape(UUID id) { return shapes.get(id); }
    public String result() { return Util.getMillis()-resultAt<6_000 ? result : ""; }
    public void clearResult() { result=""; }
    public boolean pending() { return pending!=null; }
    public boolean saving() { return pending==Action.CLAIM || pending==Action.RELEASE; }
    public boolean hidden() { return hidden; }
    public void toggle() { hidden=!hidden; }
    public void editor(boolean value) { editor=value; }
    public StateLandGeometry.Bounds bounds(Entry row) {
        var shape=shapes.get(row.id());
        return shape==null ? null : shape.bounds();
    }

    public static CityPlot plot(CityMapPanel map, double x, double y) {
        return EstateMapLayer.estatePlotAt(map.dimensionId(),map.screenToWorldX(Math.floor(x)+1),
                map.screenToWorldZ(Math.floor(y)+1));
    }

    void paint(GuiGraphics g, CityMapPanel map) {
        if (hidden && !editor || !map.dimensionId().equals(dimension) || !active()) return;
        if (snapshot==null) {
            // WarView has its own cell snapshot and remains usable while border polygons are loading.
            front.paint(g,map,editor);
            return;
        }
        for (var row : snapshot.states()) {
            var shape = shapes.get(row.id());
            if (shape==null) continue;
            var box = shape.bounds();
            if (map.worldToScreenX(box.right())<=map.viewportLeft() || map.worldToScreenX(box.left())>=map.viewportRight()
                    || map.worldToScreenY(box.bottom())<=map.viewportTop() || map.worldToScreenY(box.top())>=map.viewportBottom())
                continue;
            int fill = CityColors.argb(row.color(), editor ? 49 : 23);
            for (var span : shape.rows()) {
                int x=Math.max(map.viewportLeft(),map.worldToScreenX(span.left()));
                int y=Math.max(map.viewportTop(),map.worldToScreenY(span.top()));
                int r=Math.min(map.viewportRight(),map.worldToScreenX(span.right()));
                int b=Math.min(map.viewportBottom(),map.worldToScreenY(span.bottom()));
                if (r>x && b>y) g.fill(x,y,r,b,fill);
            }
            int ink = CityColors.argb(CityColors.lift(row.color(),editor ? 100 : 55),editor ? 255 : 220);
            int trim = CityColors.argb(CityColors.darken(row.color(),75),230);
            for (var side : shape.sides()) paintSide(g,map,side,ink,trim);
        }
        front.paint(g,map,editor);
    }

    /** Inset both sides of a shared border so neither neighbour paints over the other. */
    private static void paintSide(GuiGraphics g, CityMapPanel map, StateLandGeometry.Side side, int ink, int trim) {
        boolean vertical = side.vertical();
        int edge = vertical ? map.worldToScreenX(side.fixed()) : map.worldToScreenY(side.fixed());
        int from = vertical ? Math.max(map.viewportTop(),map.worldToScreenY(side.from()))
                : Math.max(map.viewportLeft(),map.worldToScreenX(side.from()));
        int to = vertical ? Math.min(map.viewportBottom(),map.worldToScreenY(side.to()))
                : Math.min(map.viewportRight(),map.worldToScreenX(side.to()));
        if (from>=to) return;
        int size = map.zoom()<.12 ? 1 : map.zoom()<.32 ? 2 : 3;
        int x = side.positive() ? edge : edge-size;
        int line = side.positive() ? edge+size-1 : x;
        if (vertical) {
            if (x>=map.viewportRight() || x+size<=map.viewportLeft()) return;
            if (size>1) g.fill(x,from,x+size,to,trim);
            g.fill(line,from,line+1,to,ink);
        } else {
            if (x>=map.viewportBottom() || x+size<=map.viewportTop()) return;
            if (size>1) g.fill(from,x,to,x+size,trim);
            g.fill(from,line,to,line+1,ink);
        }
    }
}
