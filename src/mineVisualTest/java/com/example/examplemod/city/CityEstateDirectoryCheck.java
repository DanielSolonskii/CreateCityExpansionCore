package com.example.examplemod.city;

import com.example.examplemod.client.DirectoryPages;
import com.example.examplemod.estate.Estate;
import com.example.examplemod.network.CityDirectoryPayload;
import com.example.examplemod.network.RequestCityDirectoryPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Exercises the production public projection, wire format and page correlation. */
final class CityEstateDirectoryCheck {
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static void run() {
        var manager = new CityManager();
        UUID mayor = UUID.randomUUID(), guest = UUID.randomUUID(), resident = UUID.randomUUID();
        var main = Level.OVERWORLD.location();
        var nether = Level.NETHER.location();
        var city = manager.createCity("Литейск", mayor, main, new BlockPos(-500, 70, 800));
        city.setLevel(2);
        city.addMember(resident);
        var office = new BlockPos(-1, 68, -1);
        var cell = CityPlot.at(main, office);
        var remote = CityPlot.at(nether, office);
        var local = new Estate(UUID.randomUUID(), city.getId(), "Порт", main, office, 2,
                Set.of(cell, cell.offset(-1, 0), cell.offset(0, 1)));
        var other = new Estate(UUID.randomUUID(), city.getId(), "Пристань", nether, office, 1, Set.of(remote));
        var registry = manager.estates();
        registry.reserve(local, mayor);
        registry.reserve(other, mayor);
        require(registry.at(cell) == local && registry.at(remote) == other, "two estates in independent dimensions");
        require(registry.updateAccess(local, mayor, resident, "STEWARD").isEmpty(), "local steward");
        var publicCard = CityPublicAtlas.profiles(manager, guest, main).getFirst();
        var residentCard = CityPublicAtlas.profiles(manager, resident, main).getFirst();
        var adminCard = CityPublicAtlas.profiles(manager, mayor, main).getFirst();
        require(!publicCard.own() && !publicCard.editable() && residentCard.own() && !residentCard.editable()
                && adminCard.own() && adminCard.editable(), "public ownership never grants city admin");
        require(publicCard.estates().equals(List.of(EstatePublicProfile.from(local)))
                && adminCard.estates().equals(publicCard.estates()), "same public geometry regardless of membership");
        require(publicCard.plots() == 1 && manager.getClaimOwner(cell) == null
                && manager.getProtectionCityAt(cell) == city, "estate does not inflate city claims");
        require(CityPublicAtlas.atlasCities(manager, mayor, main, true).getFirst().estates().isEmpty()
                && CityPublicAtlas.atlasCities(manager, mayor, nether, true).isEmpty(), "minimap keeps local pylons only");
        var remoteDirectory = CityPublicAtlas.atlasCities(manager, mayor, nether, false);
        require(CityPublicAtlas.profiles(manager, mayor, nether).isEmpty() && remoteDirectory.size() == 1
                && remoteDirectory.getFirst().estates().equals(List.of(EstatePublicProfile.from(other))),
                "remote holding cannot create a fictitious pylon");
        var view = new CityPublicAtlas.View(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), nether, office,
                List.of(main, nether), List.of(), 300, UUID.randomUUID(), RequestCityDirectoryPayload.NEW, remoteDirectory);
        var page = roundTrip(CityPublicAtlas.directoryPage(view, 0));
        require(page.entryCount() == 1 && page.cities().isEmpty() && page.remoteOwners().equals(remoteDirectory)
                && new DirectoryPages(view.viewId(), view.requestId(), nether).accept(page), "estate-only page accepted");
        var regular = new CityDirectoryPayload(UUID.randomUUID(), office, main, 0, 1, List.of(main), List.of(publicCard));
        roundTrip(regular);
        badPacket(regular);
        require(registry.rename(local, mayor, "Новый порт").isEmpty()
                && CityPublicAtlas.profiles(manager, guest, main).getFirst().estates().getFirst().name().equals("Новый порт")
                && publicCard.estates().getFirst().name().equals("Порт"), "rename visible only in new snapshot");
        require(registry.release(other.id(), mayor) && CityPublicAtlas.atlasCities(manager, mayor, nether, false).isEmpty()
                && CityPublicAtlas.directoryPage(view, 0).equals(page), "removal preserves in-flight snapshot only");
        require(registry.at(cell) != null && registry.access(local.id()).permits(resident)
                && manager.getProtectionCityAt(cell) == city, "read-only map preserved protection and local permissions");
        roundTripPage();
        System.out.println("PASS: public estate geometry, cross-world owners, privacy, codec and bounded paging");
    }

    private static CityDirectoryPayload roundTrip(CityDirectoryPayload page) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            CityDirectoryPayload.STREAM_CODEC.encode(buffer, page);
            require(buffer.readableBytes() < 1_048_576, "page bounded below custom payload limit");
            var received = CityDirectoryPayload.STREAM_CODEC.decode(buffer);
            require(received.equals(page) && !buffer.isReadable(), "public page round trip");
            return received;
        } finally {
            buffer.release();
        }
    }

    private static void badPacket(CityDirectoryPayload page) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            CityDirectoryPayload.STREAM_CODEC.encode(buffer, page);
            // Replace the last relative coordinate with its neighbour's pair.
            int end = buffer.writerIndex();
            buffer.setShort(end - 2, buffer.getShort(end - 4));
            try {
                CityDirectoryPayload.STREAM_CODEC.decode(buffer);
                throw new AssertionError("duplicate plot accepted");
            } catch (IllegalArgumentException expected) {
                require(expected.getMessage().contains("Duplicate estate plot"), "duplicate plot rejected");
            }
        } finally {
            buffer.release();
        }
    }

    private static void roundTripPage() {
        var dim = Level.OVERWORLD.location();
        var cities = new ArrayList<CityPublicProfile>();
        for (int i = 0; i < 11; i++) {
            var id = UUID.randomUUID();
            var land = new ArrayList<EstatePublicProfile>();
            for (int j = 0; j < 100; j++) {
                var office = new BlockPos(-20_000_001, 70, i * 5000 + j * 50);
                var origin = CityPlot.at(dim, office);
                var cells = new HashSet<CityPlot>();
                for (int k = 0; k < (j == 0 ? 100 : 1); k++) cells.add(origin.offset(-k, 0));
                land.add(new EstatePublicProfile(UUID.randomUUID(), id, "🌊".repeat(48), dim, office, 4, cells));
            }
            cities.add(new CityPublicProfile(id, "Port " + i, dim, BlockPos.ZERO, 0, 1, 1, false, false,
                    0, new CityIdentity("", CityIdentity.template(0)), land));
        }
        var view = new CityPublicAtlas.View(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), dim, BlockPos.ZERO,
                List.of(dim), List.copyOf(cities), 300, UUID.randomUUID(), RequestCityDirectoryPayload.NEW, List.copyOf(cities));
        var pages = new DirectoryPages(view.viewId(), view.requestId(), dim);
        var first = roundTrip(CityPublicAtlas.directoryPage(view, 0));
        var second = roundTrip(CityPublicAtlas.directoryPage(view, first.entryCount()));
        require(first.entryCount() == 10 && second.entryCount() == 1 && pages.accept(first) && pages.accept(second)
                && !pages.accept(first) && second.cities().getFirst().equals(cities.getLast()), "no truncation or duplicate page");
    }
}
