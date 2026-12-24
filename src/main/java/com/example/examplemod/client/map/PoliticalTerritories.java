package com.example.examplemod.client.map;

import com.example.examplemod.city.CityColors;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityPublicProfile;
import com.example.examplemod.city.EstatePublicProfile;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.AllianceClient;
import com.example.examplemod.network.CityMapPeersPayload.Peer;
import com.example.examplemod.network.StateLandSnapshotPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Legal geography of one atlas. Military control is a separate pass above this layer. */
public final class PoliticalTerritories {
    public static final double OVERVIEW = .15, PARCELS = .45;
    private static final int CREAM = 0xffffedc5, BRASS = MapPalette.SELECTED, INK = MapPalette.PAPER_SUNK;
    private enum Kind { STATE, CITY, ESTATE }
    private record Region(Kind kind, UUID country, int rgb, int overviewRgb, String name, int x, int z, StateLandGeometry.Shape shape) {}
    private final List<Region> regions = new ArrayList<>();
    private final List<Region> captions = new ArrayList<>();
    private final Map<CityPlot, UUID> cities = new HashMap<>();
    private final Map<CityPlot, EstatePublicProfile> estates = new HashMap<>();
    private final Map<UUID, UUID> states = new HashMap<>();
    private final Map<Region, UUID> cityIds = new java.util.IdentityHashMap<>();
    private StateLandSnapshotPayload snapshot;
    private List<Peer> peers;
    private List<CityPublicProfile> owners;
    private ResourceLocation dimension;

    public CityPublicProfile cityAt(CityPlot plot) { return CityPublicDirectory.profile(cities.get(plot)); }
    public EstatePublicProfile estateAt(CityPlot plot) { return estates.get(plot); }
    public UUID stateOf(UUID cityId) { return states.get(cityId); }

    /** Geometry and hit testing share exactly the same server cells. Never infer a city radius. */
    private void prepare(CityMapPanel map, StateLandLayer borders) {
        var next = borders.snapshot();
        var dim = map.dimensionId();
        if (next != null && !dim.equals(next.dimension())) next = null;
        var directory = CityPublicDirectory.estateCities(dim);
        if (snapshot == next && peers == map.planningTerritories() && owners == directory && dim.equals(dimension)) return;
        snapshot = next;
        peers = map.planningTerritories();
        owners = directory;
        dimension = dim;
        regions.clear();
        cities.clear();
        cityIds.clear();
        estates.clear();
        states.clear();
        var areas = new HashMap<UUID, List<CityPlot>>();
        var colors = new HashMap<UUID, Integer>();
        if (snapshot != null) {
            // Merge all public cells once so the national outline survives hidden city/estate layers.
            var domestic = new HashMap<UUID, List<CityPlot>>();
            for (var area : snapshot.cities()) {
                areas.put(area.cityId(),area.plots());
                if (area.stateId() == null) continue;
                states.put(area.cityId(),area.stateId());
                if (!area.plots().isEmpty()) domestic.computeIfAbsent(area.stateId(),id->new ArrayList<>()).addAll(area.plots());
            }
            for (var owner : owners) {
                var country = states.get(owner.id());
                if (country == null) continue;
                for (var estate : owner.estates()) if (estate.dimension().equals(dim)) {
                    domestic.computeIfAbsent(country,id->new ArrayList<>()).addAll(estate.plots());
                }
            }
            for (var country : snapshot.states()) {
                colors.put(country.id(),country.color());
                var land=domestic.get(country.id());
                if (land!=null) land.addAll(country.plots());
                var shape = land==null || land.isEmpty() ? borders.shape(country.id()) : StateLandGeometry.shape(land);
                var anchor = shape == null ? null : anchor(land==null?country.plots():land);
                if (anchor != null) regions.add(new Region(Kind.STATE,country.id(),country.color(),country.color(),country.name(),
                        anchor.centerX(),anchor.centerZ(),shape));
            }
        }
        for (var peer : peers) {
            var plots = areas.get(peer.cityId());
            if (plots == null) plots = List.copyOf(peer.plots());
            for (var p : plots) cities.put(p,peer.cityId());
            int hue = colors.getOrDefault(states.get(peer.cityId()),peer.colorRgb());
            regions.add(new Region(Kind.CITY,states.get(peer.cityId()),peer.colorRgb(),hue,peer.name(),peer.pylonX(),peer.pylonZ(),
                    plots.isEmpty() ? null : StateLandGeometry.shape(plots)));
            cityIds.put(regions.getLast(),peer.cityId());
        }
        for (var city : owners) for (var estate : city.estates()) {
            if (!estate.dimension().equals(dim)) continue;
            for (var p : estate.plots()) estates.put(p,estate);
            int hue = colors.getOrDefault(states.get(city.id()),city.colour());
            regions.add(new Region(Kind.ESTATE,states.get(city.id()),city.colour(),hue,estate.name(),estate.office().getX(),estate.office().getZ(),
                    StateLandGeometry.shape(List.copyOf(estate.plots()))));
        }
    }

