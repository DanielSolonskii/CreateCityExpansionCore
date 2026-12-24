package com.example.examplemod.city;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.alliance.AllianceService;
import com.example.examplemod.estate.Estate;
import com.example.examplemod.estate.EstateManager;
import com.example.examplemod.network.StateLandRequestPayload;
import com.example.examplemod.network.StateLandSnapshotPayload;
import com.example.examplemod.network.StateBoundaryPayload;
import com.example.examplemod.network.StateMapBoundariesPayload;
import com.example.examplemod.network.CityBoundariesPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.*;

import static com.example.examplemod.alliance.AllianceBook.Action.*;
import static com.example.examplemod.network.StateLandRequestPayload.Action.CLAIM;
import static com.example.examplemod.network.StateLandRequestPayload.Action.RELEASE;

/** Public land in the real city grid, including a second dimension and two sovereign states. */
final class StateLandCheck {
    private static final ResourceLocation WORLD = Level.OVERWORLD.location(), OTHER = Level.NETHER.location();
    private final CityManager cities = new CityManager();
    private final AllianceBook book = new AllianceBook();
    private final City port = city("Port",WORLD,0), mine = city("Mine",OTHER,0),
            hill = city("Hill",WORLD,4), lake = city("Lake",WORLD,10), draft = city("Draft",WORLD,20);
    private final AllianceBook.Funds empty = new AllianceBook.Funds() {
        public long balance(UUID state) { return 0; }
        public boolean transfer(UUID request, UUID state, UUID city, long amount, boolean deposit) { return false; }
    };
    private int checks;

    static void run() {
        new StateLandCheck().test();
        WarCheck.run();
    }

