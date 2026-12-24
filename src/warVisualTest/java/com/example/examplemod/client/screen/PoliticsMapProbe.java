package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityIdentity;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityPublicProfile;
import com.example.examplemod.city.EstatePublicProfile;
import com.example.examplemod.city.StateLand;
import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarDominance;
import com.example.examplemod.city.WarView.*;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.CityWorldMapSession;
import com.example.examplemod.client.WarClient;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.map.EstateMapLayer;
import com.example.examplemod.client.map.MinimapClient;
import com.example.examplemod.client.map.StateLandLayer;
import com.example.examplemod.network.CityMapPeersPayload.Peer;
import com.example.examplemod.network.StateLandSnapshotPayload;
import com.example.examplemod.network.StateLandSnapshotPayload.CityArea;
import com.example.examplemod.network.StateLandSnapshotPayload.Entry;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** Identical geography in every scene. Only client snapshots are substituted in the isolated QA world. */
final class PoliticsMapProbe {
    private static final UUID COPPER=new UUID(1,1), NORTH=new UUID(1,2), LAKE=new UUID(1,3);
    private static PoliticsMapProbe scene;
    private final CityPlot center;
    private final Map<CityPlot,UUID> owners=new LinkedHashMap<>();
    private final Map<CityPlot,Kind> claims=new HashMap<>();
    private final Map<UUID,CityPublicProfile> cities=new LinkedHashMap<>();
    private final List<CityArea> areas=new ArrayList<>();
    private final List<Entry> states=new ArrayList<>();
    private final List<Peer> peers=new ArrayList<>();
    private long positionAt;
    private long lastRender;
    private int rendered;
    private boolean applied;
    private boolean checkingOverview;
    private CityMapPanel activeMap;
    private Boolean priorMotion;
    private Object guidePanel;

    private static boolean battleScene(String id) {
        return switch (id) {
            case "map-politics-battle","map-politics-guide","map-politics-victory",
                    "map-politics-calm","map-politics-clip" -> true;
            default -> false;
        };
    }

    private PoliticsMapProbe(CityPlot center) {
        this.center=center;
        // Two irregular neighbours and a third state along the lake. Reserve claims before drawing markers.
        for (int z=-10;z<=7;z++) {
            int seam=z<-5?-2:z<2?0:z<5?2:1;
            int west=-16+Math.abs(z)/2+(z<-6?3:0);
            int east=15-Math.abs(z-1)/2-(z<-5?2:0);
            for (int x=west;x<=east;x++) owners.put(center.offset(x,z),x<seam?COPPER:NORTH);
        }
        for (int z=8;z<=18;z++) {
            int edge=13-Math.abs(z-11)/2;
            for (int x=-edge;x<=edge;x++) owners.put(center.offset(x,z),LAKE);
        }
        city(COPPER,"Медногорск",0xd05d39,-3,0,"Западный причал",-2,3);
        city(NORTH,"Северная Гавань",0x328790,3,1,"Лесная слобода",0,-2);
        city(COPPER,"Каменка",0xecad58,-9,-5,"Дальний карьер",-6,-3);
        city(NORTH,"Реченск",0x7bc46d,9,-4,"Мельничный двор",7,4);
        city(LAKE,"Озёрск",0xa973ca,1,11,"Соляные копи",-5,10);
        state(COPPER,"Медная республика",0xda8b42);
        state(NORTH,"Северный союз",0x58ab88);
        state(LAKE,"Озёрный край",0x9b81d3);
    }

    private static BlockPos marker(CityPlot plot) { return new BlockPos(plot.centerX(),76,plot.centerZ()); }

    private void city(UUID state,String name,int rgb,int x,int z,String holding,int ex,int ez) {
        int n=cities.size()+1;
        UUID id=new UUID(2,n);
        var p=center.offset(x,z);
        var e=center.offset(ex,ez);
        var land=List.of(p,p.offset(-1,0),p.offset(1,0),p.offset(-1,-1),p.offset(0,-1),
                p.offset(1,-1),p.offset(0,1),p.offset(1,1));
        var remote=Set.of(e,e.offset(1,0),e.offset(1,-1));
        for (var plot:land) claim(state,plot,Kind.CITY);
        for (var plot:remote) claim(state,plot,Kind.ESTATE);
        var estate=new EstatePublicProfile(new UUID(3,n),id,holding,center.dimension(),marker(e),2,remote);
        var profile=new CityPublicProfile(id,name,center.dimension(),marker(p),rgb,n<3?4:2,land.size(),n==1,
                false,1,new CityIdentity("",CityIdentity.template(n)),List.of(estate));
        cities.put(id,profile);
        areas.add(new CityArea(id,state,land));
        peers.add(new Peer(id,name,p.centerX(),p.centerZ(),rgb,Set.copyOf(land),profile.residents(),n==1,false));
    }