    /** Anchor the label on a real cell of the largest contiguous territory, away from remote estates. */
    private static CityPlot anchor(List<CityPlot> plots) {
        if (plots.size()<2) return plots.getFirst();
        var remaining=new java.util.HashSet<>(plots);
        var component=new ArrayList<CityPlot>();
        CityPlot anchor = plots.getFirst();
        int largest=0;
        for (var start:plots) {
            if (!remaining.remove(start)) continue;
            component.clear();
            component.add(start);
            long sumX=0,sumZ=0;
            for (int i=0;i<component.size();i++) {
                var cell=component.get(i);
                sumX+=cell.centerX();
                sumZ+=cell.centerZ();
                for (var next:cell.neighbours()) if (remaining.remove(next)) component.add(next);
            }
            if (component.size()>largest) {
                largest=component.size();
                long cx=sumX/largest, cz=sumZ/largest, best=Long.MAX_VALUE;
                for (var p:component) {
                    long dx=p.centerX()-cx,dz=p.centerZ()-cz;
                    if (dx*dx+dz*dz<best) {
                        best=dx*dx+dz*dz;
                        anchor=p;
                    }
                }
            }
            if (remaining.size()<=largest) break;
        }
        return anchor;
    }

    public void paint(GuiGraphics g, CityMapPanel map, StateLandLayer borders, int mouseX, int mouseY,boolean military) {
        var layers=new PoliticalLayers();
        layers.front=military;
        paint(g,map,borders,mouseX,mouseY,layers);
    }

    private UUID hoverCountry(CityPlot plot, StateLandLayer borders) {
        var state=borders.at(plot);
        if (state!=null) return state.id();
        var estate=estates.get(plot);
        return states.get(estate==null?cities.get(plot):estate.cityId());
    }

    private boolean capital(Region region) {
        if (region.country==null || region.kind!=Kind.CITY) return false;
        UUID id=cityIds.get(region);
        var state=AllianceClient.forCity(id);
        return state!=null && state.hasUUID("Id") && region.country.equals(state.getUUID("Id"))
                && state.hasUUID("Capital") && id.equals(state.getUUID("Capital"));
    }

    public void paint(GuiGraphics g, CityMapPanel map, StateLandLayer borders, int mouseX, int mouseY, PoliticalLayers layers) {
        prepare(map,borders);
        if (layers.capitals) AllianceClient.ensure();
        boolean far = map.zoom() <= OVERVIEW;
        boolean detailed = map.zoom() >= PARCELS;
        var hover=mouseX>=map.viewportLeft() && mouseX<map.viewportRight() && mouseY>=map.viewportTop()
                && mouseY<map.viewportBottom() ? StateLandLayer.plot(map,mouseX,mouseY) : null;
        UUID selected=hover==null?null:hoverCountry(hover,borders);
        for (var region : regions) {
            if (region.shape == null) continue;
            boolean show=switch(region.kind) {
                case STATE -> layers.borders;
                case CITY -> layers.cities && !far;
                case ESTATE -> layers.estates && !far;
            };
            boolean nationalArea=region.kind==Kind.STATE && layers.fill;
            if (!show && !nationalArea) continue;
            var box = region.shape.bounds();
            if (map.worldToScreenX(box.right()) <= map.viewportLeft() || map.worldToScreenX(box.left()) >= map.viewportRight()
                    || map.worldToScreenY(box.bottom()) <= map.viewportTop() || map.worldToScreenY(box.top()) >= map.viewportBottom()) continue;
            int alpha = switch (region.kind) {
                case STATE -> far ? 123 : detailed ? 54 : 86;
                case CITY -> far ? 150 : detailed ? 99 : 133;
                case ESTATE -> detailed ? 72 : 93;
            };
            boolean focus=selected!=null && selected.equals(region.country);
            int national=layers.ink(region.country,region.overviewRgb,borders);
            if (focus) alpha+=36;
            else if (selected!=null) alpha=alpha*2/3;
            int fill = CityColors.argb(national,alpha*layers.opacity/100);
            boolean filled=layers.fill && layers.opacity>0;
            boolean grid=detailed && layers.grid && (region.kind==Kind.STATE || region.country==null || !layers.fill && !layers.borders);
            if (filled || grid) for (var span : region.shape.rows()) {
                int l = map.worldToScreenX(span.left()), r = map.worldToScreenX(span.right());
                int t = map.worldToScreenY(span.top()), b = map.worldToScreenY(span.bottom());
                if (r <= map.viewportLeft() || l >= map.viewportRight() || b <= map.viewportTop() || t >= map.viewportBottom()) continue;
                if (filled) g.fill(l,t,r,b,fill);
                if (grid) {
                    g.fill(l,t,r,t+1,0x6325201b);
                    for (int wx=span.left()+CityPlot.PLOT_SIZE; wx<span.right(); wx+=CityPlot.PLOT_SIZE) {
                        int x = map.worldToScreenX(wx);
                        if (x >= map.viewportRight()) break;
                        if (x >= map.viewportLeft()) g.fill(x,t,x+1,b,0x6325201b);
                    }
                }
            }
            if (!show) continue;
            int ink = switch (region.kind) {
                case STATE -> CityColors.argb(CityColors.lift(national,85),255);
                case CITY -> CREAM;
                case ESTATE -> BRASS;
            };
            if (focus && region.kind==Kind.STATE) ink=CREAM;
            int thickness = far ? (focus?2:1) : region.kind == Kind.STATE || detailed ? 3 : 2;
            for (var edge : region.shape.sides()) edge(g,map,edge,ink,thickness,region.kind == Kind.ESTATE);
        }
        if (hover!=null && !far) {
            var p = hover;
            if ((layers.cities && cities.containsKey(p)) || (layers.estates && estates.containsKey(p))
                    || (layers.borders || layers.fill) && selected!=null) {
                int x = map.worldToScreenX(p.minX()), y = map.worldToScreenY(p.minZ());
                g.renderOutline(x,y,map.worldToScreenX(p.maxX()+1)-x,map.worldToScreenY(p.maxZ()+1)-y,CREAM);
            }
        }
    }

