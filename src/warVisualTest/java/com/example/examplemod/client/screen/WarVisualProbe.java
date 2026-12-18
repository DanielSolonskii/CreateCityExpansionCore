package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarView.*;
import com.example.examplemod.client.WarClient;
import java.nio.file.*;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;

/** Real client and renderer, fixed packets for reproducible states, no production server. */
@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class WarVisualProbe {
    private static final UUID A=UUID.randomUUID(), B=UUID.randomUUID(), C=UUID.randomUUID(), WAR=UUID.randomUUID();
    private static final String DEFAULT="desk,declare,offer,accept,decline,withdraw,prepare,border,attack,contested,resident,paused,peace,peace_offer,peace_accept,peace_reject,peace_withdraw,surrender,rules,rules2,rules3,rules4,wars,history,triumph,settled,alliance,treasury,map-ready,map,map-contested,map-paused,map-occupied,map-politics-peace,map-politics-far,map-politics-mid,map-politics-close,map-politics-front,map-politics-battle,map-politics-guide,map-politics-victory,map-politics-calm,hud,hud-disputed";
    private static final String[] VIEWS=Optional.ofNullable(System.getProperty("ccec.qa.war.views")).filter(s->!s.isBlank()).orElse(DEFAULT).split(",");
    private static Path directory;
    private static int stage,ticks,frames,index,scale=2;
    private static long deadline;
    private static String id;
    private static WarView view;
    private static boolean map;
    private static CityPlot center;
    private static BattleClipProbe clip;
    private static int motionStep;
    private static long nextShot;
    private static volatile String audioScene;
    private static final Queue<String> audioRows=new java.util.concurrent.ConcurrentLinkedQueue<>();

    /** Use actual channel starts, not requests. A muted client can validly produce a header-only log. */
    @SubscribeEvent public static void recordBattleAudio(PlaySoundSourceEvent event) {
        String context=audioScene;
        if (context==null) return;
        var sound=event.getSound();
        var key=sound.getLocation();
        if (!key.getNamespace().equals("createcityexpansioncore") || !key.getPath().startsWith("battle.")) return;
        audioRows.add(WarClient.now()+","+key+","+sound.getVolume()+","+sound.getPitch()+","+context);
    }

    private static WarView fixture(String id) {
        long now=System.currentTimeMillis();
        if (id.startsWith("map-politics-")) return PoliticsMapProbe.fixture(id,center,now);
        Phase phase=switch (id) {
            case "desk","declare","alliance","treasury","neutralize","mobilize","small","reparations","forced","retry","recovery" -> null;
            case "offer","accept","decline","withdraw" -> Phase.OFFER;
            case "prepare" -> Phase.PREPARE;
            case "map-ready","border" -> Phase.READY;
            case "link","map-link","quiet","quiet-file","quiet-close","map-quiet","paused","map-paused" -> Phase.PAUSED;
            case "truce","wars","history","triumph","map-occupied","settled","campaign-final","campaign-choose","campaign-review","campaign-border","campaign-land" -> Phase.FINISHED;
            default -> Phase.ATTACK;
        };
        boolean done=phase==Phase.FINISHED, live=phase!=null && !done, offer=phase==Phase.OFFER;
        boolean contested=id.contains("contested") || id.equals("resident");
        boolean defending=id.equals("defend-bill");
        boolean pause=phase==Phase.PAUSED;
        boolean peace=id.startsWith("peace") && !id.equals("peace_offer");
        boolean treaty=id.equals("map-occupied") || id.equals("settled");
        boolean quiet=id.contains("quiet");
        boolean attacking=phase==Phase.ATTACK || pause && !quiet;
        var field=quiet?new WarView.Field("quiet",0,B,now-(id.equals("quiet-close")?8:4)*86_400_000L,id.equals("quiet-close"))
                :id.endsWith("link")?new WarView.Field("link",18_000,B,now-12000,false)
                :id.equals("alone")?new WarView.Field("alone",0,B,now-60000,false)
                :id.equals("return")?new WarView.Field("return",8_000,A,now-7000,false):WarView.Field.NONE;
        var sides=List.of(new Side(A,"Медная республика",0xDC8544,15,3,true,live),
                new Side(B,"Северный союз",0x64A880,15,pause || id.equals("alone")?0:2,true,live,
                        id.equals("small")?2:12,false,id.equals("forced")?2:id.equals("retry")?1:0,0,
                        id.equals("retry")?now+63_000_000:0,done?now+601_000_000L:0,
                        id.equals("recovery") || done && !treaty?now+255_400_000L:0),
                new Side(C,"Озёрный край",0xA588C7,9,1,false,false));
        var cells=new ArrayList<Cell>();
        var occupied=new ArrayList<Cell>();
        for (int z=-2;z<=2;z++) for (int x=-3;x<=2;x++) {
            var owner=x<0?A:B;
            boolean retained=done && (!treaty || x==0 || x==1 && z==-2);
            boolean taken=owner.equals(B) && (retained || !done && phase!=Phase.PREPARE && x==0 && z<0);
            var controller=taken?A:owner;
            var kind=z==-2 && (x==0 || x==1) ? Kind.ESTATE : x<-1 || x>0 ? Kind.CITY : Kind.STATE;
            int edge=z<0 ? 1:0;
            var cell=new Cell(center.offset(x,z),owner,controller,kind,!done && (x==edge || x==edge-1));
            if (done && taken) occupied.add(cell);
            if (!done && !offer) cells.add(cell);
        }
        var wars=new ArrayList<Battle>();
        if (phase!=null) {
            var log=new ArrayList<Log>();
            if (done) log.add(new Log(now-15000,treaty?"PEACE":"TRIUMPH",A,center));
            if (peace) log.add(new Log(now-5000,"PEACE_OFFER",B,null));
            if (pause) log.add(new Log(now-10000,"PAUSE",null,center));
            if (contested) log.add(new Log(now-5000,"CONTEST",B,center));
            if (attacking) log.add(new Log(now-113000,"TARGET",A,center));
            if (!offer && phase!=Phase.PREPARE) {
                log.add(new Log(now-122000,"CAPTURE",A,center.offset(0,-1)));
                log.add(new Log(now-334000,"CAPTURE",A,center.offset(0,-2)));
                log.add(new Log(now-585000,"READY",null,null));
            }
            if (!offer) log.add(new Log(now-705000,"ACCEPT",B,null));
            log.add(new Log(now-900000,"DECLARE",A,null));
            boolean won=done && !treaty;
            int first=15+(done ? occupied.size():offer || phase==Phase.PREPARE ? 0:2);
            wars.add(new Battle(WAR,A,B,phase,13,A,attacking?center:null,attacking?113000:0,first-15,
                    offer?now+55600000:phase==Phase.PREPARE?now+92000:done?now-15000:0,0,
                    attacking && !id.equals("return")?2:0,contested?1:0,log,won?A:null,peace?(id.equals("peace_withdraw")?A:B):null,first,30-first,cells,
                    won?3000:0,won?1000:0,won?1100:0,0,null,false,false,field).withQuote(
                    defending?new WarView.Quote(1100,5500,0,17000):!done && !offer?new WarView.Quote(17000,5500,11500):null,false));
            if (done) wars.add(new Battle(UUID.randomUUID(),C,A,Phase.FINISHED,11,C,null,0,1,now-97000000,0,
                    0,0,List.of(new Log(now-97000000,"PEACE",C,null)),null,null,10,14,List.of(),0,0,0,0));
        }
        boolean peaceful=id.equals("mobilize");
        var policy=new WarView.CityPolicy(C,"Медногорск",!id.equals("resident"),peaceful,peaceful?now+86_400_000:0,live);
        return new WarView(center.dimension(),peaceful?null:defending || offer && !id.equals("withdraw")?B:A,!id.equals("resident")&&!peaceful,sides,wars,0,"view",now,occupied,
                id.equals("alliance") || id.equals("desk")?13000:0,policy);
    }
    private static void set(String name,Object value) throws Exception {
        var f=WarClient.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(null,value);
    }
    private static void mark(String message) throws Exception {
        Files.writeString(directory.resolve("war-visual.txt"),message+System.lineSeparator(),StandardOpenOption.CREATE,StandardOpenOption.APPEND);
    }
    private static void enter(int next) { stage=next; ticks=frames=0; }

    @SubscribeEvent public static void frame(RenderFrameEvent.Post event) {
        frames++;
        if (stage==5 && clip!=null) clip.frame();
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (stage<0 || System.getProperty("ccec.qa.war")==null) return;
        var mc=Minecraft.getInstance();
        try {
            if (directory==null) {
                directory=mc.gameDirectory.getCanonicalFile().toPath();
                if (!directory.equals(Path.of(System.getProperty("ccec.qa.war"))) || Files.exists(directory.resolve("saves/WarQA")))
                    throw new IllegalStateException("Expected a fresh isolated client");
                Files.createDirectories(directory.resolve("screenshots"));
                Files.writeString(directory.resolve("battle-audio.csv"),"server_ms,sound_id,volume,pitch,scale,scene\n");
                mark("Renderer "+org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER));
                deadline=Util.getMillis()+480000;
            }
            for (String line;(line=audioRows.poll())!=null;)
                Files.writeString(directory.resolve("battle-audio.csv"),line+"\n",StandardOpenOption.APPEND);
            if (Util.getMillis()>deadline) throw new IllegalStateException("Timeout "+stage+" "+id+" "+mc.screen);
            if (mc.screen instanceof DailyRewardsScreen rewards) { rewards.onClose(); return; }
            ticks++;
            switch(stage) {
                case 0 -> {
                    if (mc.screen instanceof TitleScreen title && mc.getOverlay()==null && ticks>25) {
                        mark("Local world");
                        mc.createWorldOpenFlows().createFreshLevel("WarQA",MinecraftServer.DEMO_SETTINGS,
                                WorldOptions.DEMO_OPTIONS,WorldPresets::createNormalWorldDimensions,title);
                        enter(1);
                    }
                }
                case 1 -> {
                    if (mc.player==null || mc.level==null || mc.getOverlay()!=null || ticks<30 || !mc.player.onGround()) return;
                    if (mc.screen!=null) { mc.setScreen(null); return; }
                    center=CityPlot.at(mc.level.dimension().location(),mc.player.blockPosition());
                    mark("Spawn "+center);
                    enter(2);
                }
                case 2 -> {
                    if (index==VIEWS.length) {
                        com.example.examplemod.client.WarHudFixtures.restore();
                        audioScene=null;
                        PoliticsMapProbe.restore();
                        mc.setScreen(null);
                        if (scale==3) { enter(6); return; }
                        scale++;
                        mc.options.guiScale().set(scale);
                        mc.resizeDisplay();
                        index=0;
                        enter(2); return;
                    }
                    if (ticks<3 || mc.getOverlay()!=null) return;
                    id=VIEWS[index];
                    if (id.startsWith("hud")) {
                        mc.setScreen(null);
                        if (!com.example.examplemod.client.WarHudFixtures.position()) return;
                    } else com.example.examplemod.client.WarHudFixtures.restore();
                    if (scale!=2 && id.equals("map-politics-clip")) {
                        index++;
                        return;
                    }
                    map=id.startsWith("map");
                    // Keep the previous scene's motion preferences until the very last render.
                    PoliticsMapProbe.restore();
                    view=fixture(id);
                    set("dimension",view.dimension()); set("data",view);
                    set("changing",false); set("refresh",Long.MAX_VALUE); set("timeout",0L);
                    set("received",Util.getMillis());
                    audioScene=scale+","+id;
                    com.example.examplemod.client.WarHud.clear();
                    if(id.startsWith("campaign-")) {
                        CampaignScreens.open(id,view,center);
                        enter(4);
                        return;
                    }
                    if (id.startsWith("hud")) {
                        mc.setScreen(null);
                        com.example.examplemod.client.map.MinimapClient.settings().enabled=id.startsWith("hud-map-");
                        com.example.examplemod.client.WarHudFixtures.preview(id.replace("hud-map-","hud-"));
                        enter(4);
                        return;
                    }
                    if (map) WarMapProbe.open(id,view); else WarDeskProbe.open(id.equals("contested-clip")?"contested":id,view);
                    enter(3);
                }
                case 3 -> {
                    if (ticks<(map?15:8) || frames<4 || mc.getOverlay()!=null) return;
                    if (map) {
                        if (!WarMapProbe.ready(id,view)) {
                            if (ticks>220) throw new AssertionError("Atlas not ready: "+id);
                            return;
                        }
                    } else WarDeskProbe.ready(id.equals("contested-clip")?"contested":id,view);
                    if (id.equals("map-politics-victory")) {
                        // Finish a real front update after loading the terrain, keeping the clock continuous.
                        view=PoliticsMapProbe.captured(view,WarClient.now());
                        set("received",Util.getMillis());
                        set("data",view);
                    }
                    enter(4);
                }
                case 4 -> {
                    if (mc.getOverlay()!=null) return;
                    if(id.startsWith("campaign-") && !(mc.screen instanceof WarCampaignScreen))
                        throw new AssertionError("Campaign screen lost "+id);
                    if (id.equals("map-politics-calm") && ticks<70) return;
                    if (id.equals("map-politics-victory")) {
                        if (WarClient.now()-view.updated()<600 || frames<3) return;
                        if (view.mine().target()!=null || !view.mine().log().getFirst().kind().equals("CAPTURE"))
                            throw new AssertionError("Capture did not complete");
                    } else if (ticks<(id.startsWith("hud-map-")?65:map?14:6) || frames<6) return;
                    if (id.equals("map-politics-battle")) {
                        long phase=Math.floorMod(WarClient.now(),3000L);
                        if (phase<55 || phase>325) return;
                    }
                    if (scale==2 && id.equals("contested-clip") && motionStep<48) {
                        if (Util.getMillis()<nextShot) return;
                        var folder=directory.resolve("motion");
                        if (motionStep==0) Files.createDirectories(folder);
                        try (var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                            pixels.writeToFile(folder.resolve("frame-"+motionStep+".png"));
                        }
                        motionStep++;
                        nextShot=Util.getMillis()+55;
                        return;
                    }
                    if (id.equals("map-politics-clip")) {
                        long phase=Math.floorMod(WarClient.now(),3000L);
                        if (phase>150 && phase<2850) return;
                        clip=new BattleClipProbe(directory,view);
                        enter(5);
                        return;
                    }
                    if (mc.screen==null && !id.startsWith("hud")) throw new AssertionError("Closed screen "+id);
                    String image=scale+"-"+id;
                    try (var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                        pixels.writeToFile(directory.resolve("screenshots/"+image+".png"));
                    }
                    mark(image+" "+(mc.screen==null ? "HUD" : mc.screen.getClass().getSimpleName()+" "+mc.screen.width+"x"+mc.screen.height));
                    index++;
                    enter(2);
                }
                case 5 -> {
                    var update=clip.advance();
                    if (update!=view) {
                        view=update;
                        set("received",Util.getMillis());
                        set("data",view);
                    }
                    if (!clip.finished()) return;
                    mark("Clip "+clip.count()+" frames in clip/times.csv");
                    clip.close();
                    clip=null;
                    index++;
                    enter(2);
                }
                case 6 -> {
                    if (ticks>35) { mark("PASS"); stage=-1; mc.stop(); }
                }
            }
        } catch (Throwable problem) {
            if (clip!=null) { clip.close(); clip=null; }
            try { PoliticsMapProbe.restore(); } catch (Exception e) { problem.addSuppressed(e); }
            try { mark("FAIL "+stage+" "+id+" "+problem); } catch(Exception ignored) {}
            problem.printStackTrace();
            stage=-1;
            mc.stop();
        }
    }
}
