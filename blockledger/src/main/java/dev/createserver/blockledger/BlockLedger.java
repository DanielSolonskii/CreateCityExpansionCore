package dev.createserver.blockledger;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

@Mod("blockledger")
public final class BlockLedger {
    static final Logger LOG = LogUtils.getLogger();
    private static final Map<MinecraftServer, LedgerSession> SESSIONS = new HashMap<>();

    public BlockLedger() {
        NeoForge.EVENT_BUS.register(this);
    }

    static LedgerSession session(MinecraftServer server) {
        return SESSIONS.get(server);
    }

    @SubscribeEvent
    public void start(ServerStartingEvent event) {
        MinecraftServer server = event.getServer();
        var directory = server.getWorldPath(LevelResource.ROOT).resolve("blockledger");
        try {
            var session = new LedgerSession(new LedgerStore(directory));
            try {
                NeoForge.EVENT_BUS.register(session.events);
                SESSIONS.put(server, session);
            } catch (RuntimeException | LinkageError error) {
                session.close();
                throw error;
            }
            LOG.info("BlockLedger journal opened in {}", directory);
        } catch (IOException | SQLException | RuntimeException | LinkageError error) {
            LOG.error("BlockLedger could not start. Audit and rollback disabled for this world.", error);
        }
    }

    @SubscribeEvent
    public void commands(RegisterCommandsEvent event) {
        LedgerCommands.register(event.getDispatcher());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void tick(ServerTickEvent.Post event) {
        var session = session(event.getServer());
        if (session != null) session.tick();
    }

    @SubscribeEvent
    public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var session = session(player.serverLevel().getServer());
            if (session != null) session.logout(player);
        }
    }

    @SubscribeEvent
    public void stop(ServerStoppingEvent event) {
        var session = SESSIONS.remove(event.getServer());
        if (session != null) {
            NeoForge.EVENT_BUS.unregister(session.events);
            session.close();
        }
    }

    private static LedgerSession inspector(PlayerInteractEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return null;
        var session = session(player.serverLevel().getServer());
        return session != null && session.inspecting(player) ? session : null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void leftClick(PlayerInteractEvent.LeftClickBlock event) {
        var session = inspector(event);
        if (session == null) return;
        event.setCanceled(true);
        var player = (ServerPlayer) event.getEntity();
        if (event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START
                && player.canInteractWithBlock(event.getPos(), 1) && player.serverLevel().isLoaded(event.getPos())) {
            player.connection.send(new ClientboundBlockUpdatePacket(player.serverLevel(), event.getPos()));
            session.inspect(player, event.getPos());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void rightClick(PlayerInteractEvent.RightClickBlock event) {
        var session = inspector(event);
        if (session == null) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        var player = (ServerPlayer) event.getEntity();
        if (event.getHand() == InteractionHand.MAIN_HAND && player.canInteractWithBlock(event.getPos(), 1)) {
            session.inspect(player, event.getPos().relative(event.getHitVec().getDirection()));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void useItem(PlayerInteractEvent.RightClickItem event) {
        if (inspector(event) != null) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }
}