    /** Render after the occupation stripes and before the map's deferred label pass. */
    public void labels(GuiGraphics g, CityMapPanel map, StateLandLayer borders, boolean names, boolean military) {
        var layers=new PoliticalLayers();
        layers.names=names;
        layers.front=layers.candidates=military;
        labels(g,map,borders,layers);
    }

    public void labels(GuiGraphics g, CityMapPanel map, StateLandLayer borders, PoliticalLayers layers) {
        boolean far = map.zoom() <= OVERVIEW;
        if (layers.front) reserveTargets(map,borders);
        // Keep the entire chain of selectable cells visible, even beside a long city name.
        if (layers.candidates && !far) for (var war:borders.front().live()) {
            if (war.phase()!=com.example.examplemod.city.WarView.Phase.READY
                    && war.phase()!=com.example.examplemod.city.WarView.Phase.PREPARE) continue;
            for (var cell:borders.front().candidates(war)) {
                int l=map.worldToScreenX(cell.minX()),t=map.worldToScreenY(cell.minZ());
                int w=map.worldToScreenX(cell.maxX()+1)-l,h=map.worldToScreenY(cell.maxZ()+1)-t;
                map.labels().reserve(l,t,w,h);
            }
        }
        captions.clear();
        for (var region : regions) {
            if (region.kind == Kind.STATE) {
                if (layers.names && (layers.fill || layers.borders) && map.zoom() < PARCELS) {
                    int ink=layers.ink(region.country,region.rgb,borders);
                    captions.add(ink==region.rgb?region:new Region(region.kind,region.country,ink,ink,region.name,
                            region.x,region.z,region.shape));
                }
            } else {
                boolean seat=layers.capitals && capital(region);
                if (!seat && (far || !(region.kind==Kind.CITY ? layers.cities : layers.estates))) continue;
                if (marker(g,map,region,far,seat) && layers.names && !far
                        && (region.kind == Kind.CITY || map.zoom() >= PARCELS)) captions.add(region);
            }
        }
        for (var region : captions) caption(g,map,region);
    }

