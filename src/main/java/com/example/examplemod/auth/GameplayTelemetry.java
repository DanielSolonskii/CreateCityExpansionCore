package com.example.examplemod.auth;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.cargo.center.CargoCommerceBook;
import com.example.examplemod.cargo.center.CargoShipmentRegistry;
import com.example.examplemod.cargo.center.OwnerRef;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.economy.EconomyManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

import static com.example.examplemod.auth.TelemetryWindow.Action;
import static com.example.examplemod.auth.TelemetryWindow.Interest;
import static com.example.examplemod.auth.TelemetryWindow.Interest.*;

/** Server-owned samples. Only derived counters and registry identifiers reach the bridge. */
@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
public final class GameplayTelemetry {
    private final Map<UUID, Track> players = new HashMap<>();
    private final ServerHealth health = new ServerHealth();
    // Keep the five-minute world capture separate from one-minute performance samples.
    private long sampled = System.nanoTime(), nextWorld = sampled + TimeUnit.SECONDS.toNanos(75);
    private record PendingWealth(Instant observed, EconomyManager.TelemetryTotals totals) {}
    private final AtomicReference<PendingWealth> wealth = new AtomicReference<>();
    private int cityOffset;

    @SubscribeEvent
    public static void generatedChunk(ChunkEvent.Load event) {
        // Full chunk promotion runs on the server thread. Never inspect a potentially incomplete chunk.
        if (!event.isNewChunk() || !(event.getLevel() instanceof ServerLevel level)) return;
        var observer = ServerTelemetryBridge.gameplay(level.getServer());
        if (observer != null) observer.health.chunkGenerated();
    }

    private static final class Track {
        final long start;
        final TelemetryWindow window;
        float walked;
        long lastAction;
        Track(ServerPlayer player, UUID session, long start) {
            UUID id = player.getUUID();
            this.start = start;
            walked = player.walkDist;
            lastAction = player.getLastActionTime();
            window = new TelemetryWindow(session, (type, subject, detail) -> ServerTelemetryBridge.emit(type, id, subject, detail));
        }
        long second(long now) { return TimeUnit.NANOSECONDS.toSeconds(now - start); }

        void sample(ServerPlayer p, CityManager cities, long now) {
            var dimension = p.level().dimension();
            var pos = p.blockPosition();
            var city = cities == null ? null : cities.getCityAt(dimension.location(), pos);
            boolean walking = !p.isPassenger() && p.walkDist > walked;
            window.sample(second(now), p.isAlive() && !p.isSpectator(), p.getLastActionTime() != lastAction,
                walking, p.isPassenger(), coarseRegion(p, pos),
                city == null ? null : city.getId());
            walked = p.walkDist;
            lastAction = p.getLastActionTime();
        }
    }

    private static String coarseRegion(Entity player, BlockPos pos) {
        var dimension = player.level().dimension();
        String world = dimension == Level.OVERWORLD ? "overworld" : dimension == Level.NETHER ? "nether"
            : dimension == Level.END ? "end" : "other";
        return TelemetryWindow.region(world, pos.getX(), pos.getZ());
    }

    void join(ServerPlayer player, UUID session, long started) {
        try { players.put(player.getUUID(), new Track(player, session, started)); }
        catch (RuntimeException ignored) { /* Optional observations must not prevent login. */ }
    }

    void finish(UUID id, ServerPlayer player, long now) {
        Track track = players.remove(id);
        if (track == null) return;
        try {
            if (player != null) track.sample(player, null, now);
            else track.window.sample(track.second(now), false, false, false, false, null, null);
            track.window.flush();
        } catch (RuntimeException ignored) { /* Closing the session takes priority. */ }
    }

    void tick(MinecraftServer server, long now, long work) {
        try { health.tick(server, now, work); }
        catch (RuntimeException | LinkageError unavailable) { /* Optional JVM counters. */ }
        if (now - sampled < TimeUnit.SECONDS.toNanos(5)) return;
        sampled = now;
        boolean snapshot = now - nextWorld >= 0;
        if (snapshot) nextWorld = now + TimeUnit.MINUTES.toNanos(5);
        if (players.isEmpty() && !snapshot) return;
        CityManager cities = null;
        try { cities = CityManager.get(server.overworld()); }
        catch (RuntimeException unavailable) { /* No city attribution for this sample. */ }
        for (var player : server.getPlayerList().getPlayers()) {
            Track track = players.get(player.getUUID());
            if (track == null) continue;
            try { track.sample(player, cities, now); }
            catch (RuntimeException unavailable) { /* A missing player sample must not block other players. */ }
        }
        if (snapshot && cities != null) try { snapshot(server, cities); }
        catch (RuntimeException unavailable) { /* Do not replace unavailable data with zeros. */ }
    }