    private void claim(UUID state,CityPlot plot,Kind kind) {
        if (!state.equals(owners.get(plot)) || claims.put(plot,kind)!=null)
            throw new AssertionError("Invalid territory in politics fixture: "+plot);
    }

    private void state(UUID id,String name,int rgb) {
        var markers=owners.keySet().stream().filter(p->id.equals(owners.get(p)) && !claims.containsKey(p)).toList();
        states.add(new Entry(id,name,rgb,markers.size(),markers));
    }

    static WarView fixture(String id,CityPlot center,long now) {
        scene=new PoliticsMapProbe(center);
        boolean peace=id.equals("map-politics-peace");
        var sides=scene.states.stream().map(s->new Side(s.id(),s.name(),s.color(),s.total(),s.id().equals(LAKE)?1:3,
                !s.id().equals(COPPER),!peace && !s.id().equals(LAKE))).toList();
        var battles=peace?List.<Battle>of():List.of(scene.battle(id,now));
        return new WarView(center.dimension(),COPPER,true,sides,battles,1,"view",now);
    }

    private Battle battle(String id,long now) {
        var control=new LinkedHashMap<>(owners);
        control.values().removeIf(LAKE::equals);
        control.put(center.offset(0,-1),COPPER);
        control.put(center.offset(0,-2),COPPER);
        boolean captured=id.equals("captured");
        if (captured) control.put(center,COPPER);
        var cells=new ArrayList<Cell>();
        int held=0;
        for (var pair:control.entrySet()) {
            CityPlot p=pair.getKey();
            UUID ruler=pair.getValue();
            if (ruler.equals(COPPER)) held++;
            boolean border=p.neighbours().stream().anyMatch(adj->control.containsKey(adj) && !ruler.equals(control.get(adj)));
            cells.add(new Cell(p,owners.get(p),ruler,claims.getOrDefault(p,Kind.STATE),border));
        }
        boolean ready=id.equals("map-politics-mid") || captured;
        boolean contested=id.equals("map-politics-front") || battleScene(id);
        var log=new ArrayList<Log>();
        if (captured) log.add(new Log(now,"CAPTURE",COPPER,center));
        if (id.equals("map-politics-mid")) log.add(new Log(now,"RESET",COPPER,center));
        if (id.equals("map-politics-close") || id.equals("resumed")) log.add(new Log(now,"CLEAR",COPPER,center));
        if (battleScene(id)) log.add(new Log(id.equals("map-politics-battle")?now:now-3000,"CONTEST",NORTH,center));
        long heldTime=ready?0:id.equals("map-politics-clip") || id.equals("resumed")?179000:113000;
        if (!ready) log.add(new Log(now-heldTime-5000,"TARGET",COPPER,center));
        log.add(new Log(now-230000,"CAPTURE",COPPER,center.offset(0,-1)));
        int losses=(int)cells.stream().filter(c->!c.owner().equals(c.controller())).count();
        int points=cells.stream().filter(c->!c.owner().equals(c.controller())).mapToInt(c->WarDominance.points(c.kind(),false)).sum();
        var balance=new WarDominance(
                new WarDominance.Side(COPPER,held-losses,center.offset(-3,0),
                        Set.of(center.offset(-3,0),center.offset(-9,-5)),0,0,0,false),
                new WarDominance.Side(NORTH,cells.size()-held+losses,center.offset(3,1),
                        Set.of(center.offset(3,1),center.offset(9,-4)),losses,points,0,false),null,0);
        return new Battle(new UUID(4,1),COPPER,NORTH,ready?Phase.READY:Phase.ATTACK,captured?6:5,COPPER,
                ready?null:center,heldTime,captured?3:2,0,0,ready?0:2,contested?1:0,
                log,null,null,held,cells.size()-held,cells,0,0,0,0,null,false,false,WarView.Field.NONE,balance);
    }