    /** Account for WarFrontOverlay.target clamping the progress badge against viewport edges. */
    private void reserveTargets(CityMapPanel map, StateLandLayer borders) {
        for (var war : borders.front().live()) {
            var target = war.target();
            if (target == null || !target.dimension().equals(dimension)) continue;
            int x = map.worldToScreenX(target.centerX()), y = map.worldToScreenY(target.centerZ());
            int r = Math.max(6,(int)(map.zoom()*CityPlot.PLOT_SIZE/2));
            if (x+r < map.viewportLeft() || x-r >= map.viewportRight() || y+r < map.viewportTop() || y-r >= map.viewportBottom()) continue;
            if (map.zoom() <= OVERVIEW) {
                map.labels().reserve(x-5,y-5,11,11);
                continue;
            }
            r += 5;
            map.labels().reserve(x-r,y-r,2*r+1,2*r+1);
            if (map.viewportRight()-map.viewportLeft() < 84 || map.viewportBottom()-map.viewportTop() < 52) continue;
            int w = Math.min(169,map.viewportRight()-map.viewportLeft());
            int l = Math.clamp(x-w/2,map.viewportLeft(),map.viewportRight()-w);
            int t = BattleTimeline.badgeTop(y,r-5,map.viewportTop(),map.viewportBottom())-1;
            map.labels().reserve(l,t,w,17);
        }
    }

    /** Inset both sides of a shared edge. The city rail and estate stitches survive equal banner colours. */
    private static void edge(GuiGraphics g, CityMapPanel map, StateLandGeometry.Side side, int ink, int width, boolean stitches) {
        boolean v = side.vertical();
        int fixed = v ? map.worldToScreenX(side.fixed()) : map.worldToScreenY(side.fixed());
        int start = v ? map.worldToScreenY(side.from()) : map.worldToScreenX(side.from());
        int end = v ? map.worldToScreenY(side.to()) : map.worldToScreenX(side.to());
        int a = Math.max(start,v ? map.viewportTop() : map.viewportLeft());
        int b = Math.min(end,v ? map.viewportBottom() : map.viewportRight());
        int low = side.positive() ? fixed : fixed-width;
        if (a >= b || low+width <= (v ? map.viewportLeft() : map.viewportTop())
                || low >= (v ? map.viewportRight() : map.viewportBottom())) return;
        if (width > 1) {
            if (v) g.fill(low,a,low+width,b,INK);
            else g.fill(a,low,b,low+width,INK);
            if (side.positive()) low++;
            width--;
        }
        int step = stitches ? 9 : b-a;
        for (int i = stitches ? a-Math.floorMod(a-start,step) : a; i < b; i+=step) {
            int first = Math.max(i,a), last = stitches ? Math.min(i+6,b) : b;
            if (last <= first) continue;
            if (v) g.fill(low,first,low+width,last,ink);
            else g.fill(first,low,last,low+width,ink);
        }
    }

    private static boolean marker(GuiGraphics g, CityMapPanel map, Region region, boolean far,boolean seat) {
        boolean city = region.kind == Kind.CITY;
        if (!city && far) return false;
        int x = map.worldToScreenX(region.x+.5), y = map.worldToScreenY(region.z+.5);
        int r = seat ? 6 : far ? 3 : 5;
        if (!map.labels().fits(x-r,y-r,2*r+1,2*r+1)) return false;
        map.labels().reserve(x-r,y-r,2*r+1,2*r+1);
        if (seat) {
            g.fill(x-r,y-r,x+r+1,y+r+1,INK);
            g.fill(x-4,y,x+5,y+3,BRASS);
            g.fill(x-4,y-2,x-2,y,BRASS);
            g.fill(x+3,y-2,x+5,y,BRASS);
            g.fill(x-1,y-4,x+2,y,CREAM);
            g.fill(x-4,y+4,x+5,y+5,CREAM);
        } else if (city) {
            g.fill(x-r,y-r,x+r+1,y+r+1,INK);
            g.fill(x-r+1,y-r+1,x+r,y+r,CREAM);
            if (far) g.fill(x-1,y-1,x+2,y+2,CityColors.argb(region.rgb,255));
            else {
                g.fill(x-3,y-4,x-1,y-2,INK);
                g.fill(x+1,y-4,x+3,y-2,INK);
                g.fill(x-1,y+1,x+2,y+5,INK);
            }
        } else {
            for (int i=-r; i<=r; i++) {
                int w = r-Math.abs(i);
                g.fill(x-w,y+i,x+w+1,y+i+1,INK);
                if (w >= 2) g.fill(x-w+2,y+i,x+w-1,y+i+1,BRASS);
            }
        }
        return true;
    }

