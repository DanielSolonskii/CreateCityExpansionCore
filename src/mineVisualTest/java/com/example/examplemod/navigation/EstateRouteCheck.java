package com.example.examplemod.navigation;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.estate.Estate;
import com.example.examplemod.estate.EstateManager;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Uses the real public route reference, server resolver and a walkable block beside a rebound desk. */
public final class EstateRouteCheck {
    public static void check(GameTestHelper h, ServerPlayer mayor, ServerPlayer visitor, Estate current) {
        var level = visitor.serverLevel();
        var registry = CityManager.get(level).estates();
        var desk = current.office();
        var feet = desk.east();
        h.assertTrue(level.getBlockState(desk).is(CreateCityExpansionCore.ESTATE_OFFICE.get())
                && level.isEmptyBlock(feet) && level.isEmptyBlock(feet.above()), "Registered desk has a clear eastern approach");
        visitor.setPos(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
        var floor = level.getBlockState(feet.below());
        level.setBlockAndUpdate(feet.below(), Blocks.STONE.defaultBlockState());
        try {
            var resolve = TripServer.class.getDeclaredMethod("resolve", ServerPlayer.class, TripRef.class);
            resolve.setAccessible(true);
            var ref = roundTrip(visitor, current.id());
            var destination = resolve.invoke(null, visitor, ref);
            h.assertTrue(destination != null, "A visitor may route to the public estate office");
            var title = destination.getClass().getDeclaredMethod("title");
            var points = destination.getClass().getDeclaredMethod("points");
            title.setAccessible(true);
            points.setAccessible(true);
            h.assertTrue(title.invoke(destination).equals(current.name())
                    && ((List<?>)points.invoke(destination)).contains(feet), "Route uses the current office, not the old desk or city pylon");
            h.assertTrue(registry.release(current.id(), mayor.getUUID()) && resolve.invoke(null, visitor, ref) == null,
                    "After closure the same route reference is invalid even with the block still present");
            // Same physical coordinates in another dimension. A coordinate-only lookup would appear to succeed.
            var dim = Level.NETHER.location();
            var remote = new Estate(UUID.randomUUID(), current.cityId(), "Верфь в Нижнем мире", dim, desk, 1,
                    Set.of(CityPlot.at(dim, desk)));
            h.assertTrue(registry.reserve(remote, mayor.getUUID()) == EstateManager.Reservation.OK,
                    "Reserve remote estate at identical coordinates");
            h.assertTrue(resolve.invoke(null, visitor, roundTrip(visitor, remote.id())) == null,
                    "No cross-dimension estate routes");
            h.assertTrue(registry.release(remote.id(), mayor.getUUID()), "Release remote fixture");
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError("TripServer estate resolver failed", ex);
        } finally {
            level.setBlockAndUpdate(feet.below(), floor);
        }
    }

    private static TripRef roundTrip(ServerPlayer visitor, UUID id) {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), visitor.registryAccess());
        try {
            var request = new TripNetwork.Query(TripNetwork.Action.PLAN, UUID.randomUUID(), UUID.randomUUID(),
                    TripRef.PLAYER, new TripRef(TripRef.Kind.ESTATE, id), TripPlanner.Mode.WALK, 0);
            TripNetwork.Query.CODEC.encode(buf, request);
            var received = TripNetwork.Query.CODEC.decode(buf);
            if (!request.equals(received) || buf.isReadable()) throw new AssertionError("Estate route codec");
            return received.goal();
        } finally {
            buf.release();
        }
    }
}
