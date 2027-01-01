package com.example.examplemod.estate;

import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityMember;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.network.EstatePanel;
import com.example.examplemod.network.GovernmentView;
import com.example.examplemod.network.LandActionPayload;
import com.example.examplemod.network.LandViewPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongPredicate;

import static com.example.examplemod.estate.EstateGovernment.*;
import static com.example.examplemod.network.LandActionPayload.NONE;

/** Exercises the actual territory index, the saved game and both sides of the land office wire format. */
final class EstateGovernmentCheck {
    private static final UUID MAYOR = new UUID(0, 501), ADMIN = new UUID(0, 502), GOVERNOR = new UUID(0, 503),
            WORKER = new UUID(0, 504), OUTSIDER = new UUID(0, 505), STEWARD = new UUID(0, 506);
    private static final CityPlot PORT = new CityPlot(Level.OVERWORLD.location(), -9, 3);
    private static final CityPlot YARD = PORT.offset(20, 0);
    private static final LongPredicate NO_CHARGE = amount -> { throw new AssertionError("unexpected charge " + amount); };
    private final CityManager manager = new CityManager();
    private final City city = manager.createCity("Home", MAYOR, BlockPos.ZERO);
    private final EstateManager registry = manager.estates();
    private final UUID id = UUID.randomUUID();
    private int checks;

    static int run() {
        var test = new EstateGovernmentCheck();
        test.appointments();
        test.requests();
        test.expansion();
        test.persistence();
        test.cleanup();
        test.wire();
        return test.checks;
    }

    private EstateGovernmentCheck() {
        city.setLevel(3);
        city.addMember(ADMIN, CityMember.Role.ADMIN);
        for (var member : List.of(GOVERNOR, WORKER, STEWARD)) city.addMember(member, CityMember.Role.RESIDENT);
        for (var plot : List.of(PORT, YARD)) {
            boolean port = plot.equals(PORT);
            var estate = new Estate(port ? id : UUID.randomUUID(), city.getId(), port ? "Порт" : "Верфь",
                    plot.dimension(), new BlockPos(plot.centerX(), 70, plot.centerZ()), 2, Set.of(plot));
            check(registry.reserve(estate, MAYOR) == EstateManager.Reservation.OK, "two estates in one city");
        }
    }

    private void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private String appoint(UUID actor, UUID target, int powers, int days, long budget) {
        return registry.govern(registry.byId(id), actor, target, "APPOINT", powers, days, budget);
    }

    private String decide(UUID actor, UUID target, String action) {
        return registry.govern(registry.byId(id), actor, target, action, 0, 0, 0);
    }

    private boolean builds(UUID player, CityPlot plot) {
        return manager.territoryAt(plot).allows(manager, player, true);
    }