    private City city(String name, ResourceLocation dim, int x) {
        return cities.createCity(name, UUID.randomUUID(), dim, new BlockPos(x*CityPlot.PLOT_SIZE,64,0));
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void act(City city, AllianceBook.Alliance state, AllianceBook.Action action, UUID target, String expected) {
        var directory = AllianceService.directory(cities);
        String text = action == CREATE ? city.getName() : action == FOUND ? "Charter" : "";
        var command = new AllianceBook.Command(UUID.randomUUID(),action,state == null ? null : state.id,target,
                state == null ? 0 : state.revision,text,"",0xD6B454,0);
        var result = book.apply(command,city.getOwner(),directory.get(city.getId()),directory,"Mayor",
                System.currentTimeMillis(),empty);
        check(expected.equals(result),action+" returned "+result);
    }

    private AllianceBook.Alliance found(City first, City second) {
        act(first,null,CREATE,null,"created");
        var state = book.city(first.getId());
        act(first,state,INVITE,second.getId(),"proposed");
        act(second,state,ACCEPT,null,"ok");
        act(first,state,FOUND,first.getId(),"proposed");
        act(second,state,YES,state.proposals.keySet().iterator().next(),"voted");
        return state;
    }

    private static Estate estate(City city, CityPlot plot) {
        return new Estate(UUID.randomUUID(),city.getId(),"Outpost",plot.dimension(),
                new BlockPos(plot.centerX(),64,plot.centerZ()),1,Set.of(plot));
    }

    private StateLandSnapshotPayload view(City city, ResourceLocation dim) {
        return cities.stateLand().request(city.getOwner(),StateLandRequestPayload.view(dim),p -> true);
    }

    private StateLandSnapshotPayload edit(City city, StateLandRequestPayload.Action action, String expected,
                                          CityPlot... plots) {
        var dim = plots[0].dimension();
        var before = view(city,dim);
        var req = new StateLandRequestPayload(action,dim,before.ownState(),before.revision(),List.of(plots));
        var after = cities.stateLand().request(city.getOwner(),req,p -> true);
        check(expected.equals(after.result()),action+" expected "+expected+", got "+after.result());
        if (!"claimed".equals(expected) && !"released".equals(expected)) {
            check(before.revision() == after.revision() && before.states().equals(after.states()),"atomic rejection");
        }
        return after;
    }

    private void exclave(){
        var distant=city("Island",WORLD,240);
        cities.attachPolitics(book);
        var home=found(port,distant);
        var capital=port.getPylonPlot();
        var seat=distant.getPylonPlot();
        var a=capital.offset(0,1);
        var b=seat.offset(1,0);
        var outer=b.offset(1,0);
        edit(port,CLAIM,"claimed",outer,a,b);
        check(cities.stateLand().markedCount(home.id)==3,"two separate regions, one state quota");
        edit(distant,CLAIM,"detached",seat.offset(20,0));
        edit(distant,CLAIM,"occupied",seat);
        var map=view(distant,WORLD);
        check(map.cities().stream().anyMatch(c->home.id.equals(c.stateId()) && c.plots().contains(seat)),
                "distant member included in political map");
        var restored=CityManager.load(cities.save(new CompoundTag(),null),null);
        restored.attachPolitics(book);
        check(home.id.equals(restored.stateLand().owner(outer)) && restored.stateLand().owner(seat)==null
                && restored.getClaimOwner(seat).getId().equals(distant.getId()),"exclave survives restart without replacing private title");
    }

    private void test() {
        var island=new StateLandCheck();
        island.exclave();
        checks+=island.checks;
        cities.attachPolitics(book);
        var home = found(port,mine);
        var foreign = found(hill,lake);
        act(draft,null,CREATE,null,"created");
        var view = view(port,WORLD);
        check(view.canEdit() && view.states().size()==2 && view.ownState().equals(home.id)
                && view.limit()==700, "only founded countries");
        check(!view(draft,WORLD).canEdit() && view(draft,WORLD).ownState()==null,"draft cannot mark land");
        var publicView = cities.stateLand().request(UUID.randomUUID(),StateLandRequestPayload.view(WORLD),q->true);
        check(!publicView.canEdit() && publicView.cities().equals(view.cities()),"public outlines without management");
        check(publicView.cities().stream().anyMatch(a->a.cityId().equals(port.getId()) && home.id.equals(a.stateId())
                && a.plots().equals(List.of(port.getPylonPlot()))),"real city cells and founded state");
        check(publicView.cities().stream().anyMatch(a->a.cityId().equals(draft.getId()) && a.stateId()==null),
                "draft is independent");
        check(publicView.cities().stream().noneMatch(a->a.cityId().equals(mine.getId())),"no foreign dimension");
        wire(StateLandRequestPayload.view(WORLD),publicView);
        var p = port.getPylonPlot();
        var near = p.offset(1,0);
        var second = p.offset(2,0);
        var remote = p.offset(-8,0);
        port.setLevel(3);
        hill.setLevel(3);
        check(cities.estates().reserve(estate(port,remote),port.getOwner()) == EstateManager.Reservation.OK,
                "remote anchor reservation");
        edit(port,CLAIM,"occupied",p);
        edit(port,CLAIM,"occupied",hill.getPylonPlot());
        edit(port,CLAIM,"occupied",remote);
        edit(hill,CLAIM,"occupied",remote);
        edit(port,CLAIM,"detached",p.offset(-1,-1));
        edit(port,CLAIM,"detached",near,p.offset(50,50));
        edit(port,CLAIM,"invalid",near,near);
        edit(port,CLAIM,"occupied",near,p);
        var claim = new StateLandRequestPayload(CLAIM,WORLD,home.id,view.revision(),List.of(second,near));
        var land = cities.stateLand();
        check(land.request(hill.getOwner(),claim,q->true).result().equals("permission"),"forged country ID");
        check(land.request(UUID.randomUUID(),claim,q->true).result().equals("permission"),"non-member");
        check(land.request(port.getOwner(),claim,q->!q.equals(near)).result().equals("border"),"world border");
        UUID delegate = UUID.randomUUID();
        port.addMember(delegate);
        act(port,home,REPRESENTATIVE,delegate,"ok");
        check(land.request(port.getOwner(),claim,q->true).result().equals("permission"),"former delegate");
        var accepted = land.request(delegate,claim,q->true);
        check(accepted.result().equals("claimed") && home.id.equals(land.owner(second)),"unordered contiguous batch");
        check(land.request(delegate,claim,q->true).result().equals("stale"),"stale revision");
        act(port,home,REPRESENTATIVE,port.getOwner(),"ok");
        check(!land.request(delegate,StateLandRequestPayload.view(WORLD),q->true).canEdit(),"delegate revoked");
        check(cities.territoryAt(near).isWilderness() && cities.territoryAt(near).allows(cities,UUID.randomUUID(),true)
                && cities.getProtectionCityAt(near)==null && cities.getClaimOwner(near)==null
                && port.getClaimedPlotCount()==1,"sovereignty never adds protection or city plot costs");
        var drawings = com.example.examplemod.citymap.CityMapService.drawingLand(cities);
        check(drawings.test(com.example.examplemod.citymap.CityMapNetwork.OUTSIDE,near)
                && drawings.test(hill.getId(),near) && !drawings.test(hill.getId(),p),
                "public and cross-border roads remain visible without granting access to private plots");
        check(!cities.isPlotFree(near) && city("Overlap",WORLD,1)==null,"reject new pylon");
        check(cities.claimPlot(hill,near,hill.getOwner())==CityClaimResult.OWNED_BY_OTHER_CITY,"reject foreign growth");
        check(cities.purchasePlots(hill,hill.getOwner(),List.of(near),1,0,n -> {
            throw new AssertionError("billed for a state plot");
        })==CityClaimResult.OWNED_BY_OTHER_CITY,"reject purchase before debit");
        check(!cities.checkRelocation(hill,hill.getOwner(),near,q->true).isEmpty()
                && cities.checkRelocation(hill,hill.getOwner(),p.offset(0,6),q->true).isEmpty(),"reject relocation");
        check(cities.estates().reserve(estate(hill,near),hill.getOwner())==EstateManager.Reservation.OCCUPIED,
                "reject remote reserve");
        var otherCell = p.offset(3,0);
        edit(hill,CLAIM,"claimed",otherCell);
        var anchor = new BlockPos(second.centerX(), 70, second.centerZ());
        var local = new CityBoundariesPayload(WORLD, anchor,
                CityBoundaryNetwork.nearbyViews(cities, WORLD, anchor, UUID.randomUUID()));
        var borders = CityBoundaryNetwork.withStates(cities, local);
        var minimap = CityBoundaryNetwork.withMap(cities, local);
        check(minimap.local().equals(borders) && minimap.regions().size()==2,"distinct countries on minimap");
        var zone = minimap.regions().stream().filter(r -> r.cells().contains(near)).findFirst().orElseThrow();
        check(zone.colour()==home.color && zone.cells().containsAll(List.of(p,near,second,remote))
                && !zone.cells().contains(otherCell),"merge member cities, distant estates and unprotected state plots");
        check(minimap.regions().stream().anyMatch(r->r.colour()==foreign.color && r.cells().contains(otherCell)
                && r.cells().contains(hill.getPylonPlot())),"keep neighbour separate even with matching colour");
        var label = borders.marks().get(near);
        check(label != null && label.id().equals(home.id) && label.name().equals(home.name)
                && label.colour() == home.color && label.title().getString().contains(home.name),
                "public state identity without a city or membership");
        check(label.equals(borders.marks().get(second)) && foreign.id.equals(borders.marks().get(otherCell).id()),
                "same country across seams and distinct neighbouring country");
        check(!borders.marks().containsKey(p) && !borders.marks().containsKey(remote)
                && local.cities().stream().noneMatch(c -> c.plots().contains(near)),
                "state marks and city or estate protection remain separate");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            StateBoundaryPayload.CODEC.encode(buffer, borders);
            check(borders.equals(StateBoundaryPayload.CODEC.decode(buffer)) && !buffer.isReadable(),
                    "state and local city boundaries round trip together");
            StateMapBoundariesPayload.CODEC.encode(buffer, minimap);
            check(minimap.equals(StateMapBoundariesPayload.CODEC.decode(buffer)) && !buffer.isReadable(),
                    "national borders preserve negative offsets and local arrival snapshot");
        } finally {
            buffer.release();
        }
        edit(hill,CLAIM,"occupied",second);
        edit(hill,RELEASE,"not_owned",otherCell,second);
        edit(port,CLAIM,"occupied",otherCell);
        edit(port,CLAIM,"claimed",remote.offset(-1,0));
        var otherDim = mine.getPylonPlot().offset(1,0);
        var cross = edit(mine,CLAIM,"claimed",otherDim);
        var own = cross.states().stream().filter(e -> home.id.equals(e.id())).findFirst().orElseThrow();
        check(own.total()==4 && own.plots().equals(List.of(otherDim)),"same XZ independent across dimensions");
        edit(mine,RELEASE,"released",otherDim);
        check(CityBoundaryNetwork.countryAt(cities,otherDim)==null &&
                label.equals(CityBoundaryNetwork.countryAt(cities,near)), "release is dimension specific");
        check(cities.isPlotFree(otherDim) && !cities.isPlotFree(near),"only chosen dimension released");
        var fill = new CityPlot[StateLand.LIMIT-3];
        for (int i=0; i<fill.length;i++) fill[i]=p.offset(0,-i-1);
        var full = edit(port,CLAIM,"claimed",fill);
        var expanded = CityBoundaryNetwork.withMap(cities,local).regions().stream()
                .filter(r->r.cells().contains(near)).findFirst().orElseThrow();
        check(expanded.cells().contains(p.offset(0,-13)) && !expanded.cells().contains(p.offset(0,-17)),
                "cover widest minimap without sending entire country");
        edit(mine,CLAIM,"limit",otherDim);
        wire(claim,full);
        persistence(home.id,near,remote);
        act(port,home,DISSOLVE,null,"proposed");
        act(mine,home,YES,home.proposals.keySet().iterator().next(),"voted");
        check(CityBoundaryNetwork.countryAt(cities,near)==null
                && !CityBoundaryNetwork.withStates(cities,local).marks().containsKey(second),
                "dissolved state disappears from both HUDs");
        check(CityBoundaryNetwork.withMap(cities,local).regions().stream().noneMatch(r->r.cells().contains(p)
                || r.cells().contains(near)), "remove dissolved country's city and land outlines");
        check(land.owner(near)==null && cities.isPlotFree(near) && foreign.id.equals(land.owner(otherCell)),
                "dissolved state's land immediately reusable without affecting neighbours");
        check(city("Independent",WORLD,1)!=null,"found city on released land");
        var restored = CityManager.load(cities.save(new CompoundTag(),null),null);
        restored.attachPolitics(book);
        check(restored.getClaimOwner(near)!=null && restored.stateLand().owner(near)==null
                && restored.isPlotFree(second),"cleanup persisted with neighbouring city intact");
        new StateLandCheck().cityExpansion();
        System.out.println("PASS: "+checks+" unprotected state land, authority, occupancy, restart and network checks");
    }

