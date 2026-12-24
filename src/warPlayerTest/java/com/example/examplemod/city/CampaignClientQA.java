package com.example.examplemod.city;

import com.example.examplemod.alliance.*;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.WarClient;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.screen.*;
import com.example.examplemod.network.WarNetwork;
import java.nio.file.*;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/** Separate opt-in source set. Creates a fresh, disposable integrated server under build/checks. */
@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class CampaignClientQA {
    private static final ResourceLocation DIM=Level.OVERWORLD.location();
    private static final CityPlot NETHER=new CityPlot(Level.NETHER.location(),87,-23);
    private static Path root;
    private static int stage, ticks, frames;
    private static long deadline, order;
    private static WarView observed;
    private static CityPlot center;
    private static UUID resident;
    private static volatile Throwable failure;
    private static volatile boolean ready;
    private static ServerPlayer original;
    private static UUID eastOwner;

    private static synchronized void note(String s) {
        try { Files.writeString(root.resolve("campaign.txt"),s+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND); }
        catch (Exception ex) {throw new RuntimeException(ex);}
    }

    private static void snap(Minecraft mc,String id) throws Exception {
        try (var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
           pixels.writeToFile(root.resolve("screenshots/player-"+id+".png"));
        }
        note(id+" "+(mc.screen==null?"HUD":mc.screen.getClass().getSimpleName()));
    }

    private static void check(boolean pass,String what) {
        if (!pass) throw new AssertionError(what);
    }

    private static void enter(int next) {
        stage=next;
        ticks=frames=0;
        deadline=Util.getMillis()+90_000;
    }

    private static void execute(Minecraft mc,java.util.function.Consumer<MinecraftServer> operation) {
        var server=Objects.requireNonNull(mc.getSingleplayerServer());
        check(server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().equals(root.resolve("saves/WarQA")),
                "Only the isolated WarQA world is supported");
        ready=false;
        server.execute(()->{
            try { operation.accept(server); }
            catch(Throwable ex) { failure=ex; }
            finally { ready=true; }
        });
    }

    private static void political(CityManager manager,AllianceBook politics,City city, UUID id, AllianceBook.Action action,UUID other) {
        var all=AllianceService.directory(manager);
        var intent=new AllianceBook.Command(UUID.randomUUID(),action,id,other,id==null?0:politics.get(id).revision,
            action==AllianceBook.Action.CREATE?city.getName():"Charter","",0xDEB967,0);
        note(action+" "+politics.apply(intent,city.getOwner(),all.get(city.getId()),all,"Mayor",System.currentTimeMillis()-420000));
    }
    private static UUID build(CityManager m,AllianceBook p,City one,City two) {
        political(m,p,one,null,AllianceBook.Action.CREATE,null);
        var s=p.city(one.getId());
        political(m,p,one,s.id,AllianceBook.Action.INVITE,two.getId());
        political(m,p,two,s.id,AllianceBook.Action.ACCEPT,null);
        political(m,p,one,s.id,AllianceBook.Action.FOUND,one.getId());
        political(m,p,two,s.id,AllianceBook.Action.YES,s.proposals.keySet().iterator().next());
        if (!s.founded) throw new AssertionError("state not founded");
        return s.id;
    }
    private static City city(CityManager m,String name,CityPlot pos) {
        return m.createCity(name, UUID.randomUUID(), DIM, new BlockPos(pos.centerX(),75,pos.centerZ()));
    }

    private static void setup(MinecraftServer server) {
        var m=CityManager.get(server.overworld());
        var p=AllianceSavedData.get(server).book;
        m.attachPolitics(p);
        var a=city(m,"Ладога",center.offset(-1,0));
        var b=city(m,"Речной",center);
        a.addMember(resident);
        eastOwner=b.getOwner();
        var west=build(m,p,a,city(m,"Яр",center.offset(-8,0)));
        var east=build(m,p,b,city(m,"Лесной",center.offset(7,0)));
        var w=WarService.book(server);
        // Flat exposed approach across the boundary avoids selecting a random cave or tree as the fixture.
        var player=Objects.requireNonNull(server.getPlayerList().getPlayer(resident));
        var level=server.overworld();
        var feet=new BlockPos(center.minX()+3,140,center.centerZ());
        for(int x=-5;x<=10;x++) for(int z=-5;z<=5;z++) {
            var floor=new BlockPos(center.minX()+x,139,center.centerZ()+z);
            level.setBlockAndUpdate(floor,Blocks.STONE_BRICKS.defaultBlockState());
        }
        player.teleportTo(feet.getX()+.5,feet.getY(),feet.getZ()+.5);
        player.resetLastActionTime();
        long now=System.currentTimeMillis()-234000;
        var crowd=w.new Presence(List.of(new WarBook.Position(resident,center,feet,level,true,false,false),
                new WarBook.Position(eastOwner,center.offset(7,0))));
        check(west.equals(w.country(resident)),"resident outside state");
        check(w.action(WarView.Action.DECLARE,a.getOwner(),DIM,null,0,east,crowd,now).equals("ok"),"declare");
        var war=w.view(a.getOwner(),DIM,crowd,now,"view").mine();
        check(w.action(WarView.Action.ACCEPT,eastOwner,DIM,war.id(),war.revision(),west,crowd,now).equals("ok"),"accept");
        for(int i=120;i<=233;i++) w.tick(crowd,now+i*1000);
        var state=w.view(resident,DIM,crowd,now+233000,"view");
        note("server setup "+state.mine().phase()+" held="+state.mine().heldMillis()+" target="+state.mine().target());
        check(state.mine().phase()==WarView.Phase.ATTACK && center.equals(state.mine().target()),"expected active local target");
    }

    private static void clickMap(Minecraft mc) {
        check(mc.screen instanceof WarScreen,"war desk expected");
        var layout=AllianceLayout.calculate(mc.screen.width,mc.screen.height);
        // The common button in the header is shared by observers, residents and commanders.
        mc.screen.mouseClicked(layout.x()+layout.scale()*438,layout.y()+layout.scale()*28,0);
        check(mc.screen instanceof PolishedWorldMapScreen,"front click did not open the atlas");
    }

    private static java.lang.reflect.Field field(Class<?> type,String key) throws Exception {
        var f=type.getDeclaredField(key); f.setAccessible(true);return f;
    }

    private static boolean mapReady(Minecraft mc,CityPlot target) throws Exception {
        if (!(mc.screen instanceof PolishedWorldMapScreen atlas)) return false;
        if (CityPublicDirectory.loading() || CityPublicDirectory.worldId(target.dimension())==null) return false;
        CityMapPanel map=(CityMapPanel)field(atlas.getClass(),"map").get(atlas);
        if (map==null || !map.dimensionId().equals(target.dimension()) ||
                !field(atlas.getClass(),"mode").get(atlas).toString().equals("POLITICS")) return false;
        if (Math.abs(map.centerX()-target.centerX())>2 || Math.abs(map.centerZ()-target.centerZ())>2) {
            if (ticks==90) note("camera at "+map.centerX()+" / "+map.centerZ()+" expected "+target);
            return false;
        }
        check(WarClient.view()!=null && target.equals(WarClient.view().mine().target()),"wrong objective");
        note("camera "+map.dimensionId()+" X "+map.centerX()+" Z "+map.centerZ());
        return true;
    }

    private static WarView fixture(ResourceLocation dimension,boolean neutral) {
        var b=observed.mine();
        var visible=dimension.equals(NETHER.dimension())?
                List.of(new WarView.Cell(NETHER,b.b(),b.b(),WarView.Kind.STATE,true),
                        new WarView.Cell(NETHER.offset(-1,0),b.a(),b.a(),WarView.Kind.STATE,true)):b.cells();
        var fake=new WarView.Battle(b.id(),b.a(),b.b(),neutral?WarView.Phase.READY:WarView.Phase.ATTACK,b.revision(),
            b.turn(),neutral?null:NETHER,neutral?0:113000,b.score(),0,0,neutral?0:1,0,b.log(),null,null,
            b.controlledA(),b.controlledB(),visible,0,0,0,0);
        var sides=observed.sides().stream().map(s->new WarView.Side(s.id(),s.name(),s.color(),s.plots(),1,s.neighbor(),true)).toList();
        return new WarView(dimension,neutral?null:observed.own(),false,sides,List.of(fake),
                observed.landRevision(),"view",System.currentTimeMillis());
    }

    private static void testDesk(Minecraft mc,boolean neutral) throws Exception {
        mc.setScreen(null);
        WarClient.accept(new WarNetwork.State(0,true,fixture(DIM,neutral)));
        field(WarClient.class,"refresh").setLong(null,Long.MAX_VALUE);
        note("fixture "+(neutral?"observer":"target "+NETHER));
    }

    /** Only the remote combat snapshot is replaced. Directory, map, terrain and camera remain real. */
    private static void remoteSnapshot() throws Exception {
        field(WarClient.class,"dimension").set(null,NETHER.dimension());
        long token=field(WarClient.class,"token").getLong(null);
        WarClient.accept(new WarNetwork.State(token,false,fixture(NETHER.dimension(),false)));
        field(WarClient.class,"refresh").setLong(null,Long.MAX_VALUE);
    }

    private static void death(MinecraftServer server) {
        original=Objects.requireNonNull(server.getPlayerList().getPlayer(resident));
        check(WarService.book(server).isWartime(resident),"war must still be active");
        check(!server.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY),"vanilla keepInventory must be off");
        original.getInventory().setItem(0,new ItemStack(Items.DIAMOND_SWORD));
        original.getInventory().setItem(14,new ItemStack(Items.COPPER_INGOT,19));
        original.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Items.IRON_CHESTPLATE));
        original.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.SHIELD));
        original.inventoryMenu.broadcastChanges();
        original.kill();
        check(!original.isAlive(),"test player did not die");
        check(original.serverLevel().getEntitiesOfClass(ItemEntity.class,original.getBoundingBox().inflate(9),
                entity->entity.getItem().is(Items.DIAMOND_SWORD) || entity.getItem().is(Items.IRON_CHESTPLATE)
                        || entity.getItem().is(Items.COPPER_INGOT) || entity.getItem().is(Items.SHIELD)).isEmpty(),
                "player gear dropped on the ground");
        note("death during war; vanilla keepInventory=false; no duplicated drops");
    }

    private static void verify(MinecraftServer server) {
        var player=Objects.requireNonNull(server.getPlayerList().getPlayer(resident));
        check(player!=original && player.isAlive(),"missing respawn");
        check(player.getInventory().getItem(0).is(Items.DIAMOND_SWORD),"hotbar lost");
        var copper=player.getInventory().getItem(14);
        check(copper.is(Items.COPPER_INGOT) && copper.getCount()==19,"stack lost or duplicated");
        check(player.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE),"armor lost");
        check(player.getOffhandItem().is(Items.SHIELD),"offhand lost");
        check(!server.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY),"global gamerule changed");
        note("respawn verified: hotbar, 19 copper, armor, offhand");
    }

    private static void finishReport(MinecraftServer server) {
        var book=WarService.book(server);
        var online=WarService.presence(server,book);
        long now=System.currentTimeMillis();
        var war=book.view(eastOwner,DIM,online,now,"view").mine();
        check(war!=null && war.id().equals(observed.mine().id()),"campaign changed during respawn");
        var reply=book.action(WarView.Action.SURRENDER,eastOwner,DIM,war.id(),war.revision(),null,online,now);
        check(reply.equals("ok"),"surrender failed "+reply);
        WarService.announce(server,book,online,now);
    }

    @SubscribeEvent public static void frame(RenderFrameEvent.Post event) { frames++; }

    @SubscribeEvent public static void playerTest(ClientTickEvent.Post event) {
        if (stage<0 || System.getProperty("ccec.qa.war.player")==null) return;
        var mc=Minecraft.getInstance();
        try {
            if (root==null) {
                root=mc.gameDirectory.getCanonicalFile().toPath();
                check(root.equals(Path.of(System.getProperty("ccec.qa.war.player"))) &&
                        !Files.exists(root.resolve("saves/WarQA")),"Expected a fresh isolated client");
                Files.createDirectories(root.resolve("screenshots"));
                enter(0);
            }
            if (failure!=null) throw failure;
            if (Util.getMillis()>deadline) throw new AssertionError("Timeout stage "+stage+" "+mc.screen);
            if (mc.screen instanceof DailyRewardsScreen rewards) { rewards.onClose(); return; }
            ticks++;
            if (mc.getOverlay()!=null || frames<3 || ticks<8) return;
            switch(stage) {
                case 0 -> {
                    if (!(mc.screen instanceof TitleScreen title) || ticks<25) return;
                    note("Local integrated server, isolated WarQA");
                    mc.createWorldOpenFlows().createFreshLevel("WarQA",MinecraftServer.DEMO_SETTINGS,
                            WorldOptions.DEMO_OPTIONS,WorldPresets::createNormalWorldDimensions,title);
                    enter(1); deadline+=150_000;
                }
                case 1 -> {
                    if (mc.player==null || mc.level==null || ticks<30 || !mc.player.onGround()) return;
                    if (mc.screen!=null) { mc.setScreen(null); return; }
                    resident=mc.player.getUUID();
                    center=CityPlot.at(DIM,mc.player.blockPosition());
                    mc.player.connection.sendCommand("war");
                    enter(2);
                }
                case 2 -> {
                    if (!(mc.screen instanceof WarScreen) || ticks<22) return;
                    snap(mc,"01-first-command");
                    mc.setScreen(null);
                    execute(mc,CampaignClientQA::setup);
                    enter(3);
                }
                case 3 -> {
                    if (!ready || ticks<46) return;
                    snap(mc,"02-pause-hud");
                    mc.player.connection.sendCommand("war");
                    enter(4);
                }
                case 4 -> {
                    if (!(mc.screen instanceof WarScreen) || ticks<24) return;
                    observed=WarClient.view();
                    var b=observed.mine();
                    check(!observed.commander() && b!=null && b.phase()==WarView.Phase.PAUSED &&
                            center.equals(b.target()),"not the paused resident war: "+b);
                    note("real /war phase="+b.phase()+" held="+b.heldMillis()+" target="+b.target());
                    snap(mc,"03-resident");
                    var layout=AllianceLayout.calculate(mc.screen.width,mc.screen.height);
                    var btn=layout.footer();
                    mc.screen.mouseClicked(layout.x()+layout.scale()*(btn.x()+btn.width()/4.0),
                            layout.y()+layout.scale()*(btn.y()+11),0);
                    check(mc.screen instanceof WarCampaignScreen,"campaign footer button");
                    enter(40);
                }
                case 40 -> {
                    if (ticks<22) return;
                    var screen=(WarCampaignScreen)mc.screen;
                    var type=WarCampaignScreen.class;
                    if (field(type,"awaiting").getBoolean(screen)) return;
                    var page=(WarCampaign.Page)field(type,"report").get(screen);
                    var borders=(WarSettlement.View)field(type,"borders").get(screen);
                    check(page!=null && borders!=null && !borders.cells().isEmpty(),
                            "no campaign data, response="+field(type,"result").get(screen));
                    check(borders.cells().stream().anyMatch(cell->center.equals(cell.plot())),
                            "active point missing from campaign");
                    note("real campaign response: pages="+page.pages()+" cells="+borders.cells().size());
                    snap(mc,"03a-campaign");
                    var select=type.getDeclaredMethod("select",int.class);
                    select.setAccessible(true);
                    select.invoke(screen,3);
                    enter(41);
                }
                case 41 -> {
                    if (ticks<16) return;
                    snap(mc,"03b-terms");
                    mc.screen.onClose();
                    enter(42);
                }
                case 42 -> {
                    if (ticks<18) return;
                    clickMap(mc);
                    enter(5);
                }
                case 5 -> {
                    if (ticks<44 || !mapReady(mc,center)) return;
                    snap(mc,"04-show-cell");
                    testDesk(mc,true);
                    enter(6);
                }
                case 6 -> {
                    if (ticks<16) return;
                    snap(mc,"05-neutral");
                    testDesk(mc,false);
                    enter(7);
                }
                case 7 -> {
                    if (ticks<16) return;
                    snap(mc,"06-remote");
                    clickMap(mc);
                    remoteSnapshot();
                    enter(8);
                }
                case 8 -> {
                    if (ticks<44 || !mapReady(mc,NETHER)) return;
                    snap(mc,"07-remote-map");
                    // Restore authoritative transport for this check, including the negative permission path.
                    var b=observed.mine();
                    order=WarClient.send(WarView.Action.PEACE_OFFER,b.id(),b.revision(),null);
                    check(order>0,"order did not leave client");
                    enter(9);
                }
                case 9 -> {
                    var reply=WarClient.result(order);
                    if (reply==null) return;
                    check(reply.equals("permission") && WarClient.view().dimension().equals(NETHER.dimension()),
                            "invalid remote response "+reply);
                    note("real cross-dimension order acknowledged with permission denial in Nether atlas");
                    mc.setScreen(null);
                    execute(mc,CampaignClientQA::death);
                    enter(10);
                }
                case 10 -> {
                    if (!ready || ticks<24) return;
                    if (mc.player.isDeadOrDying()) mc.player.respawn();
                    enter(11);
                }
                case 11 -> {
                    if (mc.player==null || mc.player.isDeadOrDying() || ticks<34) return;
                    if (mc.screen!=null) mc.setScreen(null);
                    execute(mc,CampaignClientQA::verify);
                    enter(12);
                }
                case 12 -> {
                    if (!ready || ticks<14) return;
                    mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                    enter(13);
                }
                case 13 -> {
                    if (ticks<14) return;
                    snap(mc,"08-respawn");
                    mc.setScreen(null);
                    execute(mc,CampaignClientQA::finishReport);
                    enter(14);
                }
                case 14 -> {
                    if(!ready || ticks<32 || frames<5)return;
                    check(mc.screen==null,"the public bulletin took keyboard focus");
                    snap(mc,"09-public-result");
                    mc.player.connection.sendCommand("war report "+observed.mine().id());
                    enter(15);
                }
                case 15 -> {
                    if(!(mc.screen instanceof WarCampaignScreen screen)
                            || field(WarCampaignScreen.class,"awaiting").getBoolean(screen))return;
                    var target=WarCampaignScreen.class;
                    var battle=(WarView.Battle)field(target,"battle").get(screen);
                    check(battle!=null && battle.id().equals(observed.mine().id()) && battle.phase()==WarView.Phase.FINISHED
                            && field(target,"finale").get(screen)!=null && field(target,"tab").getInt(screen)==0,
                            "report did not open the signed campaign outcome");
                    enter(16);
                }
                case 16 -> {
                    if(ticks<20 || frames<5)return;
                    snap(mc,"10-war-report");
                    note("real public notification, /war report command, on-demand campaign and resident victory");
                    int w=Math.min(815,mc.screen.width-12),h=Math.min(476,mc.screen.height-12);
                    check(mc.screen.mouseClicked((mc.screen.width-w)/2+w-140,(mc.screen.height-h)/2+17,0)
                            && mc.screen instanceof WarChronicleScreen,"report link to chronicle");
                    enter(17);
                }
                case 17 -> {
                    if(!(mc.screen instanceof WarChronicleScreen screen)
                            || field(WarChronicleScreen.class,"awaiting").getBoolean(screen) || ticks<18 || frames<4)return;
                    var edition=(WarChronicle.Page)field(WarChronicleScreen.class,"page").get(screen);
                    check(edition!=null && edition.issue()!=null && edition.report() && edition.issue().war().equals(observed.mine().id())
                            && edition.issue().end()>0 && edition.player().equals(mc.player.getUUID()),"wrong public edition");
                    snap(mc,"11-gazette");
                    int w=Math.min(screen.width-26,750),h=Math.min(screen.height-26,402);
                    check(screen.mouseClicked((screen.width-w)/2+w-50,(screen.height-h)/2+9,0)
                            && field(WarChronicleScreen.class,"shelf").getBoolean(screen),"award tab");
                    enter(18);
                }
                case 18 -> {
                    if(ticks<15 || frames<4)return;
                    snap(mc,"12-medals");
                    mc.screen.onClose();
                    check(mc.screen instanceof WarCampaignScreen,"chronicle back navigation");
                    note("PASS campaign report -> gazette via server -> player medal case -> report");
                    note("PASS");
                    stage=-1;
                    mc.stop();
                }
            }
        } catch(Throwable ex) {
            if (root!=null) note("FAIL "+stage+" "+ex);
            ex.printStackTrace();stage=-1;mc.stop();
        }
    }
}