    private void appointments() {
        manager.setDirty(false);
        for (var actor : List.of(WORKER, GOVERNOR, OUTSIDER))
            check(!appoint(actor, GOVERNOR, STAFF, 7, 0).isEmpty(), "residents and outsiders cannot appoint");
        for (var target : List.of(OUTSIDER, ADMIN, MAYOR))
            check(!appoint(MAYOR, target, STAFF, 7, 0).isEmpty(), "only a non-admin resident can be appointed");
        check(!appoint(MAYOR, GOVERNOR, 0, 7, 0).isEmpty()
                && !appoint(MAYOR, GOVERNOR, 8, 7, 0).isEmpty()
                && !appoint(MAYOR, GOVERNOR, STAFF, -1, 0).isEmpty()
                && !appoint(MAYOR, GOVERNOR, STAFF, 7, 500).isEmpty()
                && !appoint(MAYOR, GOVERNOR, EXPAND, 7, -1).isEmpty()
                && !appoint(MAYOR, GOVERNOR, EXPAND, 7, 1_000_000_001L).isEmpty()
                && !manager.isDirty() && registry.history(id).isEmpty(), "invalid terms cannot create authority or audit entries");
        long start = System.currentTimeMillis();
        check(appoint(ADMIN, GOVERNOR, RENAME, 1, 0).isEmpty() && manager.isDirty(), "deputy appoints for one day");
        var appointment = registry.government(id);
        check(MAYOR.equals(appointment.grantor()) && registry.history(id).getFirst().actor().equals(ADMIN),
                "mandate follows the mayor's term and records the deputy's signature");
        check(appointment.governs(GOVERNOR) && appointment.allows(GOVERNOR, RENAME)
                && !appointment.allows(WORKER, RENAME) && !appointment.allows(GOVERNOR, STAFF)
                && appointment.expiresAt() >= start + 86_400_000L
                && appointment.expiresAt() <= System.currentTimeMillis() + 86_400_000L, "server-clock term and selected powers");
        check(builds(GOVERNOR, PORT) && !builds(GOVERNOR, YARD) && !builds(GOVERNOR, city.getPylonPlot())
                && !city.canBuild(GOVERNOR) && !city.isAdmin(GOVERNOR), "local authority never changes city roles");
        var port = registry.byId(id);
        check(!registry.updateAccess(port, GOVERNOR, WORKER, "BUILD").isEmpty()
                && !registry.rename(registry.at(YARD), GOVERNOR, "Юг").isEmpty()
                && !registry.release(id, GOVERNOR) && !decide(WORKER, GOVERNOR, "UNSEAT").isEmpty(),
                "rename-only governor cannot grant, close or rename a different estate");
        check(registry.rename(port, GOVERNOR, "Север").isEmpty() && registry.byId(id).name().equals("Север")
                && !registry.govern(port, MAYOR, GOVERNOR, "UNSEAT", 0, 0, 0).isEmpty(), "stale estate identity rejected");
        check(decide(ADMIN, GOVERNOR, "UNSEAT").isEmpty() && !builds(GOVERNOR, PORT),
                "deputy dismissal takes effect immediately");
    }

    private void requests() {
        check(appoint(MAYOR, GOVERNOR, STAFF, 0, 0).isEmpty() && registry.government(id).expiresAt() == 0,
                "permanent staff delegation");
        var port = registry.byId(id);
        check(!registry.rename(port, GOVERNOR, "Запад").isEmpty()
                && !registry.updateAccess(port, GOVERNOR, WORKER, "STEWARD").isEmpty()
                && !registry.updateAccess(registry.at(YARD), GOVERNOR, WORKER, "BUILD").isEmpty(),
                "staff cannot escalate to city administration");
        check(!decide(OUTSIDER, OUTSIDER, "REQUEST").isEmpty()
                && !decide(STEWARD, WORKER, "REQUEST").isEmpty()
                && !decide(GOVERNOR, WORKER, "APPROVE").isEmpty(), "reject outsiders, forged and absent requests");
        check(decide(WORKER, WORKER, "REQUEST").isEmpty()
                && !decide(WORKER, WORKER, "REQUEST").isEmpty()
                && registry.government(id).requests().equals(Set.of(WORKER))
                && !builds(WORKER, PORT), "request alone grants nothing");
        check(!decide(WORKER, WORKER, "APPROVE").isEmpty()
                && !decide(STEWARD, WORKER, "CANCEL_REQ").isEmpty()
                && decide(WORKER, WORKER, "CANCEL_REQ").isEmpty()
                && !decide(ADMIN, WORKER, "APPROVE").isEmpty(), "cancel only own request and reject late approval");
        check(decide(WORKER, WORKER, "REQUEST").isEmpty() && decide(ADMIN, WORKER, "DENY").isEmpty()
                && !builds(WORKER, PORT) && registry.government(id).requests().isEmpty(), "denial consumes the request");
        check(decide(WORKER, WORKER, "REQUEST").isEmpty() && decide(GOVERNOR, WORKER, "APPROVE").isEmpty()
                && builds(WORKER, PORT) && !builds(WORKER, YARD) && !builds(WORKER, city.getPylonPlot())
                && !decide(GOVERNOR, WORKER, "APPROVE").isEmpty(), "single-use local approval");
        var event = registry.history(id).getFirst();
        check(event.actor().equals(GOVERNOR) && event.subject().equals(WORKER) && event.action().equals("APPROVE"),
                "audit records decision maker and applicant");
        check(registry.updateAccess(port, GOVERNOR, WORKER, "REVOKE").isEmpty() && !builds(WORKER, PORT)
                && registry.updateAccess(port, ADMIN, STEWARD, "STEWARD").isEmpty()
                && decide(WORKER, WORKER, "REQUEST").isEmpty() && decide(STEWARD, WORKER, "DENY").isEmpty(),
                "delegated revocation and existing steward review");
        check(decide(MAYOR, GOVERNOR, "UNSEAT").isEmpty(), "remove staff delegation");
    }

