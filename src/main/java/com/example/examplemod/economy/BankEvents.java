package com.example.examplemod.economy;

import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.city.City;
import com.example.examplemod.community.CommunityData;
import com.example.examplemod.community.CommunityInbox;
import com.example.examplemod.network.BankState;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Receipt projections, never instructions to move money. Runs on the server thread after commit. */
@EventBusSubscriber(modid = "createcityexpansioncore")
public final class BankEvents {
    private BankEvents() {}
    private static final Map<MinecraftServer, Long> lastScan = new WeakHashMap<>();

    record Event(UUID owner, UUID peer, String kind, long amount, UUID receipt) {
        UUID id() {
            String key = "ccec:bank:" + receipt + ":" + owner + ":" + peer + ":" + kind;
            return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static List<Event> pair(UUID actor, UUID other, String sent, String received, long amount, UUID id) {
        return List.of(new Event(actor, other, sent, amount, id), new Event(other, actor, received, amount, id));
    }

    static List<Event> events(UUID actor, BankBook book, BankBook.Command c) {
        return switch (c.action()) {
            case TRANSFER -> c.peer() == null || actor.equals(c.peer()) ? List.of()
                    : pair(actor, c.peer(), "CR_OUT", "CR_IN", c.amount(), c.nonce());
            case REQUEST -> pair(actor, c.peer(), "CR_REQUEST", "CR_DUE", c.amount(), c.nonce());
            case PAY_REQUEST, DECLINE, CANCEL -> {
                // Both the counterparty and amount belong to the stored request, not the action packet.
                var p = book.payment(c.destination());
                if (p == null) yield List.of();
                yield switch (c.action()) {
                    case PAY_REQUEST -> pair(actor, p.owner(), "CR_PAID", "CR_RECEIVED", p.amount(), c.nonce());
                    case DECLINE -> pair(actor, p.owner(), "CR_REFUSED", "CR_DECLINED", p.amount(), c.nonce());
                    default -> pair(actor, p.payer(), "CR_RECALLED", "CR_CANCELLED", p.amount(), c.nonce());
                };
            }
            case CITY_DEPOSIT, CITY_WITHDRAW -> List.of(new Event(actor, actor,
                    c.action() == BankBook.Action.CITY_DEPOSIT ? "CR_DEPOSIT" : "CR_WITHDRAW", c.amount(), c.nonce()));
            default -> List.of();
        };
    }

    static void committed(MinecraftServer server, UUID actor, BankBook book, BankBook.Command c, City city) {
        for (var event : events(actor, book, c)) publish(server, event, city, event.owner().equals(actor));
    }

    private static void publish(MinecraftServer server, Event event, City city, boolean ownAction) {
        try {
            var inbox = CommunityInbox.get(server);
            UUID owner = event.owner(), id = event.id();
            if (inbox.history(owner).stream().anyMatch(row -> row.id().equals(id))) return;
            String name = event.peer().equals(owner) && city != null ? city.getName() : PlayerNames.name(server, event.peer());
            String kind = event.kind().toLowerCase(Locale.ROOT);
            String details = String.format(Locale.US, "%,d", event.amount()).replace(',', ' ') + " CR · " + name;
            inbox.add(owner, id, kind, null, null, null, details, System.currentTimeMillis());
            if (ownAction) inbox.read(owner, id);

            var player = server.getPlayerList().getPlayer(owner);
            var community = CommunityData.get(server);
            community.enqueueBank(id, owner, event.peer(), event.kind(), event.amount(), player != null);
            if (player == null || community.muted(owner, event.peer())) return;
            var data = new CompoundTag();
            data.putUUID("Owner", owner);
            data.putUUID("Notice", id);
            data.putString("Kind", kind);
            data.putString("Name", name);
            data.putLong("Amount", event.amount());
            PacketDistributor.sendToPlayer(player, new BankState(data));
        } catch (RuntimeException unavailable) {
            // A notification failure must not turn a successful transaction into a retry.
            LogUtils.getLogger().warn("Could not publish a bank notice ({})", event.kind());
        }
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post tick) {
        var server = tick.getServer();
        if (server.getTickCount() % 1200 != 0) return;
        long now = System.currentTimeMillis();
        Long previous = lastScan.put(server, now);
        // On restart catch up at most one day. The per-owner inbox and relay use the same stable IDs.
        long from = previous == null ? now - 86_400_000L : previous;
        for (var p : EconomyManager.get(server.overworld()).bank().expiredBetween(from, now)) {
            for (var event : pair(p.owner(), p.payer(), "CR_EXPIRED", "CR_EXPIRED", p.amount(), p.id()))
                publish(server, event, null, false);
        }
    }
}