    static WarView captured(WarView view,long now) {
        return new WarView(view.dimension(),view.own(),view.commander(),view.sides(),
                List.of(scene.battle("captured",now)),view.landRevision(),"view",now);
    }

    static WarView resumed(WarView view,long now) {
        return new WarView(view.dimension(),view.own(),view.commander(),view.sides(),
                List.of(scene.battle("resumed",now)),view.landRevision(),"view",now);
    }

    private static void toggleGuide(Object panel) throws Exception {
        var toggle=panel.getClass().getDeclaredMethod("toggleGuide");
        toggle.setAccessible(true);
        toggle.invoke(panel);
    }

    static void restore() throws Exception {
        if (scene==null) return;
        if (scene.priorMotion!=null) {
            MinimapClient.settings().reducedMotion=scene.priorMotion;
            if (scene.activeMap!=null) scene.activeMap.setMotion(true,scene.priorMotion);
            scene.priorMotion=null;
        }
        if (scene.guidePanel!=null) {
            if ((boolean)read(scene.guidePanel,"guide")) toggleGuide(scene.guidePanel);
            scene.guidePanel=null;
        }
    }

    private static Object read(Object owner,String key) throws Exception {
        var field=owner.getClass().getDeclaredField(key);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void directory(String key,Object value) throws Exception {
        var field=CityPublicDirectory.class.getDeclaredField(key);
        field.setAccessible(true);
        field.set(null,value);
    }

    private void install(CityMapPanel map,StateLandLayer borders,WarView view) throws Exception {
        // Keep the actual terrain, directory ID and map binding. Replace the public city data only.
        var local=Collections.unmodifiableMap(cities);
        var profiles=List.copyOf(cities.values());
        directory("profiles",local);
        directory("estateOwners",local);
        directory("estateCities",profiles);
        directory("nextRequest",Util.getMillis()+30000);
        map.receivePublicCities(profiles);
        map.receivePeers(peers);
        var snapshot=new StateLandSnapshotPayload(view.dimension(),view.landRevision(),view.own(),
                view.own()!=null && view.battles().isEmpty(),
                StateLand.LIMIT,states,"view",areas);
        var receive=StateLandLayer.class.getDeclaredMethod("received",StateLandSnapshotPayload.class);
        receive.setAccessible(true);
        receive.invoke(borders,snapshot);
        if (CityPublicDirectory.profiles(view.dimension()).size()!=cities.size()
                || CityPublicDirectory.estateCities(view.dimension()).size()!=cities.size()
                || map.planningTerritories().size()!=cities.size())
            throw new AssertionError("Incomplete political directory");
    }

    static void open(String id,WarView view) throws Exception {
        var mc=Minecraft.getInstance();
        // Keep paired screenshots comparable when the desktop maximises a new QA window.
        int width=Integer.getInteger("ccec.qa.atlas.width",0);
        int height=Integer.getInteger("ccec.qa.atlas.height",0);
        if(width>0 && height>0 && (mc.getWindow().getWidth()!=width || mc.getWindow().getHeight()!=height)) {
            long window=mc.getWindow().getWindow();
            if(org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(window,org.lwjgl.glfw.GLFW.GLFW_MAXIMIZED)!=0)
                org.lwjgl.glfw.GLFW.glfwRestoreWindow(window);
            org.lwjgl.glfw.GLFW.glfwSetWindowSize(window,width,height);
        }
        if (battleScene(id)) {
            scene.priorMotion=MinimapClient.settings().reducedMotion;
            MinimapClient.settings().reducedMotion=id.equals("map-politics-calm");
        }
        if (id.equals("map-politics-front")) {
            PolishedWorldMapScreen.showWarFront(null);
        } else {
            if (!(mc.screen instanceof PolishedWorldMapScreen)) {
                CityPublicDirectory.open(view.dimension());
                mc.setScreen(new PolishedWorldMapScreen(CityWorldMapSession.INSTANCE));
            }
            var atlas=(PolishedWorldMapScreen)mc.screen;
            atlas.closeAtlasTool();
            if(read(atlas,"quick")!=null || (boolean)read(atlas,"searchOpen") || (boolean)read(atlas,"canvasOnly")
                    || (boolean)read(atlas,"layersOpen") || (boolean)read(atlas,"problemCenterOpen") || (boolean)read(atlas,"guideOpen"))
                atlas.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE,0,0);
            ((PoliticalAtlas)read(atlas,"politics")).clear();
            var mode=((Enum<?>)read(atlas,"mode")).getDeclaringClass();
            var politics=Arrays.stream(mode.getEnumConstants()).filter(m->((Enum<?>)m).name().equals("POLITICS"))
                    .findFirst().orElseThrow();
            var apply=PolishedWorldMapScreen.class.getDeclaredMethod("applyMode",mode);
            apply.setAccessible(true);
            apply.invoke(atlas,politics);
            if (scene.priorMotion!=null && read(atlas,"map") instanceof CityMapPanel panel)
                panel.setMotion(true,MinimapClient.settings().reducedMotion);
        }
        WarMapProbe.pointer(mc,2,2);
    }

