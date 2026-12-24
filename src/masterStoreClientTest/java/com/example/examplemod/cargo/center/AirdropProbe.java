package com.example.examplemod.cargo.center;

import com.example.examplemod.client.screen.DailyRewardsScreen;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.nio.file.*;
import java.util.UUID;

/** Exercise the real spawn, movement packets, culling and landing in an isolated integrated world. */
@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class AirdropProbe {
    private static final UUID NORMAL = UUID.randomUUID(), LATE = UUID.randomUUID();
    private static final int Y = 160;
    private static Path root;
    private static int stage, ticks;
    private static long deadline;
    private static final Flight normal = new Flight(), late = new Flight();

    private static final class Flight {
        double high, last = Double.NaN;
        int moves;
        boolean landed, visible;
        void sample(AirdropCrate crate) {
            double h = crate.getY()-Y;
            if (crate.flying()) {
                if (h>65 && crate.shouldRenderAtSqrDistance(h*h+64)) visible=true;
                high=Math.max(high,h);
                if (h<last-.01) moves++;
            } else if (Math.abs(h)<.01) landed=true;
            last=h;
        }
        boolean passed() { return landed && moves>50 && visible; }
        public String toString() { return "height="+high+" moves="+moves+" visible="+visible+" landed="+landed; }
    }

    private static void prepare(ServerPlayer player) {
        var level = player.serverLevel();
        var base = new BlockPos(player.getBlockX(),Y,player.getBlockZ());
        for (int x=-4;x<=4;x++) for (int z=-1;z<=10;z++)
            level.setBlockAndUpdate(base.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        player.connection.teleport(base.getX()+.5,Y,base.getZ()+.5,0,-78);
        var b = MasterCityTradeService.book(level.getServer());
        for (UUID id : new UUID[]{NORMAL,LATE}) {
            var order = new CompoundTag();
            order.putUUID("Id",id);
            order.putUUID("Buyer",player.getUUID());
            order.putBoolean("Air",true);
            order.putString("Dimension",level.dimension().location().toString());
            order.putLong("Origin",base.offset(id.equals(NORMAL) ? -3 : 3,0,8).asLong());
            order.putLong("Created",System.currentTimeMillis()-(id.equals(NORMAL) ? 49_500 : 80_000));
            var cargo = new ListTag();
            cargo.add(Items.STONE.getDefaultInstance().save(level.registryAccess()));
            order.put("Cargo",cargo);
            b.store.add(order);
        }
        b.changed();
    }

    private static void note(String msg) throws Exception {
        Files.writeString(root.resolve("store.txt"),msg+System.lineSeparator(),StandardOpenOption.CREATE,StandardOpenOption.APPEND);
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (stage<0 || System.getProperty("ccec.qa.store")==null) return;
        var mc = Minecraft.getInstance();
        try {
            if (root==null) {
                root=mc.gameDirectory.getCanonicalFile().toPath();
                if (!root.equals(Path.of(System.getProperty("ccec.qa.store"))) || Files.exists(root.resolve("saves/AirdropQA")))
                    throw new AssertionError("New test directory required");
                Files.createDirectories(root.resolve("screenshots"));
                deadline=Util.getMillis()+300_000;
            }
            if (Util.getMillis()>deadline) throw new AssertionError("Timeout "+stage+" "+normal+" "+late);
            if (mc.getOverlay()!=null) return;
            if (mc.screen instanceof DailyRewardsScreen rewards) { rewards.onClose(); return; }
            if (stage==0 && mc.screen instanceof TitleScreen title) {
                stage++;
                mc.createWorldOpenFlows().createFreshLevel("AirdropQA",MinecraftServer.DEMO_SETTINGS,
                        WorldOptions.DEMO_OPTIONS,WorldPresets::createNormalWorldDimensions,title);
                return;
            }
            if (mc.player==null || mc.level==null || mc.getSingleplayerServer()==null) return;
            if (stage==1) {
                if (!mc.player.onGround() || ++ticks<40) return;
                mc.setScreen(null);
                var server=mc.getSingleplayerServer();
                var buyer=mc.player.getUUID();
                server.execute(() -> prepare(server.getPlayerList().getPlayer(buyer)));
                stage++;
                return;
            }
            for (var entity : mc.level.entitiesForRendering()) if (entity instanceof AirdropCrate crate) {
                if (NORMAL.equals(crate.getUUID())) normal.sample(crate);
                if (LATE.equals(crate.getUUID())) late.sample(crate);
            }
            if (Double.isNaN(normal.last)) return;
            mc.player.setYRot(0);
            mc.player.setXRot((float)-Math.toDegrees(Math.atan2(normal.last,8)));
            if (stage==2 && normal.last<55 || stage==3 && normal.last<16 || stage==4 && normal.landed && late.landed) {
                try (var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    pixels.writeToFile(root.resolve("screenshots/flight-"+stage+".png"));
                }
                note("stage "+stage+" normal "+normal+" late "+late);
                if (++stage==5) {
                    note(normal.passed() && late.passed() ? "PASS" : "FAIL");
                    stage=-1;
                    mc.stop();
                }
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            try { note("FAIL "+failure); } catch (Exception ignored) {}
            stage=-1;
            mc.stop();
        }
    }
}