    private static void caption(GuiGraphics g, CityMapPanel map, Region region) {
        int x = map.worldToScreenX(region.x+.5), y = map.worldToScreenY(region.z+.5);
        if (x < map.viewportLeft() || x >= map.viewportRight() || y < map.viewportTop() || y >= map.viewportBottom()) return;
        var font = Minecraft.getInstance().font;
        boolean state = region.kind == Kind.STATE;
        int max = state ? 125 : 102;
        String text = font.width(region.name) > max ? font.plainSubstrByWidth(region.name,max-8)+"…" : region.name;
        int width = font.width(text)+(state ? 19 : 8), height = state ? 15 : 13;
        int left = map.viewportLeft()+2, right = map.viewportRight()-width-2;
        if (right < left) return;
        if (state && region.shape != null) {
            var box = region.shape.bounds();
            int west = map.worldToScreenX(box.left()), east = map.worldToScreenX(box.right());
            int north = map.worldToScreenY(box.top()), south = map.worldToScreenY(box.bottom());
            if (east-west < width+6) {
                // At atlas scale, flank small countries with their flags instead of covering the land.
                int centre = (map.viewportLeft()+map.viewportRight())/2;
                boolean startLeft = x < centre;
                int outside = startLeft ? west-width-3 : east+3;
                int above = north-height-3, below = south+3;
                int side = Math.clamp(startLeft ? Math.min(east,centre)-width-2 : Math.max(west,centre)+2,left,right);
                if (badge(g,map,region,text,outside,y-height/2,width,height)
                        || badge(g,map,region,text,side,y < (map.viewportTop()+map.viewportBottom())/2 ? above : below,width,height))
                    return;
            } else if (Math.max(left,west+3) <= Math.min(right,east-width-3)) {
                int l = Math.clamp(x-width/2,Math.max(left,west+3),Math.min(right,east-width-3));
                for (int i=0; i<=6; i++) {
                    int t = y-height/2 + (i%2==0 ? 1 : -1)*((i+1)/2)*(height+3);
                    if (t <= north || t+height >= south || crossesBorder(map,region,l,t,width,height)) continue;
                    if (badge(g,map,region,text,l,t,width,height)) return;
                }
            }
        }
        // A pair of adjacent countries can flank the same objective. Try diagonal slots too.
        for (int i=state ? 0 : 1; i<=8; i++) {
            int l = switch (i) { case 3,5,7 -> x+8; case 4,6,8 -> x-width-8; default -> x-width/2; };
            int t = switch (i) { case 1,5,6 -> y-8-height; case 2,7,8 -> y+8; default -> y-height/2; };
            if (badge(g,map,region,text,Math.clamp(l,left,right),t,width,height)) return;
        }
        // On a narrow map the centre of a country can be squeezed between its towns.
        // A final search along the visible vertical axis keeps the name on the correct side.
        if (state && region.shape!=null && map.zoom()>OVERVIEW) {
            var box=region.shape.bounds();
            int west=Math.max(left,map.worldToScreenX(box.left()));
            int east=Math.min(map.viewportRight()-2,map.worldToScreenX(box.right()));
            if (east-west<width) return;
            int l=Math.clamp(x-width/2,west,east-width);
            int north=Math.max(map.viewportTop()+2,map.worldToScreenY(box.top()));
            int south=Math.min(map.viewportBottom()-2,map.worldToScreenY(box.bottom()));
            for (int t=north;t+height<south;t+=4)
                if (badge(g,map,region,text,l,t,width,height)) return;
        }
    }

    private static boolean crossesBorder(CityMapPanel map, Region region, int l, int t, int width, int height) {
        for (var edge : region.shape.sides()) {
            if (edge.vertical()) {
                int x = map.worldToScreenX(edge.fixed());
                if (x >= l-2 && x <= l+width+2 && map.worldToScreenY(edge.from()) < t+height+2
                        && map.worldToScreenY(edge.to()) > t-2) return true;
            } else {
                int y = map.worldToScreenY(edge.fixed());
                if (y >= t-2 && y <= t+height+2 && map.worldToScreenX(edge.from()) < l+width+2
                        && map.worldToScreenX(edge.to()) > l-2) return true;
            }
        }
        return false;
    }

    private static boolean badge(GuiGraphics g, CityMapPanel map, Region region, String text, int l, int t, int width, int height) {
        if (!map.labels().fits(l-1,t-1,width+2,height+2)) return false;
        map.labels().reserve(l-1,t-1,width+2,height+2);
        boolean state = region.kind == Kind.STATE;
        int bright = CityColors.argb(CityColors.lift(region.rgb,96),255);
        g.fill(l,t+1,l+width,t+height-1,INK);
        g.fill(l+1,t,l+width-1,t+height,INK);
        if (state) {
            g.fill(l+4,t+3,l+5,t+12,CREAM);
            g.fill(l+5,t+3,l+12,t+8,bright);
            g.fill(l+2,t+height-1,l+width-2,t+height,bright);
        }
        int color = state ? bright : region.kind == Kind.CITY ? CREAM : BRASS;
        g.drawString(Minecraft.getInstance().font,text,l+(state ? 15 : 4),t+(height-8)/2,color,false);
        return true;
    }
}
