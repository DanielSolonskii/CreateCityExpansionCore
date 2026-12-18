package com.example.examplemod.city;

import com.example.examplemod.alliance.*;
import com.example.examplemod.estate.Estate;
import com.example.examplemod.estate.EstateManager;
import com.example.examplemod.network.CityRelationSnapshot;
import com.example.examplemod.network.CityRelationsStatePayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;
import java.util.*;
import static com.example.examplemod.alliance.AllianceBook.Action.*;

/** Real city claims and remote estates sharing the same permission gate. */
final class StateTerritoryCheck {
    private final CityManager manager = new CityManager();
    private AllianceSavedData data = new AllianceSavedData();
    private final City a = city("Port", 0), b = city("Yard", 200), c = city("Hill", 400), d = city("Lake", 600);
    private int checks;
    static void run() {
        new StateTerritoryCheck().test();
        StateLandCheck.run();
    }

    private City city(String name, int x) {
        return manager.createCity(name, UUID.randomUUID(), new BlockPos(x, 64, 0));
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void act(City city, AllianceBook.Alliance state, AllianceBook.Action action, UUID target,
                     String text, String expected) {
        var directory = AllianceService.directory(manager);
        var command = new AllianceBook.Command(UUID.randomUUID(), action, state == null ? null : state.id,
                target, state == null ? 0 : state.revision, text, "", 0x916945, 0);
        var result = data.book.apply(command, city.getOwner(), directory.get(city.getId()), directory, "Mayor", System.currentTimeMillis());
        check(result.equals(expected), action + " expected " + expected + ", got " + result);
    }

    private void vote(City city, AllianceBook.Alliance state) {
        act(city, state, YES, state.proposals.keySet().iterator().next(), "", "voted");
    }

    private AllianceBook.Alliance found(City first, City second) {
        act(first, null, CREATE, null, first.getName(), "created");
        var state = data.book.city(first.getId());
        act(first, state, INVITE, second.getId(), "", "proposed");
        act(second, state, ACCEPT, null, "", "ok");
        act(first, state, FOUND, first.getId(), "The charter", "proposed");
        vote(second, state);
        return state;
    }

    private void test() {
        manager.attachPolitics(data.book);
        var home = found(a, b);
        var foreign = found(c, d);
        a.setLevel(3);
        var dim = Level.OVERWORLD.location();
        var office = new BlockPos(-400, 64, 0);
        var estate = new Estate(UUID.randomUUID(), a.getId(), "Remote", dim, office, 1, Set.of(CityPlot.at(dim, office)));
        check(manager.estates().reserve(estate, a.getOwner()) == EstateManager.Reservation.OK, "remote estate");
        check(!manager.allowsTerritoryAction(a, b.getOwner(), true), "state membership is not construction access");
        check(manager.removeCityByOwner(b.getOwner()) == null && manager.removeCityByPylon(b.getPylonPos()) == null,
                "cannot orphan a state's membership");
        act(a, home, ACCESS, foreign.id, "", "not_trusted");
        act(a, home, TRUST, foreign.id, "", "proposed");
        vote(b, home);
        check(!manager.grantsStateAccess(a.getId(), c.getId()) && !manager.trusts(a.getId(), c.getId()),
                "political trust changes neither city trust nor grants");
        act(a, home, ACCESS, foreign.id, "", "ok");
        check(manager.allowsTerritoryAction(a, c.getOwner(), true)
                && manager.territoryAt(dim, office).allows(manager, d.getOwner(), true), "mayor opens city and estate");
        check(!manager.allowsTerritoryAction(b, c.getOwner(), true) && !manager.allowsTerritoryAction(c, a.getOwner(), true),
                "grant is directional and local to consenting city");
        data = AllianceSavedData.load(data.save(new CompoundTag(), null), null);
        manager.attachPolitics(data.book);
        home = data.book.city(a.getId());
        foreign = data.book.city(c.getId());
        check(manager.grantsStateAccess(a.getId(), d.getId()), "state grant survives restart");
        manager.setTerritoryAccess(a.getId(), c.getId(), a.getOwner(), true);
        act(a, home, REVOKE_ACCESS, foreign.id, "", "ok");
        check(manager.allowsTerritoryAction(a, c.getOwner(), true) && !manager.allowsTerritoryAction(a, d.getOwner(), true),
                "withdrawing a state grant leaves city grant intact");
        act(a, home, ACCESS, foreign.id, "", "ok");
        act(d, foreign, LEAVE, null, "", "left");
        check(!manager.territoryAt(dim, office).allows(manager, d.getOwner(), true), "exit takes effect immediately");
        manager.setTerritoryAccess(a.getId(), c.getId(), a.getOwner(), false);
        check(manager.allowsTerritoryAction(a, c.getOwner(), true), "direct revocation leaves separate state grant");
        act(a, home, UNTRUST, foreign.id, "", "proposed");
        vote(b, home);
        check(!manager.allowsTerritoryAction(a, c.getOwner(), true), "withdrawal closes territory");
        act(a, home, TRUST, foreign.id, "", "proposed");
        vote(b, home);
        check(!manager.allowsTerritoryAction(a, c.getOwner(), true), "restoring trust does not restore access");
        var row = new CityRelationSnapshot(c.getId(), c.getName(), CityRelationSnapshot.Status.NONE, false,true,true,false);
        var packet = new CityRelationsStatePayload(a.getPylonPos(), a.getId(), true, List.of(row));
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            CityRelationsStatePayload.STREAM_CODEC.encode(buf, packet);
            check(packet.equals(CityRelationsStatePayload.STREAM_CODEC.decode(buf)) && !buf.isReadable(), "grant sources survive wire");
        } finally { buf.release(); }
        System.out.println("PASS: " + checks + " state and city territory checks");
    }
}
