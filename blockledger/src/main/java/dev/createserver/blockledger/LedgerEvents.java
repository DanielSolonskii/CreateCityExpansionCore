package dev.createserver.blockledger;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/** Server-thread only. NeoForge fires break and detonate before the world changes. */
public final class LedgerEvents {
    private record Target(ServerLevel level, BlockPos pos) {}
    private record Actor(String name, String uuid) {
        static Actor of(Entity entity) {
            if (entity instanceof Player player) {
                return new Actor(player.getGameProfile().getName(), player.getStringUUID());
            }
            return new Actor(entity == null ? "#explosion"
                    : "#" + BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath(), "");
        }
    }

    private record Change(Actor actor, Action action, BlockState before, String detail, ICancellableEvent event) {}
    private final Map<Target, Change> pending = new LinkedHashMap<>();
    private final Map<UUID, BlockEntity> clicks = new HashMap<>();
    private final Consumer<Entry> sink;

    LedgerEvents(Consumer<Entry> sink) {
        this.sink = sink;
    }

    /** Buckets bypass NeoForge placement snapshots. Called just after a successful bucket action. */
    public static void recordBucket(Player player, LevelAccessor world, BlockPos pos, BlockState before, boolean place) {
        if (!(world instanceof ServerLevel level) || !(player instanceof ServerPlayer)
                || !level.getServer().isSameThread() || !level.isLoaded(pos)) return;
        var session = BlockLedger.session(level.getServer());
        if (session == null) return;
        BlockState after = level.getBlockState(pos);
        var fluid = (place ? after : before).getFluidState();
        if (before == after || !fluid.isSource() || !(fluid.is(Fluids.WATER) || fluid.is(Fluids.LAVA))
                || (place ? before : after).getFluidState().is(fluid.getType())) return;
        String detail = (place ? "из ведра" : "в ведро") + (fluid.is(Fluids.WATER) ? " (вода)" : " (лава)");
        Change change = new Change(Actor.of(player), place ? Action.PLACE : Action.BREAK, before, detail, null);
        var events = session.events;
        Target target = new Target(level, pos);
        Change earlier = events.pending.remove(target);
        if (earlier != null) events.finish(target, earlier, before);
        events.finish(target, change, after);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()) {
            capture(level, event.getPos(), new Change(Actor.of(event.getPlayer()), Action.BREAK, event.getState(), "", event));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !(event.getEntity() instanceof Player player)) return;
        // EntityMultiPlaceEvent extends EntityPlaceEvent. A single use can write a position repeatedly.
        List<BlockSnapshot> snapshots = event instanceof BlockEvent.EntityMultiPlaceEvent multi
                ? multi.getReplacedBlockSnapshots() : List.of(event.getBlockSnapshot());
        var seen = new HashSet<BlockPos>();
        Actor actor = Actor.of(player);
        for (BlockSnapshot snapshot : snapshots) {
            if (seen.add(snapshot.getPos())) {
                capture(level, snapshot.getPos(), new Change(actor, Action.PLACE, snapshot.getState(), "", event));
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !event.getExplosion().interactsWithBlocks()) return;
        Entity direct = event.getExplosion().getDirectSourceEntity();
        Entity owner = event.getExplosion().getIndirectSourceEntity();
        Actor actor = Actor.of(owner instanceof Player ? owner : direct);
        String detail = direct == null ? "" : BuiltInRegistries.ENTITY_TYPE.getKey(direct.getType()).toString();
        for (BlockPos pos : event.getAffectedBlocks()) {
            if (!level.isLoaded(pos)) continue;
            BlockState before = level.getBlockState(pos);
            if (!before.isAir()) capture(level, pos, new Change(actor, Action.EXPLOSION, before, detail, null));
        }
    }

    private void capture(ServerLevel level, BlockPos pos, Change change) {
        Target target = new Target(level, pos.immutable());
        // A second action in this tick reveals the first action's result, even if the
        // second is a placement whose new state is already visible in the level.
        Change earlier = pending.remove(target);
        if (earlier != null) finish(target, earlier, change.before);
        pending.put(target, change);
    }

    private void finish(Target target, Change change, BlockState after) {
        if (change.event != null && change.event.isCanceled() || change.before == after) return;
        sink.accept(Entry.at(target.level, target.pos, change.actor.name, change.actor.uuid,
                change.action, change.before, after, change.detail, ""));
    }

    void flush() {
        clicks.clear();
        pending.forEach((target, change) -> {
            if (target.level.isLoaded(target.pos)) finish(target, change, target.level.getBlockState(target.pos));
        });
        pending.clear();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.serverLevel().getServer().isSameThread()) return;
        ServerLevel level = player.serverLevel();
        // Only a hint for compound/ender chests. Opening must be confirmed by an actual menu.
        clicks.remove(player.getUUID());
        if (level.isLoaded(event.getPos())) {
            BlockEntity block = level.getBlockEntity(event.getPos());
            if (block != null) clicks.put(player.getUUID(), block);
        }
    }

    @SubscribeEvent
    public void onOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.serverLevel().getServer().isSameThread()) return;
        LedgerContainers.open(player, event.getContainer(), clicks.remove(player.getUUID()), sink);
    }

    @SubscribeEvent
    public void onClose(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof ServerPlayer && event.getContainer() instanceof LedgerContainers.Tracked menu) {
            menu.blockledger$track(null);
        }
    }
}