    private void snapshot(MinecraftServer server, CityManager cities) {
        var selected = cities.telemetryCities(cityOffset);
        cityOffset = cityOffset + selected.size() >= cities.cityCount() ? 0 : cityOffset + selected.size();
        for (var city : selected) {
            ServerTelemetryBridge.emit("CITY_STATE", ServerHealth.SYSTEM, city.getId(),
                TelemetryWindow.fields(city.getLevel(), city.getPrimaryMembers().size(), city.getClaimedPlotCount(),
                    city.getProjects().size()));
        }
        var economy = EconomyManager.get(server.overworld());
        economy.telemetryTotals().ifPresent(total -> {
            if (total.walletTotal() >= 0 && total.treasuryTotal() >= 0 && total.companyTotal() >= 0) {
                ServerTelemetryBridge.emit("ECONOMY_TOTALS", ServerHealth.SYSTEM, null,
                    total.walletTotal() + ":" + total.treasuryTotal() + ":" + total.companyTotal());
                if (total.wallets() >= 20)
                    wealth.set(new PendingWealth(Instant.now().truncatedTo(ChronoUnit.MILLIS), total));
            }
            int[] counts = {total.wallets(), total.treasuries(), total.companies(), economy.cargo().activeOfferCount(),
                economy.cargo().pendingCheckCount(), cities.cityCount(), cities.claimedPlotCount()};
            if (Arrays.stream(counts).allMatch(n -> n >= 0 && n <= 99999999))
                ServerTelemetryBridge.emit("MARKET_STATE", ServerHealth.SYSTEM, null, TelemetryWindow.fields(counts));
        });
    }

    /** Worker thread only. No world objects are touched and only the four aggregates enter the outbox. */
    void background(TelemetryBuffer<ServerTelemetryBridge.Event> events) {
        health.refreshCpu();
        var pending = wealth.getAndSet(null);
        if (pending == null) return;
        pending.totals().distribution().get().ifPresent(stats -> {
            String type = "WEALTH_DISTRIBUTION";
            String detail = stats.count() + ":" + stats.median() + ":" + stats.mean() + ":" + stats.topDecileBps();
            events.offer(new ServerTelemetryBridge.Event(UUID.randomUUID(), ServerHealth.SYSTEM, type, null, detail,
                pending.observed(), 0), ServerTelemetryBridge.reserve(type));
        });
    }

    // Only player-originated milestones. Asynchronous orders are never evidence of current activity.
    void signal(UUID id, String type) {
        Interest interest = switch (type) {
            case "FRIEND_ACCEPTED" -> SOCIAL;
            case "CITY_CREATED", "CITY_JOIN", "CITY_PLOT_CLAIMED", "CITY_PLOT_RELEASED", "CITY_COLOR_CHANGED", "PROJECT_ACTION" -> CITY;
            case "RAILWAY_ACTION" -> RAIL;
            case "ECONOMY_ACTION" -> TRADE;
            default -> null;
        };
        if (interest == null) return;
        Track track = players.get(id);
        if (track != null) track.window.signal(interest, track.second(System.nanoTime()));
    }

    /** Called only after final settlement. Item names, NBT, routes and counterpart IDs stay private. */
    public static void settled(MinecraftServer server, CargoCommerceBook.Order order, CargoShipmentRegistry.Shipment shipment) {
        try {
            if (order.goods() <= 0 || order.quantity() <= 0 || ServerTelemetryBridge.gameplay(server) == null) return;
            String id = BuiltInRegistries.ITEM.getKey(shipment.type().getItem()).toString();
            String deal = TelemetryWindow.trade(order.quantity(), order.goods(), id);
            ServerTelemetryBridge.emit("TRADE", account(order.payer()), order.id(), "BUY:" + deal);
            ServerTelemetryBridge.emit("TRADE", account(order.seller()), order.id(), "SELL:" + deal);
        } catch (RuntimeException ignored) { /* This never participates in settlement. */ }
    }

    private static UUID account(OwnerRef owner) {
        return owner.kind() == OwnerRef.Kind.PLAYER ? owner.id() : ServerHealth.SYSTEM;
    }

    private static Track track(Object entity) {
        if (!(entity instanceof ServerPlayer player) || player instanceof FakePlayer || player.isSpectator()) return null;
        var observer = ServerTelemetryBridge.gameplay(player.getServer());
        return observer == null ? null : observer.players.get(player.getUUID());
    }

