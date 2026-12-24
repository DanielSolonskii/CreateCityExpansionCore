package com.example.examplemod.client.screen;

import com.example.examplemod.client.CityWorldMapSession;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.ChronicleNetwork.Reply;
import com.example.examplemod.city.ChronicleNetwork.Request;
import com.example.examplemod.city.LandPrices;
import com.example.examplemod.city.WarChronicle.Page;
import com.example.examplemod.network.CityDirectoryPayload;
import com.example.examplemod.network.CityMapPeersPayload;
import com.example.examplemod.network.LandMarketPayload;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.neoforged.fml.loading.LoadingModList;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class WorldMapPanelLifecycleCheck {
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws ReflectiveOperationException, IOException {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
        checkPylonGuide();
        checkChronicleRetry();
        var session=CityWorldMapSession.INSTANCE;
        session.awaitAnchor();
        var screen=new PolishedWorldMapScreen(session);
        require(!screen.isPauseScreen(),"a cold atlas must allow the integrated server to deliver its first snapshot");
        screen.mouseReleased(1,1,0);
        screen.mouseDragged(1,1,0,2,3);
        screen.mouseScrolled(1,1,0,1);
        screen.onClose();
        int[] dismissed={0};
        screen.closeTo(target -> {
            require(target==null,"an unbound map returns to the game");
            dismissed[0]++;
        });
        require(dismissed[0]==1,"closing the loading shell navigates once");
        Object menu=new Object();
        require(AtlasViewContext.canReturn(menu,menu,true),"same container can resume");
        require(!AtlasViewContext.canReturn(new Object(),menu,true),"replacement container cannot resume");
        require(!AtlasViewContext.canReturn(menu,menu,false),"different dimension cannot resume management");
        require(AtlasViewContext.canReturn(menu,null,false),"read-only atlas has no management requirement");
        var memory=new AtlasViewContext();
        var link=new Object();
        var target=new AtlasViewContext.Target(CityMapPanel.SelectionKind.CITY,UUID.randomUUID(),BlockPos.ZERO);
        var state=new AtlasViewContext.State(345,-70,.5,true,"cargo",2,1,true,4,"city",18,target,AtlasSearch.Tab.FAVORITES,4,null,"");
        memory.put(link,"worldA:atlas",state);
        require(state.equals(memory.get(link,"worldA:atlas")),"camera, query, filters, scroll and target survive return");
        require(memory.get(link,"worldB:atlas")==null,"new save has no previous view");
        require(memory.get(link,"worldA:planning")==null,"logistics camera is independent");
        for(int i=0;i<20;i++)memory.put(link,"world"+i,state);
        require(memory.get(link,"worldA:atlas")==null,"unlikely old scopes are bounded");
        require(memory.get(new Object(),"world19")==null,"reconnect cannot reattach previous view");
        var dimension=net.minecraft.resources.ResourceLocation.withDefaultNamespace("overworld");
        session.begin(BlockPos.ZERO,dimension);
        screen.directoryReady(new com.example.examplemod.network.CityDirectoryPayload(UUID.randomUUID(),
                BlockPos.ZERO,dimension,0,0,List.of(dimension),List.of()));
        var overview=new AtlasViewContext.State(87.5,-99,.75,true,"mine",1,2,false,3,"overview:CITIES",12,null,AtlasSearch.Tab.RECENT,3,null,"");
        screen.restoreView(overview);
        require(overview.equals(screen.captureView()),"actual screen restores camera, search, filters and card scroll");
        checkWorkspaceInput(screen);
        var panel=new CityMapPanel(BlockPos.ZERO,dimension,List.of());
        var warning=new com.example.examplemod.city.CityProjectSnapshot(UUID.randomUUID(),
                com.example.examplemod.city.CityProjectType.INDUSTRIAL_MINE,dimension,BlockPos.ZERO,
                UUID.randomUUID(),dimension,1,"BLOCKED");
        panel.setProjects(List.of(warning));
        var problems=panel.problemObjects();
        require(problems.size()==1&&problems.getFirst().id().equals(warning.projectId()),"changed industry snapshot updates issues");
        panel.setProjects(List.of(warning));
        require(problems==panel.problemObjects(),"unchanged snapshot shares issue list across frames");
        panel.setProjects(List.of());
        require(panel.problemObjects().isEmpty(),"access loss clears issues");
        var train=UUID.randomUUID();
        panel.restoreView(-100.25,224.5,2);
        panel.toggleFollow(train);
        require(train.equals(panel.followedTrain()),"explicit follow binds one train");
        panel.beginPan();
        require(panel.followedTrain()==null,"a manual drag immediately releases its train");
        panel.setInertiaEnabled(false);
        require(panel.mouseDragged(1,1,0,3.5,-7.25),"the panel handles a fractional drag");
        require(panel.centerX()==-102 && panel.centerZ()==228.125,"drag changes the current camera directly at its zoom");
        require(panel.mouseReleased(1,1,0),"manual drag releases");
        panel.toggleFollow(train);
        panel.toggleMeasureTool();
        require(panel.followedTrain()==null && panel.cameraPrecisionActive(),"measurement cancels tracking");
        panel.toggleMeasureTool();
        var local=panel.addLocalPin(new BlockPos(-50,90,42));
        require(local!=null && local.id().equals(panel.addLocalPin(new BlockPos(-50,-24,42)).id())
                && panel.personalPins().size()==1,"local pin reuses horizontal coordinates");
        panel.togglePinTool();
        panel.measureFrom(local.pos());
        require(panel.measureToolActive() && !panel.pinToolActive(),"measurement from a context action excludes pin mode");
        panel.cancelPersonalTools();
        panel.setPersonalPins(List.of());
        var city=new com.example.examplemod.city.CityPublicProfile(target.id(),"Port",dimension,BlockPos.ZERO,
                0x46B29D,2,1,false,false,1,com.example.examplemod.city.CityIdentity.restore("",""));
        panel.receivePublicCities(List.of(city));
        require(panel.resolveSelection(target.kind(),target.id(),target.pos())!=null,"current directory resolves city by id");
        panel.receivePublicCities(List.of());
        require(panel.resolveSelection(target.kind(),target.id(),target.pos())==null,"removed city cannot restore an old card");
        checkRememberedAnchor(session, overview);
        session.clear();
        System.out.println("PASS: loading-screen input and close, container ownership, bounded atlas navigation, workspace hit tests and focus");
    }

    private static void checkPylonGuide() throws IOException {
        var root = Files.createTempDirectory("ccec-plot-guide");
        var player = UUID.randomUUID();
        try {
            var guide = new PylonClaimGuide(root, player);
            require(guide.shouldOpen(false) && !guide.shouldOpen(true), "respect onboarding opt-out");
            require(new PylonClaimGuide(root, player).shouldOpen(false), "interrupted guide is still unread");
            guide.dismiss();
            require(!new PylonClaimGuide(root, player).shouldOpen(false), "dismissal survives a client restart");
            require(new PylonClaimGuide(root, UUID.randomUUID()).shouldOpen(false), "players have separate receipts");
        } finally {
            Files.deleteIfExists(root.resolve("config/ccec-guides/" + player + "-city-plots.seen"));
            Files.deleteIfExists(root.resolve("config/ccec-guides"));
            Files.deleteIfExists(root.resolve("config"));
            Files.deleteIfExists(root);
        }
        for (int width : new int[]{320, 426, 854}) {
            var panel = WorldMapUiLayout.guideModal(width, 240);
            int previous = panel.x();
            for (var action : PylonClaimGuide.Action.values()) {
                var button = action.bounds(panel);
                require(button.x() >= previous && button.right() <= panel.right() && button.y() >= panel.bottom() - 36
                        && button.bottom() <= panel.bottom(), "guide buttons stay separate and below text");
                previous = button.right();
            }
        }
        var dimension = net.minecraft.resources.ResourceLocation.withDefaultNamespace("overworld");
        var pos = new BlockPos(-1, 64, 51);
        var plot = CityPlot.at(dimension, pos);
        var map = new CityMapPanel(pos, dimension, List.of());
        map.setOverlay(CityMapPanel.Overlay.TERRITORIES, false);
        map.setTerritoryPresentation(2, false);
        map.setPlotClaimRequest(purchase -> { throw new AssertionError("guide submitted a purchase"); });
        map.receivePeers(List.of(new CityMapPeersPayload.Peer(player, "City", -1, 51, 0x46B29D, Set.of(plot), 1, true, false)));
        PylonClaimGuide.showPlots(map, plot);
        require(map.plotGrid() && map.territoryMode() == 1 && map.isOverlayEnabled(CityMapPanel.Overlay.TERRITORIES)
                && map.zoom() * CityPlot.PLOT_SIZE >= 14, "show plots makes the frontier visible");
        require(map.centerX() == plot.centerX() && map.centerZ() == plot.centerZ() && !map.hasPendingClaim(),
                "camera uses the pylon cell without opening a purchase");
        require(Set.copyOf(map.claimableFrontier()).equals(Set.of(plot.offset(-1,0), plot.offset(1,0),
                plot.offset(0,-1), plot.offset(0,1))), "the diagram matches the four starter plots");
        require(PylonClaimGuide.status(new LandMarketPayload(1, 1, 10, 0, LandPrices.DEFAULT, Set.of()))
                .equals(PylonClaimGuide.text("status", 1, 10, 0L, 0L)), "free first expansion");
        require(PylonClaimGuide.status(new LandMarketPayload(1, 10, 20, 25, LandPrices.DEFAULT, Set.of()))
                .equals(PylonClaimGuide.text("short", 10, 20, 100L, 75L)), "next price band and treasury shortfall");
        require(PylonClaimGuide.status(new LandMarketPayload(1, 100, 100, 0, LandPrices.DEFAULT, Set.of()))
                .equals(PylonClaimGuide.text("limit", 100, 100)), "full city never quotes an extra plot");
    }

    private static void checkRememberedAnchor(CityWorldMapSession session, AtlasViewContext.State camera) {
        var world = net.minecraft.resources.ResourceLocation.withDefaultNamespace("overworld");
        var other = net.minecraft.resources.ResourceLocation.withDefaultNamespace("the_nether");
        var dimensions = List.of(world, other);
        var original = new CityDirectoryPayload(UUID.randomUUID(), BlockPos.ZERO, world, 0, 0, dimensions, List.of());
        var newAnchor = new BlockPos(-80, 71, 95);
        var moved = new CityDirectoryPayload(UUID.randomUUID(), newAnchor, world, 0, 0, dimensions, List.of());
        var switched = new CityDirectoryPayload(UUID.randomUUID(), newAnchor, other, 0, 0, dimensions, List.of());
        session.begin(BlockPos.ZERO, world);
        var screen = new PolishedWorldMapScreen(session);
        screen.directoryReady(original);
        screen.restoreView(camera);
        screen.planningDimension(world);
        require(!screen.acceptsDirectory(switched) && camera.equals(screen.captureView()),
                "a late reply for another dimension leaves the warm camera alone");
        require(screen.acceptsDirectory(original) && camera.equals(screen.captureView()),
                "a confirmed warm anchor keeps the same camera and panel");
        require(screen.acceptsDirectory(moved) && newAnchor.equals(session.getPylonPos()) && screen.captureView() == null,
                "a moved player anchor releases the panel bound to the old position");
        screen.directoryReady(moved);
        require(screen.captureView() != null, "the replacement panel is available after directory completion");
        screen.planningDimension(other);
        require(screen.acceptsDirectory(switched) && other.equals(session.getDimensionId()) && screen.captureView() == null,
                "an explicit dimension switch replaces the panel even at identical coordinates");
        screen.directoryReady(switched);
        require(!screen.acceptsDirectory(moved) && other.equals(session.getDimensionId()),
                "an unsolicited dimension switch cannot replace the confirmed directory");
    }

    private static void checkWorkspaceInput(PolishedWorldMapScreen screen) throws ReflectiveOperationException {
        screen.width=330;
        screen.height=245;
        set(screen,"searchOpen",false);
        set(screen,"layersOpen",true);
        set(screen,"focusSurface","layers");
        var boundsMethod=PolishedWorldMapScreen.class.getDeclaredMethod("layersPopoverBounds");
        boundsMethod.setAccessible(true);
        var panel=(WorldMapUiLayout.Rect)boundsMethod.invoke(screen);
        var overlap=new WorldMapUiLayout.Rect(panel.x()+5,panel.y()+8,26,16);
        var buttons=PolishedWorldMapScreen.class.getDeclaredField("viewButtons");
        buttons.setAccessible(true);
        @SuppressWarnings("unchecked")
        var toolBounds=(List<WorldMapUiLayout.Rect>)buttons.get(screen);
        toolBounds.add(overlap);
        var click=PolishedWorldMapScreen.class.getDeclaredMethod("mouseClicked",double.class,double.class,int.class,boolean.class);
        click.setAccessible(true);
        double x=overlap.x()+1,y=overlap.y()+1;
        require(Boolean.TRUE.equals(click.invoke(screen,x,y,0,false)),"layers header owns a click above a tool");
        require(Boolean.TRUE.equals(click.invoke(screen,x,y,1,false)),"layers header consumes right-click too");
        require(screen.mouseDragged(x,y,0,3,2),"drag over the popover does not reach the map");

        var focusField=PolishedWorldMapScreen.class.getDeclaredField("keyboard");
        focusField.setAccessible(true);
        var focus=(AtlasFocus)focusField.get(screen);
        var label=net.minecraft.network.chat.Component.literal("Layer");
        int[] activations={0};
        focus.add("layer.1",label,label,overlap,()->activations[0]++);
        focus.move(false);
        int enter=org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER;
        require(screen.keyPressed(enter,0,0) && activations[0]==0,"Enter cannot activate a row clipped into the header");
        focus.begin();
        var body=WorldMapUiLayout.layerBody(panel);
        focus.add("layer.1",label,label,new WorldMapUiLayout.Rect(body.x()+5,body.y(),26,16),()->activations[0]++);
        require(screen.keyPressed(enter,0,0) && activations[0]==1,"Enter activates the same row once it is visible");
        checkPoliticalLayers(screen,click);
    }

    private static void checkPoliticalLayers(PolishedWorldMapScreen screen,java.lang.reflect.Method click)
            throws ReflectiveOperationException {
        var type=PolishedWorldMapScreen.class;
        var mode=type.getDeclaredField("mode");
        mode.setAccessible(true);
        var original=mode.get(screen);
        var political=java.util.Arrays.stream(mode.getType().getEnumConstants())
                .filter(value->value.toString().equals("POLITICS")).findFirst().orElseThrow();
        var controls=type.getDeclaredField("politics");
        controls.setAccessible(true);
        var politics=(PoliticalAtlas)controls.get(screen);
        var row=type.getDeclaredMethod("layerRow",int.class);
        row.setAccessible(true);
        int height=screen.height;
        screen.height=620;
        mode.set(screen,political);
        require(PoliticalAtlas.LAYER_COUNT==11,"the layers menu covers all political toggles");
        for(int i=0;i<PoliticalAtlas.LAYER_COUNT;i++){
            var label=PoliticalAtlas.layerLabel(i).getContents();
            require(label instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                    && tr.getKey().equals("gui.createcityexpansioncore.world_map.politics.ui.layer."+i),
                    "same political translation as inspector for bit "+i);
        }
        for(int i:new int[]{8,9,10}){
            var r=(WorldMapUiLayout.Rect)row.invoke(screen,i);
            int before=politics.mask();
            click.invoke(screen,(double)r.x()+5,(double)r.y()+4,0,false);
            require(politics.mask()==(before^(1<<i)) && politics.layer(1),"independent political toggle "+i);
            click.invoke(screen,(double)r.x()+5,(double)r.y()+4,0,false);
            require(politics.mask()==before,"restore layer "+i);
        }
        mode.set(screen,original);
        screen.height=height;
    }

    private static void checkChronicleRetry() throws ReflectiveOperationException {
        UUID player=UUID.randomUUID(),state=UUID.randomUUID(),war=UUID.randomUUID();
        var chapter=new WarChronicleScreen(null,player,false);
        var pending=WarChronicleScreen.class.getDeclaredField("pending");
        pending.setAccessible(true);
        var page=new Page(3,6,null,false,player,"reader",0,List.of());
        for(var first:List.of(new Request(-1,player,state,null,3),new Request(-2,player,null,war,0))){
            var retry=WarChronicleScreen.retry(first);
            require(first.token()!=retry.token() && retry.equals(new Request(retry.token(),player,first.state(),
                    first.war(),first.page())),"retry preserves edition, filter and reader");
            pending.set(chapter,retry);
            var current=new Reply(retry.token(),page);
            require(!chapter.expects(new Reply(first.token(),page)) && chapter.expects(current),
                    "late response cannot replace the retry");
            chapter.display(page);
            require(!chapter.expects(current),"duplicate response is ignored");
        }
    }

    private static void set(PolishedWorldMapScreen screen,String name,Object value) throws ReflectiveOperationException {
        var field=PolishedWorldMapScreen.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(screen,value);
    }
}