    static boolean ready(String id,WarView view) throws Exception {
        var mc=Minecraft.getInstance();
        if (!(mc.screen instanceof PolishedWorldMapScreen atlas)) throw new AssertionError("Lost atlas for "+id);
        if (CityPublicDirectory.worldId(view.dimension())==null || CityPublicDirectory.loading()) return false;
        if (scene.checkingOverview) {
            if ((long)read(atlas,"controlFrame")==scene.lastRender) return false;
            AtlasAcceptance.checkOverview(id,atlas,(CityMapPanel)read(atlas,"map"));
            return true;
        }
        if (!((Enum<?>)read(atlas,"mode")).name().equals("POLITICS") || atlas.activeAtlasTool()!=null)
            throw new AssertionError("Expected world atlas politics tab for "+id);
        var map=(CityMapPanel)read(atlas,"map");
        if (map==null || map.viewportRight()<=map.viewportLeft()) return false;
        var estates=(EstateMapLayer)read(read(atlas,"estateAtlas"),"layer");
        var borders=estates.borders();
        var front=borders.front();
        if (WarClient.view()!=view) throw new AssertionError("War fixture replaced");
        if (front.view()!=view) return false;
        if (!scene.applied) {
            scene.install(map,borders,view);
            scene.activeMap=map;
            if (scene.priorMotion!=null) map.setMotion(true,MinimapClient.settings().reducedMotion);
            var p=scene.center;
            double zoom=switch (id) {
                case "map-politics-far" -> .095;
                case "map-politics-mid" -> .26;
                case "map-politics-front" -> 1.15;
                default -> .60;
            };
            if (battleScene(id)) map.restoreView(p.centerX(),p.centerZ(),1.70);
            else map.restoreView(p.minX(),p.centerZ()+(id.equals("map-politics-far")?180:0),zoom);
            if (id.startsWith("map-politics-archive")) {
                var archive=(HistoricAtlas)read(read(atlas,"politics"),"archive");
                var donor=new ArrayList<CityPlot>();
                var recipient=new ArrayList<CityPlot>();
                scene.owners.forEach((site,owner)->{
                    if(!owner.equals(LAKE) && !scene.claims.containsKey(site))
                        (owner.equals(NORTH)?donor:recipient).add(site);
                });
                var moved=List.of(p,p.offset(0,1),p.offset(0,-1));
                var event=new com.example.examplemod.city.WarSettlement.Change(new UUID(42,1),p,NORTH,COPPER,
                        view.updated()-86400000L,true,"Северный союз","Медная республика",false,true);
                var frame=new com.example.examplemod.city.WarHeritage.Frame(1,5,event,moved,donor,recipient,1);
                archive.show(map.dimensionId(),frame);
                archive.after=!id.endsWith("-before");
            }
            scene.positionAt=Util.getMillis();
            scene.lastRender=(long)read(atlas,"controlFrame");
            scene.applied=true;
            return false;
        }
        // restoreView changes the camera immediately. Projection and hit boxes follow on render,
        // which need not have run between catch-up ticks during world creation.
        long frame=(long)read(atlas,"controlFrame");
        if(frame!=scene.lastRender){scene.rendered++;scene.lastRender=frame;}
        if (scene.rendered<2 || Util.getMillis()-scene.positionAt<350) return false;
        if (id.equals("map-politics-peace")!=(front.mine()==null)) throw new AssertionError("Wrong war for "+id);
        if (battleScene(id)) {
            if (id.equals("map-politics-battle") || id.equals("map-politics-clip")) {
                long phase=Math.floorMod(WarClient.now(),3000L);
                if (phase<2280 || phase>2440) return false;
            }
            var battle=front.mine();
            if (battle.heldMillis()!=(id.equals("map-politics-clip")?179000:113000)
                    || battle.defenders()==0 || !scene.center.equals(battle.target()))
                throw new AssertionError("Missing disputed cell for "+id);
            if (map.reducedMotion()!=id.equals("map-politics-calm"))
                throw new AssertionError("Wrong motion setting for "+id);
            if (id.equals("map-politics-guide")) {
                var panel=read(atlas,"politics");
                if (!(boolean)read(panel,"guide")) toggleGuide(panel);
                scene.guidePanel=panel;
                if (!(boolean)read(panel,"guide")) throw new AssertionError("Guide did not open");
            }
        }
        if(id.startsWith("map-politics-qa-")) {
            if (id.startsWith("map-politics-qa-overview-")) {
                AtlasAcceptance.inspect("cities",atlas,map,scene.center);
                scene.checkingOverview=true;
                scene.lastRender=(long)read(atlas,"controlFrame");
                return false;
            }
            AtlasAcceptance.inspect(id.substring("map-politics-qa-".length()),atlas,map,scene.center);
            return true;
        }
        CityPlot hover=switch (id) {
            case "map-politics-peace" -> scene.center.offset(-4,0);
            case "map-politics-mid" -> scene.center.offset(-6,0);
            case "map-politics-close" -> scene.center.offset(0,-2);
            default -> null;
        };
        if (hover!=null) {
            int x=map.worldToScreenX(hover.centerX()),y=map.worldToScreenY(hover.centerZ());
            if (!StateLandLayer.plot(map,x,y).equals(hover)) throw new AssertionError("Pointer outside "+hover);
            if (id.equals("map-politics-peace")) {
                var politics=read(atlas,"politics");
                boolean pressed=atlas.mouseClicked(x,y,0);
                boolean released=atlas.mouseReleased(x,y,0);
                if(!pressed || !released || !hover.equals(read(politics,"pinned")))
                    throw new AssertionError("Political plot not pinned at "+x+","+y+" viewport "+read(atlas,"workspace")
                            +" pressed="+pressed+" released="+released+" expected="+hover+" actual="+read(politics,"pinned"));
                if (!atlas.mouseClicked(x,y,1) || read(politics,"pinned")!=null || map.hasPendingClaim())
                    throw new AssertionError("Political inspection tried to modify a plot");
                var workspace=(WorldMapUiLayout.Workspace)read(atlas,"workspace");
                var r=workspace.inspector();
                for (int i=0;i<3;i++) {
                    if (!atlas.mouseClicked(r.x()+6+(r.width()-17)*(2*i+1)/8,r.y()+36,0))
                        throw new AssertionError("Missed political scale "+i);
                    double zoom=map.zoom();
                    if (i==0 && zoom>.15 || i==1 && (zoom<=.15 || zoom>=.45) || i==2 && zoom<.45)
                        throw new AssertionError("Wrong political zoom "+zoom);
                }
                boolean enabled=MinimapClient.settings().battleSounds;
                for (int n=0;n<2;n++) {
                    if (!atlas.mouseClicked(r.right()-18,r.bottom()-15,0)
                            || MinimapClient.settings().battleSounds!=(n==0?!enabled:enabled))
                        throw new AssertionError("Battle audio toggle did not respond");
                }
                var archive=(HistoricAtlas)read(politics,"archive");
                if (!atlas.mouseClicked(r.x()+6+(r.width()-17)*7/8,r.y()+36,0) || !archive.open()
                        || archive.filtered() || !archive.waiting())
                    throw new AssertionError("Overview did not request the public history");
                if (!((PoliticalAtlas)politics).dismissGuide() || archive.open() || archive.waiting())
                    throw new AssertionError("Archive did not return to live politics");
                map.restoreView(scene.center.minX(),scene.center.centerZ(),.60);
            }
            WarMapProbe.pointer(mc,x,y);
        }
        return true;
    }
}