    private void cityExpansion() {
        cities.attachPolitics(book);
        var state=found(port,mine);
        var p=port.getPylonPlot();
        var actor=port.getOwner();
        for(int i=1;i<=9;i++) check(cities.claimPlot(port,p.offset(0,i),actor)==CityClaimResult.CLAIMED,"reach paid tier");
        var a=p.offset(1,0);
        var b=p.offset(2,0);
        var neutral=p.offset(2,1);
        edit(port,CLAIM,"claimed",a,b);
        var land=cities.stateLand();
        var free=land.freeCityPlots(port);
        check(free.equals(Set.of(a.packedXZ(),b.packedXZ())) && land.freeCityPlots(mine).isEmpty(),"quote by dimension");
        var quote=new com.example.examplemod.network.LandMarketPayload(1,10,25,0,LandPrices.active(),free);
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            var codec=com.example.examplemod.network.LandMarketPayload.CODEC;
            codec.encode(buf,quote);
            check(quote.equals(codec.decode(buf)) && !buf.isReadable(),"free plot market round trip");
        } finally { buf.release(); }
        java.util.function.LongPredicate noDebit=n->{throw new AssertionError("unexpected charge "+n);};
        check(cities.purchasePlots(port,actor,List.of(a),10,100,noDebit)==CityClaimResult.PRICE_CHANGED,"reject old quote");
        check(cities.purchasePlots(port,actor,List.of(a),10,0,noDebit)==CityClaimResult.CLAIMED,"free beyond first ten");
        check(land.owner(a)==null && cities.getClaimOwner(a)==port && state.id.equals(land.owner(b)),"transfer only selected");
        var mixed=List.of(neutral,b);
        check(cities.purchasePlots(port,actor,mixed,11,0,noDebit)==CityClaimResult.PRICE_CHANGED,"neutral still paid");
        check(cities.purchasePlots(port,actor,mixed,11,100,n->false)==CityClaimResult.INSUFFICIENT_FUNDS
                && state.id.equals(land.owner(b)) && port.getClaimedPlotCount()==11,"failed batch leaves title intact");
        check(cities.purchasePlots(port,actor,List.of(b,neutral),11,100,n->n==100)==CityClaimResult.CLAIMED,"mixed batch");
        check(land.marks(state.id).isEmpty() && port.getClaimedPlotCount()==13,"remove last mark and count all plots");
        var restored=CityManager.load(cities.save(new CompoundTag(),null),null);
        restored.attachPolitics(book);
        check(restored.stateLand().available() && restored.stateLand().owner(b)==null
                && restored.getClaimOwner(b).getId().equals(port.getId()),"no overlapping titles after reload");
        System.out.println("PASS: "+checks+" city expansion and own-state pricing checks");
    }

    private void persistence(UUID state, CityPlot near, CityPlot remote) {
        var saved = cities.save(new CompoundTag(),null);
        var restored = CityManager.load(saved,null);
        check(!restored.isPlotFree(near) && restored.territoryAt(near).isWilderness(),"pending politics still reserves");
        restored.attachPolitics(book);
        check(state.equals(restored.stateLand().owner(near)) && restored.estates().at(remote)!=null,
                "marks and private estates round trip");
        var loaded = restored.stateLand().request(port.getOwner(),StateLandRequestPayload.view(WORLD),p->true);
        check(loaded.equals(view(port,WORLD)),"revision and full snapshot preserved");
        var future = saved.copy();
        future.getCompound(StateLand.KEY).putInt("Version",99);
        var invalid = CityManager.load(future,null);
        invalid.attachPolitics(book);
        check(invalid.stateLand().request(port.getOwner(),StateLandRequestPayload.view(WORLD),p->true)
                .result().equals("unavailable") && !invalid.isPlotFree(near) && invalid.territoryAt(near).isWilderness()
                && invalid.save(new CompoundTag(),null).get(StateLand.KEY).equals(future.get(StateLand.KEY)),
                "preserve unsupported data with no unearned protection");
        saved.remove(StateLand.KEY);
        var legacy = CityManager.load(saved,null);
        legacy.attachPolitics(book);
        check(legacy.isPlotFree(near) && legacy.estates().at(remote)!=null,"old worlds have empty borders");
    }

    private void wire(StateLandRequestPayload request, StateLandSnapshotPayload response) {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            for (var message : List.of(request,StateLandRequestPayload.view(OTHER))) {
                StateLandRequestPayload.STREAM_CODEC.encode(buf,message);
                check(message.equals(StateLandRequestPayload.STREAM_CODEC.decode(buf)) && !buf.isReadable(),"request codec");
            }
            StateLandSnapshotPayload.STREAM_CODEC.encode(buf,response);
            check(response.equals(StateLandSnapshotPayload.STREAM_CODEC.decode(buf)) && !buf.isReadable(),"snapshot codec");
        } finally { buf.release(); }
    }
}
