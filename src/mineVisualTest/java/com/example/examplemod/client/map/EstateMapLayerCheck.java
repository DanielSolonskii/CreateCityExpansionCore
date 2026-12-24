package com.example.examplemod.client.map;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.EstatePublicProfile;
import com.example.examplemod.city.WarView.Cell;
import com.example.examplemod.city.WarView.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Camera, filtering and boundary regressions for the atlas estate layer, without a graphics context. */
final class EstateMapLayerCheck {
    private static int checks;

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }

    static void run() {
        var dim = ResourceLocation.withDefaultNamespace("overworld");
        var office = new CityPlot(dim, -1, -1);
        var full=StateLandGeometry.rectangle(office.offset(14,19),office);
        check(full.size()==300 && full.getFirst().equals(office), "reversed drag selects exactly 300 plots");
        {
            var city=java.util.Set.of(office,office.offset(1,0));
            check(StateLandGeometry.rectangle(office,office.offset(701,0),city).size()==700,"own city costs zero");
            check(StateLandGeometry.rectangle(office,office.offset(702,0),city).isEmpty(),"701 free cells rejected");
            check(StateLandGeometry.rectangle(office.offset(2,0),office,city).equals(List.of(office.offset(2,0))),"skip only own plots");
        }
        var area=StateLandGeometry.shape(full);
        check(area.sides().size()==4 && area.rows().size()==20
                && area.bounds().equals(new StateLandGeometry.Bounds(-50,-50,700,950)),
                "50 block grid, merged exterior and negative half-open spans");
        check(StateLandGeometry.rectangle(office,office.offset(34,19)).size()==700,"select full state");
        check(StateLandGeometry.rectangle(office,office.offset(700,0)).isEmpty(), "reject oversized rectangles");
        check(StateLandGeometry.rectangle(office,new CityPlot(ResourceLocation.withDefaultNamespace("the_nether"),0,0))
                .isEmpty(),"never cross dimensions");
        check(StateLandGeometry.rectangle(office,office).equals(List.of(office)), "single state plot");
        var donut=new java.util.ArrayList<>(StateLandGeometry.rectangle(office,office.offset(2,2)));
        donut.remove(office.offset(1,1));
        check(StateLandGeometry.shape(donut).sides().size()==8, "protected holes retain all four inner borders");
        check(StateLandGeometry.shape(List.of(office,office.offset(1,1))).sides().size()==8,
                "diagonal cells have independent contours");
        var east = office.offset(1, 0);
        var south = office.offset(0, 1);
        var a=new UUID(1,1);
        var b=new UUID(1,2);
        var cityCell=new Cell(office,a,a,Kind.CITY,true);
        var eastCell=new Cell(east,b,b,Kind.STATE,true);
        var southCell=new Cell(south,b,b,Kind.ESTATE,true);
        var corner=new Cell(office.offset(1,1),b,b,Kind.CITY,false);
        var line = WarFrontGeometry.between(dim,a,b,List.of(cityCell,eastCell,southCell,corner));
        check(line.first().equals(Set.of(office)) && line.second().equals(Set.of(east,south)),
                "all three kinds of land participate, only eligible plots are highlighted");
        check(line.edges().size()==2 && line.edges().contains(new WarFrontGeometry.Edge(true,0,-50))
                && line.edges().contains(new WarFrontGeometry.Edge(false,0,-50)),
                "both shared edges anchored at the common boundary, including negative cells");
        var reverse=WarFrontGeometry.between(dim,b,a,List.of(cityCell,eastCell,southCell,corner));
        check(reverse.edges().size()==2 && reverse.second().size()==1,"a single target along two edges");
        var otherDimension = new CityPlot(ResourceLocation.withDefaultNamespace("the_nether"),0,-1);
        var local=WarFrontGeometry.between(dim,a,b,List.of(cityCell,new Cell(otherDimension,b,b,Kind.ESTATE,true)));
        check(local.edges().isEmpty() && local.second().isEmpty() && local.cells().size()==1,
                "no cross-world line, highlight or hover even when coordinates match");
        check(WarFrontGeometry.between(dim,a,b,List.of(cityCell,corner)).edges().isEmpty(),
                "corners do not draw a false front");
        var isolated=WarFrontGeometry.between(dim,a,b,List.of(southCell,corner));
        check(isolated.edges().isEmpty() && isolated.second().equals(Set.of(south)),
                "isolated territory can be captured without a local shared side");
        var occupied=new Cell(east,b,a,Kind.STATE,true);
        var shifted=WarFrontGeometry.between(dim,a,b,List.of(cityCell,occupied,southCell,corner));
        check(shifted.cells().get(east).owner().equals(b) && shifted.first().contains(east)
                && !shifted.second().contains(east),"recapture leaves legal ownership in place");
        check(!shifted.edges().contains(new WarFrontGeometry.Edge(true,0,-50))
                && shifted.edges().contains(new WarFrontGeometry.Edge(false,0,0)),
                "control advances without changing the state border snapshot");
        check(!shifted.second().contains(corner.plot()),"server may exclude an adjacent cell");
        var many=new java.util.ArrayList<Cell>();
        for (int n=0;n<340;n++) many.add(new Cell(office.offset(n,0),b,a,Kind.ESTATE,true));
        check(WarFrontGeometry.between(dim,a,b,many).first().size()==340,
                "control is not capped by the number of state markers");
        check(WarFrontGeometry.filled(0,100)==0 && WarFrontGeometry.filled(90_001,100)==50
                && WarFrontGeometry.filled(180_000,100)==99 && WarFrontGeometry.filled(180_001,100)==100,
                "control changes only after more than three minutes");
        check(WarFrontGeometry.held(-1).equals("0:00") && WarFrontGeometry.held(59_999).equals("0:59")
                && WarFrontGeometry.held(120_000).equals("2:00") && WarFrontGeometry.held(180_000).equals("3:00"),
                "hold clock uses server milliseconds without extrapolating through a contest");
        check(WarFrontGeometry.seconds(1200,199)==2 && WarFrontGeometry.seconds(1200,200)==1
                && WarFrontGeometry.seconds(1200,1199)==1 && WarFrontGeometry.seconds(1200,1201)==0,
                "countdowns use server time and only reach zero on expiry");
        var id = new UUID(0, 1);
        var city = new UUID(0, 2);
        var estate = new EstatePublicProfile(id, city, "Порт", dim, new BlockPos(-1, 60, -2), 2, Set.of(office, east, south));
        var shape = new EstateMapLayer.Shape(estate);
        check(shape.left == -50 && shape.right == 50 && shape.top == -50 && shape.bottom == 50, "negative bounds");
        check(shape.edges.size() == 8, "L-shaped estate omits interior edges");
        for (var edge : shape.edges) {
            int x = edge.vertical() ? edge.fixed() : edge.from();
            int z = edge.vertical() ? edge.from() : edge.fixed();
            var first = CityPlot.at(dim, x, z);
            var second = first.offset(edge.vertical() ? -1 : 0, edge.vertical() ? 0 : -1);
            check(estate.plots().contains(first) == edge.positive() && estate.plots().contains(second) != edge.positive(),
                    "both outside corners and inner elbows must receive the stroke on the occupied side");
        }
        var layer = new EstateMapLayer();
        layer.prepare(List.of(estate), id, -1, -1);
        check(id.equals(layer.estateAt(east, 0, 0)), "outlying plot selectable");
        check(layer.estateAt(east.offset(0, 1), 0, 0) == null, "unowned corner excluded");
        check(layer.estateAt(new CityPlot(ResourceLocation.withDefaultNamespace("the_nether"), -1, -1), 0, 0) == null,
                "same coordinates in another dimension excluded");
        var reduced = new EstatePublicProfile(id, city, "Порт", dim, estate.office(), 2, Set.of(office));
        layer.prepare(List.of(reduced), id, -1, -1);
        check(layer.estateAt(east, 0, 0) == null && id.equals(layer.estateAt(office, 0, 0)), "snapshot replaced for same id");
        layer.prepare(List.of(), id, -1, -1);
        check(layer.estateAt(office, 0, 0) == null, "filter removes stale hits");

        var labels = new MapLabelLayout();
        labels.begin(5, 6, 90, 90);
        labels.reserve(35, 38, 21, 21);
        shape.stamp(labels, 45, 48, 7);
        check(shape.radius == 7 && !shape.markerAt(45, 48) && shape.markerAt(shape.x, shape.y),
                "displaced shield stays clickable and leaves the city marker intact");
        check(!shape.markerAt(shape.x + 8, shape.y), "exclusive right edge of seal");
        labels.begin(5, 6, 90, 90);
        labels.reserve(5, 6, 90, 90);
        shape.stamp(labels, 45, 48, 7);
        check(shape.radius == 0 && !shape.markerAt(shape.x, shape.y), "hidden seal loses its hit area");

        var projection = new MapProjection();
        for (double zoom : new double[]{AtlasMapScale.MIN_ZOOM, .23, .51, .875, 1.77, AtlasMapScale.MAX_ZOOM}) {
            projection.frame(13.875, -9.625, zoom, 17, 26, 765, 461);
            for (int p = -5; p <= 5; p++) {
                var cell = new CityPlot(dim, p, -p);
                int left = (int) Math.floor(projection.screenX(cell.minX()));
                int right = (int) Math.floor(projection.screenX(cell.maxX() + 1));
                int top = (int) Math.floor(projection.screenY(cell.minZ()));
                int bottom = (int) Math.floor(projection.screenY(cell.maxZ() + 1));
                check(EstateMapLayer.estatePlotAt(dim, projection.worldX(left + 1), projection.worldZ(top + 1)).equals(cell),
                        "top-left pixel belongs to rendered plot");
                check(EstateMapLayer.estatePlotAt(dim, projection.worldX(right), projection.worldZ(bottom)).equals(cell),
                        "bottom-right pixel belongs to rendered plot");
                check(EstateMapLayer.estatePlotAt(dim, projection.worldX(right + 1), projection.worldZ(bottom + 1))
                        .equals(cell.offset(1, 1)), "next pixel belongs to diagonal neighbour");
            }
        }
        System.out.println("PASS: " + checks + " estate layer boundary, clipping, projection and selection checks");
    }
}