    static Interest category(String namespace, String key, Action action) {
        if (key.contains("rail") || key.contains("track") || key.contains("train") || key.contains("station")) return RAIL;
        if (key.contains("cargo") || key.contains("package") || key.contains("warehouse") || key.contains("belt")
            || key.contains("funnel") || key.contains("hopper") || key.contains("depot") || key.contains("logistic")) return LOGISTICS;
        if (key.contains("pylon") || key.contains("city") || key.contains("project_board")) return CITY;
        if (key.contains("market") || key.contains("bank") || key.contains("trade") || key.contains("shop")) return TRADE;
        if (key.contains("book") || key.contains("lectern") || key.contains("quest") || key.contains("guide")) return LEARNING;
        if (key.contains("water_wheel") || key.contains("windmill") || key.contains("engine")
            || key.contains("generator") || key.contains("turbine") || key.contains("motor")) return ENERGY;
        if (key.contains("press") || key.contains("mill") || key.contains("mixer") || key.contains("crusher")
            || key.contains("crushing") || key.contains("furnace") || key.contains("saw") || key.contains("basin")) return PRODUCTION;
        if (key.contains("wheat") || key.contains("crop") || key.contains("seeds") || key.contains("carrot")
            || key.contains("potato") || key.contains("farm") || key.contains("harvest") || key.contains("sapling")) return FARMING;
        if (key.contains("lamp") || key.contains("lantern") || key.contains("carpet") || key.contains("flower")
            || key.contains("banner") || key.contains("painting") || key.contains("decoration")) return DECOR;
        if (action == Action.BREAK && (key.endsWith("_ore") || key.endsWith("_log") || key.endsWith("_stem")
            || key.equals("stone") || key.equals("deepslate") || key.equals("ancient_debris"))) return MINING;
        if (key.contains("gear") || key.contains("shaft") || key.contains("cogwheel") || key.contains("machine")
            || key.contains("piston") || key.contains("pump") || key.contains("drill") || key.contains("bearing")
            || key.contains("deployer") || key.contains("wrench") || key.contains("clutch")) return ENGINEERING;
        if (action == Action.PLACE || action == Action.BREAK) return BUILDING;
        return namespace.equals("create") ? ENGINEERING : OTHER;
    }

    private static void record(Track track, Action action, ResourceLocation id) {
        try {
            Interest interest = id == null ? OTHER : category(id.getNamespace(), id.getPath(), action);
            track.window.action(action, interest, id == null ? null : id.toString(), track.second(System.nanoTime()));
        } catch (RuntimeException unavailable) { /* Observations cannot block normal game actions. */ }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void broken(BlockEvent.BreakEvent event) {
        Track t = track(event.getPlayer());
        if (t != null) record(t, Action.BREAK, BuiltInRegistries.BLOCK.getKey(event.getState().getBlock()));
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void placed(BlockEvent.EntityPlaceEvent event) {
        Track t = track(event.getEntity());
        if (t != null) {
            record(t, Action.PLACE, BuiltInRegistries.BLOCK.getKey(event.getPlacedBlock().getBlock()));
            t.window.regionAction(coarseRegion(event.getEntity(), event.getPos()), Action.PLACE);
        }
    }
    @SubscribeEvent
    public static void crafted(PlayerEvent.ItemCraftedEvent event) {
        Track t = track(event.getEntity());
        if (t != null && !event.getCrafting().isEmpty())
            record(t, Action.CRAFT, BuiltInRegistries.ITEM.getKey(event.getCrafting().getItem()));
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void used(PlayerInteractEvent.RightClickBlock event) {
        Track t = track(event.getEntity());
        if (t == null || event.getHand() != InteractionHand.MAIN_HAND || event.getItemStack().getItem() instanceof BlockItem
                || !event.getLevel().hasChunkAt(event.getPos())) return;
        try {
            record(t, Action.USE, BuiltInRegistries.BLOCK.getKey(event.getLevel().getBlockState(event.getPos()).getBlock()));
        } catch (RuntimeException unavailable) { /* Never interfere with other mods' interactions. */ }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void died(LivingDeathEvent event) {
        Track victim = track(event.getEntity());
        if (victim != null) {
            record(victim, Action.DEATH, null);
            victim.window.regionAction(coarseRegion(event.getEntity(), event.getEntity().blockPosition()), Action.DEATH);
        }
        Track actor = track(event.getSource().getEntity());
        if (actor != null && actor != victim) record(actor, Action.KILL, null);
    }
}