    private void expansion() {
        var next = List.of(PORT.offset(1, 0));
        long price = registry.price(city, 1);
        check(appoint(MAYOR, GOVERNOR, EXPAND, 7, price).isEmpty(), "allocate exactly one plot");
        var prior = registry.government(id);
        var journal = registry.history(id);
        var mandate = journal.getFirst();
        check(mandate.action().equals("APPOINT") && mandate.cost() == price && mandate.powers() == EXPAND
                && mandate.expiresAt() == prior.expiresAt() && prior.spent() == 0, "ceiling recorded separately from spending");
        manager.setDirty(false);
        var dim = PORT.dimension();
        check(!registry.transact(city, GOVERNOR, null, "Гора", dim, new BlockPos(900, 70, 0),
                        List.of(new CityPlot(dim, 18, 0)), false, NO_CHARGE).isEmpty()
                && !registry.transact(city, GOVERNOR, registry.at(YARD).id(), null, dim, null,
                        List.of(YARD.offset(1, 0)), false, NO_CHARGE).isEmpty(), "no founding or spending in other estates");
        check(registry.transact(city, GOVERNOR, id, null, dim, null, next, false, null).isEmpty()
                && !registry.transact(city, GOVERNOR, id, null, dim, null, next, false, amount -> false).isEmpty()
                && manager.isPlotFree(next.getFirst()) && prior.equals(registry.government(id))
                && journal.equals(registry.history(id)) && !manager.isDirty(), "preview and declined debit preserve budget and land");
        int[] calls = {0};
        check(registry.transact(city, GOVERNOR, id, null, dim, null, next, false, amount -> {
            calls[0]++;
            return amount == price;
        }).isEmpty() && calls[0] == 1 && registry.government(id).spent() == price && registry.government(id).remaining() == 0
                && registry.at(next.getFirst()).id().equals(id), "charge exactly once and consume the local allowance");
        var log = registry.history(id).getFirst();
        check(log.actor().equals(GOVERNOR) && log.cost() == price && log.action().equals("EXPAND"), "actual debit recorded");
        check(!registry.transact(city, GOVERNOR, id, null, dim, null, next, true, NO_CHARGE).isEmpty()
                && !registry.transact(city, GOVERNOR, id, null, dim, null, List.of(PORT.offset(2, 0)), false, NO_CHARGE).isEmpty(),
                "governor cannot release plots or overspend");
    }

    private void persistence() {
        check(decide(WORKER, WORKER, "REQUEST").isEmpty(), "pending application before reload");
        var save = manager.save(new CompoundTag(), null);
        var loaded = CityManager.load(save, null);
        check(loaded.estates().government(id).equals(registry.government(id))
                && loaded.estates().history(id).equals(registry.history(id))
                && loaded.territoryAt(PORT).allows(loaded, GOVERNOR, true), "term, spent allowance, journal and pending requests persist");
        var entry = save.getCompound(EstateManager.KEY).getList("Entries", Tag.TAG_COMPOUND).stream()
                .map(CompoundTag.class::cast).filter(e -> e.getUUID("Id").equals(id)).findFirst().orElseThrow();
        entry.getCompound("Government").putLong("ExpiresAt", 1L);
        var expired = CityManager.load(save, null);
        check(!expired.estates().government(id).governs(GOVERNOR)
                && !expired.territoryAt(PORT).allows(expired, GOVERNOR, true)
                && expired.estates().government(id).requests().contains(WORKER)
                && expired.territoryAt(PORT).allows(expired, STEWARD, true), "offline expiry only removes governor authority");
        check(expired.estates().history(id).getFirst().action().equals("EXPIRE"), "offline expiry logged once on load");
        var secondLoad = CityManager.load(expired.save(new CompoundTag(), null), null);
        check(secondLoad.estates().history(id).equals(expired.estates().history(id)), "reload cannot replay expiry");
        entry.getCompound("Government").remove("ExpiresAt");
        var corrupt = CityManager.load(save, null);
        check(corrupt.estates().available() && corrupt.estates().byId(id).equals(registry.byId(id))
                && !corrupt.territoryAt(PORT).allows(corrupt, GOVERNOR, true), "missing timestamp cannot confer permanent powers");
        entry.remove("Government");
        var legacy = CityManager.load(save, null);
        check(legacy.estates().government(id).governor() == null && legacy.estates().byId(id).equals(registry.byId(id))
                && legacy.territoryAt(PORT).allows(legacy, STEWARD, true), "legacy holding and steward remain valid");
    }

