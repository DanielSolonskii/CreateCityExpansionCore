package com.example.examplemod.outpost;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Isolated integrated-server smoke test. Never included in the shipped mod. */
@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class OutpostClientProbe {
    private static final String DIR=System.getProperty("ccec.qa.outposts");
    private static volatile int mode;
    private static volatile Throwable failure;
    private static volatile OutpostCapture view;
    private static OutpostCapture cameraView, lastFrame;
    private static Path directory;
    private static int ticks,ready;
    private static ArmorStand camera;
    private static final List<CompletableFuture<Void>> writes=new ArrayList<>();
    private static final ExecutorService pool=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(4),Thread.ofPlatform().daemon().name("outpost-png-",0).factory(),
            new ThreadPoolExecutor.CallerRunsPolicy());
    private static int age=-155;
    private static boolean mine;
    private static OutpostSite site;
    private static OutpostBattle fight;
    private static int hits;

    private static synchronized void report(String text) throws IOException {
        Files.writeString(directory.resolve("outposts.txt"),text+System.lineSeparator(),
                StandardOpenOption.CREATE,StandardOpenOption.APPEND);
    }

    @SubscribeEvent public static void clientTick(ClientTickEvent.Post event) {
        if (DIR==null || mode<0) return;
        var mc=Minecraft.getInstance();
        try {
            if (directory==null) {
                directory=mc.gameDirectory.getCanonicalFile().toPath();
                if (!directory.equals(Path.of(DIR)) || Files.exists(directory.resolve("saves/OutpostQA")))
                    throw new AssertionError("Expected new dedicated client directory");
                Files.createDirectories(directory.resolve("screenshots"));
                report("Renderer started");
            }
            if (failure!=null) throw new AssertionError("Recording",failure);
            if (++ticks>7200) throw new AssertionError("Timeout "+mode+" "+mc.screen);
            if (mode==0 && mc.screen instanceof TitleScreen title && mc.getOverlay()==null && ticks>25) {
                report("Creating local world");
                mode=1;
                mc.createWorldOpenFlows().createFreshLevel("OutpostQA",
                        new LevelSettings("OutpostQA",GameType.CREATIVE,false,Difficulty.NORMAL,true,
                                new GameRules(),MinecraftServer.DEMO_SETTINGS.getDataConfiguration()),
                        WorldOptions.DEMO_OPTIONS, WorldPresets::createNormalWorldDimensions,title);
            } else if (mode==1 && mc.player!=null && mc.level!=null && mc.getOverlay()==null && ++ready>100) {
                mc.setScreen(null);
                mc.options.hideGui=true;
                mc.options.fov().set(62);
                report("Entered local world");
                mode=2;
            } else if (mode==2 && mc.level!=null && mc.player!=null) {
                if (mc.screen!=null) mc.setScreen(null);
                var shot=view;
                if (shot==null) { cameraView=null; return; }
                com.example.examplemod.client.OnboardingClient.later();
                float heading=shot.mine && shot.age>0 && shot.age<=106 ? 90 : 180;
                if (!shot.mine && shot.age>0) {
                    var delta=shot.feet.subtract(mc.player.position());
                    heading=(float)Math.toDegrees(CommandantMotion.bearing(delta));
                }
                mc.player.setYRot(heading);
                mc.player.setYHeadRot(heading);
                mc.player.setXRot(shot.age>=(shot.mine?133:276) ? -35 : 0);
                if (camera==null) camera=new ArmorStand(mc.level,0,0,0);
                shot.position(mc,camera);
                if (mc.getCameraEntity()!=camera) mc.setCameraEntity(camera);
                cameraView=shot;
            } else if (mode==3 && writes.stream().allMatch(CompletableFuture::isDone)) {
                for (var write:writes) write.join();
                if (writes.size()<100) throw new AssertionError("Insufficient frames "+writes.size());
                report("Frames "+writes.size());
                report("PASS");
                mode=-1;
                pool.shutdown();
                mc.stop();
            }
        } catch (Throwable ex) {
            mode=-1;
            ex.printStackTrace();
            try { report("FAIL "+ex+" "+ex.getCause()); } catch (Exception ignored) {}
            pool.shutdown();
            mc.stop();
        }
    }

    @SubscribeEvent public static void hideHand(net.neoforged.neoforge.client.event.RenderHandEvent event) {
        if (mode==2 && cameraView!=null) event.setCanceled(true);
    }

    @SubscribeEvent public static void render(RenderFrameEvent.Post event) {
        var shot=cameraView;
        if (mode!=2 || shot==null || shot==lastFrame || shot.age < -95) return;
        try {
            var mc=Minecraft.getInstance();
            if (mc.screen!=null || mc.getOverlay()!=null || mc.getCameraEntity()!=camera) return;
            lastFrame=shot;
            var file=directory.resolve("screenshots").resolve(String.format(Locale.ROOT,"%s-%04d.png",
                    shot.mine?"mine":"fort",shot.age+100));
            var image=Screenshot.takeScreenshot(mc.getMainRenderTarget());
            writes.add(CompletableFuture.runAsync(()->{
                try (image) { image.writeToFile(file); }
                catch (IOException e) { throw new UncheckedIOException(e); }
            },pool));
        } catch (Throwable ex) { failure=ex; }
    }

    @SubscribeEvent public static void serverTick(ServerTickEvent.Pre event) {
        if (mode!=2 || failure!=null) return;
        var server=event.getServer();
        try {
            if (server.isDedicatedServer() || !"OutpostQA".equals(server.getWorldData().getLevelName())
                    || server.getPlayerCount()!=1) throw new AssertionError("Expected single local QA player");
            var p=server.getPlayerList().getPlayers().getFirst();
            var world=server.overworld();
            var ctx=new OutpostCampaign(world);
            world.setDayTime(3200);
            if (age==-155) {
                var plot=OutpostData.plot(p.blockPosition().offset(mine?100:0,0,0));
                int x=plot.centerX(),z=plot.centerZ();
                p.setGameMode(GameType.CREATIVE);
                p.getAbilities().flying=true;
                p.onUpdateAbilities();
                p.teleportTo(x+.5,145,z+.5);
                world.setWeatherParameters(12000,0,false,false);
                report("Preparing "+plot+" OP="+p.hasPermissions(2));
            }
            if (age==-120) {
                var plot=OutpostData.plot(p.blockPosition());
                int x=plot.centerX(),z=plot.centerZ(),top=62;
                for (int i=-21;i<=21;i++) for (int j=-21;j<=21;j++)
                    top=Math.max(top,world.getHeight(Heightmap.Types.WORLD_SURFACE,x+i,z+j));
                p.teleportTo(x+.5,top+1,z+.5);
                report(OutpostInstallation.run(p,ctx.data,mine,false,false));
                String result=OutpostInstallation.run(p,ctx.data,mine,false,true);
                report(result);
                site=ctx.data.sites.get(plot);
                if (site==null) throw new AssertionError(result);
                OutpostDirector.refresh(ctx,site);
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.NETHERITE_SWORD));
                hits=0;
            }
            if (age==1) {
                OutpostCommands.use(p,"test",5);
                fight=ctx.data.battles.get(site);
                if (fight==null || fight.tier!=5 || !fight.practice) throw new AssertionError("Missing practice");
                report(site.title()+" V, Sable="+fight.physics.usingSable());
                relocate(p,mine?-7:4,1,mine?9:5);
            }
            if (mine) {
                if (age==15) click(p,2);
                if (age==53) relocate(p,-7,1,0);
                if (age==106) click(p,0);
            } else {
                if (age==32) relocate(p,6,1,1);
                if (age==61) relocate(p,1,1,8);
                if (age==110) relocate(p,4,1,6);
                if (age==164 || age==205) relocate(p,-9,2,0);
                if (age==244) relocate(p,-5,1,-1);
            }
            int start=mine?137:280;
            if (age==start-4) {
                var target=world.getEntitiesOfClass(OutpostTarget.class,site.bounds()).getFirst();
                report("Exposed "+target.position());
                var axis=mine ? new Vec3(0,0,1) : CommandantMotion.forward(fight.knight.yaw);
                var spot=target.position().add(axis.scale(2.55));
                p.teleportTo(spot.x,site.origin.getY()+1,spot.z);
                // Keep the clip to one vulnerable phase. The regular attack still has to land.
                p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST,160,9,false,false,false));
            }
            if (age>=start && (age-start)%8==0 && ctx.data.battles.containsKey(site)) {
                if (ModList.get().isLoaded("sable") && !fight.physics.usingSable())
                    throw new AssertionError("Lost Sable while fighting");
                var targets=world.getEntitiesOfClass(OutpostTarget.class,site.bounds());
                if (targets.size()!=1) throw new AssertionError(site.title()+" missing exposed target at "+age);
                var target=targets.getFirst();
                if (!p.canInteractWithEntity(target,0)) throw new AssertionError("Melee target out of reach");
                var before=fight.lastHit.get(p.getUUID());
                p.swing(InteractionHand.MAIN_HAND,true);
                p.attack(target);
                if (Objects.equals(before,fight.lastHit.get(p.getUUID()))) throw new AssertionError("Rejected sword hit");
                hits++;
            }
            if (age>=start+138) {
                p.removeEffect(MobEffects.DAMAGE_BOOST);
                if (hits<15 || ctx.data.battles.containsKey(site) || site.occupied()
                        || !world.getEntitiesOfClass(OutpostTarget.class,site.bounds()).isEmpty())
                    throw new AssertionError(site.title()+" failed to finish after "+hits+" sword hits");
                report(site.title()+" finished with "+hits+" successful hits");
                view=null;
                if (mine) {
                    relocate(p,0,1,9);
                    mode=3;
                }
                else { mine=true; age=-155; site=null; }
                return;
            }
            if (site!=null) {
                var knight=mine || age<1 ? null : fight.knight;
                view=new OutpostCapture(site.origin,mine,age,knight==null ? Vec3.ZERO : knight.feet,
                        knight==null ? 0 : knight.yaw);
            }
            age++;
        } catch (Throwable problem) { failure=problem; }
    }
    private static void relocate(ServerPlayer p,double dx,double dy,double dz) {
        var origin=Vec3.atBottomCenterOf(site.origin);
        p.teleportTo(origin.x+dx,origin.y+dy,origin.z+dz);
    }
    private static void click(ServerPlayer p,int control) throws IOException {
        var pos=site.post(control);
        var hand=InteractionHand.MAIN_HAND;
        p.swing(hand,true);
        report("Post "+control+" at "+age+" result "+p.gameMode.useItemOn(p,p.serverLevel(),
                p.getItemInHand(hand),hand,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false)));
    }

    private record OutpostCapture(BlockPos origin,boolean mine,int age,Vec3 feet,double facing) {
        void position(Minecraft mc,ArmorStand camera) {
            mc.options.hideGui=age<6;
            if (age < -40) {
                double a=(age+95)*.005+(mine?-.63:.32);
                aim(camera,Math.sin(a)*39,32,Math.cos(a)*39,0,4,0);
            } else if (age < 5) {
                if (mine) aim(camera,-1.5+.065*(age+40),9,7.8,0,8.5,-3);
                else aim(camera,5-.108*(age+40),5.4,6,0,5.55,-6);
            } else if (mine) {
                if (age < 96) aim(camera,-1.3+age*.035,10,12,1.4,6.6,-2);
                else if (age < 144) aim(camera,1,6.2,9,-1,6,-3);
                else aim(camera,2.4-(age-144)*.038,4,7.8,-1,3.8,-3);
            } else {
                var foot=feet.subtract(Vec3.atBottomCenterOf(origin));
                if (age < 48) aim(camera,8,6,6,foot.x,5.7,foot.z);
                else if (age < 98) aim(camera,-3+.08*(age-48),10,13,0,4,-1);
                else if (age < 180) aim(camera,-6+.043*(age-98),9.2,14,foot.x*.65,4.7,foot.z*.65);
                else if (age < 268) aim(camera,-2+.036*(age-180),8.5,-8,-5,4,foot.z*.67);
                else {
                    var eye=foot.add(CommandantMotion.forward(facing+.43-(age-268)*.006).scale(12.5));
                    aim(camera,eye.x,4.8,eye.z,foot.x,4.75,foot.z);
                }
            }
        }
        void aim(ArmorStand camera,double x,double y,double z,double tx,double ty,double tz) {
            var eye=Vec3.atBottomCenterOf(origin).add(x,y,z);
            float yaw=(float)Math.toDegrees(Math.atan2(x-tx,tz-z));
            float pitch=(float)Math.toDegrees(Math.atan2(y-ty,Math.hypot(tx-x,tz-z)));
            camera.moveTo(eye.x,eye.y-camera.getEyeHeight(),eye.z,yaw,pitch);
            camera.setYHeadRot(yaw);
            camera.setOldPosAndRot();
        }
    }
}