    private void cleanup() {
        city.removeMember(GOVERNOR);
        city.removeMember(WORKER);
        city.addMember(GOVERNOR);
        city.addMember(WORKER);
        check(!builds(GOVERNOR, PORT) && registry.government(id).requests().isEmpty()
                && registry.government(id).governor() == null, "rejoining does not revive office or application");
        check(appoint(MAYOR, GOVERNOR, STAFF, 30, 0).isEmpty(), "governor before promotion");
        city.setMemberRole(GOVERNOR, CityMember.Role.ADMIN);
        city.setMemberRole(GOVERNOR, CityMember.Role.RESIDENT);
        check(!builds(GOVERNOR, PORT), "demotion cannot revive delegated rights");
        check(appoint(MAYOR, GOVERNOR, STAFF, 30, 0).isEmpty() && city.transferOwnership(MAYOR, ADMIN)
                && city.transferOwnership(ADMIN, MAYOR) && !builds(GOVERNOR, PORT), "mayoral transfer revokes mandate permanently");
        var port = registry.byId(id);
        check(appoint(MAYOR, GOVERNOR, STAFF, 30, 0).isEmpty() && decide(WORKER, WORKER, "REQUEST").isEmpty()
                && registry.release(id, MAYOR) && registry.reserve(port, MAYOR) == EstateManager.Reservation.OK
                && !builds(GOVERNOR, PORT) && registry.government(id).requests().isEmpty(), "closure clears delegated state");
    }

    private void wire() {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            var request = new LandActionPayload("APPOINT", city.getId(), id, "1000000000", STAFF | EXPAND, 30,
                    List.of(), UUID.randomUUID(), NONE, GOVERNOR);
            LandActionPayload.STREAM_CODEC.encode(buf, request);
            check(request.equals(LandActionPayload.STREAM_CODEC.decode(buf)) && !buf.isReadable(), "appointment request codec");
            var local = new GovernmentView(GOVERNOR, "Смотритель", STAFF | EXPAND, 1_900_000_000_000L, 1_000_000_000L,
                    12345L, false, true, false, true, false, false, List.of(WORKER));
            var history = new EstatePanel.Activity(1_899_000_000_000L, "Мэр", "APPOINT", local.name(), 0,
                    local.budget(), local.powers(), local.expiresAt());
            var panel = new EstatePanel(UUID.randomUUID(), NONE, List.of(), true,
                    new EstatePanel.Growth(3, 5, 1, 5, 0, 1, 2, 400), 0, 0, 0, List.of(), List.of(history));
            var snapshot = new LandViewPayload("PROFILE", city.getId(), city.getName(), false, 1, 0,
                    List.of(), id, PORT.dimension(), registry.byId(id).office(), List.of(PORT), List.of(), List.of(),
                    List.of(), "", "", NONE, 0, null, panel, local);
            LandViewPayload.STREAM_CODEC.encode(buf, snapshot);
            check(snapshot.equals(LandViewPayload.STREAM_CODEC.decode(buf)) && !buf.isReadable(), "governance snapshot codec");
        } finally {
            buf.release();
        }
    }
}
