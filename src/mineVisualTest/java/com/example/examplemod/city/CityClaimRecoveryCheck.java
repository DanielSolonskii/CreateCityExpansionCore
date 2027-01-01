package com.example.examplemod.city;

import com.example.examplemod.estate.Estate;
import com.example.examplemod.estate.EstateManager;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.Level;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Rebuild the real NBT-derived claim index under both record orders and across a restart. */
public final class CityClaimRecoveryCheck {
    // Same initial hash bucket, so insertion order can expose an accidental map-order tie break.
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 17);

    public static void main(String[] args) {
        // The middle plot is claimed by both, but contains neither pylon.
        verifyRecovery(cityRecord(A, 0, 0, 1), cityRecord(B, 100, 1, 2),
                List.of(0, 1), List.of(2), true);

        // The second pylon must take precedence, even when its own claim was lost.
        // Keep the first city's detached plot protected for manual reconciliation.
        verifyRecovery(cityRecord(A, 0, 0, 1, 2), cityRecord(B, 50),
                List.of(0, 2), List.of(1), true);

        // Two pylons in one cell must not result in two owners or a lost city on restart.
        verifyRecovery(cityRecord(A, -1, -1), cityRecord(B, -50, -2, -1),
                List.of(-1), List.of(-2), true);
        // A sole recorded owner wins over UUID order, including after repair and re-save.
        verifyRecovery(cityRecord(A, -1, 0), cityRecord(B, -50, -2, -1),
                List.of(0), List.of(-2, -1), false);

        // An explicitly saved plot beats a synthetic migration claim.
        CompoundTag legacy = cityRecord(A, 0);
        legacy.remove("Claims");
        verifyRecovery(legacy, cityRecord(B, 100, 1, 2), List.of(-1, 0), List.of(1, 2), true);
        verifyRecovery(cityRecord(A, -1, -1), cityRecord(B, 0, 0),
                List.of(-1), List.of(0), false);
        duplicatePylonRelocation();
        remoteRelocation();
        System.out.println("CityClaimRecoveryCheck passed");
    }

    private static void remoteRelocation() {
        CityManager m = new CityManager();
        City city = m.createCity("Home", A, BlockPos.ZERO);
        UUID id = city.getId();
        CityPlot old = city.getPylonPlot();
        var dimension = old.dimension();
        CityPlot side = old.offset(1, 0);
        CityPlot next = old.offset(-6, -7);
        CityPlot edge = next.offset(1, 0);
        BlockPos target = new BlockPos(next.maxX(), 71, next.minZ());
        var block = net.minecraft.resources.ResourceLocation.parse("minecraft:chest");
        require(m.claimPlot(city, side, A).success(), "second city plot");
        m.addInteractionGrant(city, dimension, BlockPos.ZERO, block);
        m.toggleTransportAccess(city, B, BlockPos.ZERO, block);
        require(!m.checkRelocation(city, B, next, p -> true).isEmpty(), "non-owner preview");
        require(!m.checkRelocation(city, A, next, p -> !p.equals(edge)).isEmpty(), "footprint over border");
        require(!m.checkRelocation(city, A, side, p -> true).isEmpty(), "overlap with source");
        require(!m.checkRelocation(city, A, new CityPlot(Level.NETHER.location(), 8, 8), p -> true).isEmpty(),
                "preview in another dimension");
        var mine = new CityProject(UUID.randomUUID(), id, CityProjectType.INDUSTRIAL_MINE, dimension,
                BlockPos.ZERO, A, block, block, 0.5);
        require(m.addProject(city, mine) && !m.checkRelocation(city, A, next, p -> true).isEmpty(),
                "bound mine left behind");
        require(m.removeProject(city, mine.projectId()) != null, "remove mine");
        require(m.checkRelocation(city, A, next, p -> true).isEmpty(), "valid move");
        UUID deputy = UUID.randomUUID();
        city.addMember(deputy, CityMember.Role.ADMIN);
        require(m.checkRelocation(city, deputy, next, p -> true).isEmpty(), "deputy preview");
        var plan = CityRelocation.Plan.ticket(city, next);
        m.beginRelocation(city, plan);
        require(!city.isPylonActive() && m.getClaimOwner(old) == city && m.getClaimOwner(side) == city
                && m.isPlotFree(next), "no early release or new reservation");
        m = CityManager.load(m.save(new CompoundTag(), null), null);
        city = m.getCity(id);
        require(!m.rebindPylon(city, dimension, target) && !m.rebindPylon(city, Level.NETHER.location(), target),
                "unbound placement bypassed ticket");
        require(!m.placeRelocation(city, A, B, dimension, target, p -> true, true).isEmpty(), "wrong token");
        require(!m.placeRelocation(city, B, plan.token(), dimension, target, p -> true, true).isEmpty(), "wrong owner");
        require(!m.placeRelocation(city, A, plan.token(), dimension, target.above().east(), p -> true, true).isEmpty(),
                "one block past destination");
        require(m.placeRelocation(city, A, plan.token(), dimension, target, p -> true, false).isEmpty()
                && !m.isDirty(), "preflight mutated city");
        var neighbor = m.createCity("Rival", B, target.east());
        require(!m.placeRelocation(city, A, plan.token(), dimension, target, p -> true, true).isEmpty()
                && m.getClaimOwner(edge) == neighbor && m.getClaimOwner(side) == city, "new neighbor not respected");
        require(m.removeCityByOwner(B) == neighbor, "remove neighbor");
        Estate estate = new Estate(UUID.randomUUID(), id, "Port", dimension, target.east(), 1, Set.of(edge));
        require(m.estates().reserve(estate, A) == EstateManager.Reservation.OK, "new reservation");
        require(!m.placeRelocation(city, A, plan.token(), dimension, target, p -> true, true).isEmpty(),
                "new estate not respected");
        require(m.placeRelocation(city, A, plan.token(), dimension, BlockPos.ZERO, p -> false, true).isEmpty()
                && city.isPylonActive() && m.interactionGrants(city).size() == 1, "cancel after conflict");
        require(m.estates().release(estate.id(), A), "free destination");
        var current = CityRelocation.Plan.ticket(city, next);
        m.beginRelocation(city, current);
        require(!m.placeRelocation(city, A, plan.token(), dimension, target, p -> true, true).isEmpty(),
                "old token accepted during later move");
        CityPlot other = old.offset(0, 1);
        require(!m.releasePlot(city, A, side).success() && !m.claimPlot(city, other, A).success(),
                "stale window edited the carried shape");
        require(m.purchasePlots(city, A, List.of(other), 2, 0, amount -> {
            throw new AssertionError("debited in transit");
        }) == CityClaimResult.NO_CITY, "purchase while in transit");
        var changed = m.save(new CompoundTag(), null);
        changed.getList("Cities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0)
                .getList("Claims", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(1).putInt("PlotX", -1);
        var edited = CityManager.load(changed, null);
        require(!edited.placeRelocation(edited.getCity(id), A, current.token(), dimension, target, p -> true, true).isEmpty(),
                "same count but edited shape");
        require(edited.rebindPylon(edited.getCity(id), dimension, BlockPos.ZERO)
                && edited.claimPlot(edited.getCity(id), other, A).success(), "ordinary replacement after lost ticket");
        Estate port = new Estate(UUID.randomUUID(), id, "Bay", dimension, new BlockPos(900, 60, 0), 1,
                Set.of(old.offset(18, 0)));
        require(m.estates().reserve(port, A) == EstateManager.Reservation.OK, "independent estate");
        m = CityManager.load(m.save(new CompoundTag(), null), null);
        city = m.getCity(id);
        city.setMemberRole(deputy, CityMember.Role.RESIDENT);
        require(!m.placeRelocation(city, deputy, current.token(), dimension, target, p -> true, true).isEmpty(),
                "demotion blocks placement with a valid ticket");
        city.setMemberRole(deputy, CityMember.Role.ADMIN);
        require(m.placeRelocation(city, deputy, current.token(), dimension, target, p -> true, true).isEmpty()
                && city.isOwner(A) && m.isDirty() && city.getPylonPos().equals(target) && city.isPylonActive(),
                "deputy commits after restart without changing owner");
        m = CityManager.load(m.save(new CompoundTag(), null), null);
        city = m.getCity(id);
        require(m.isPlotFree(old) && m.isPlotFree(side) && m.getClaimOwner(next) == city
                && m.getClaimOwner(edge) == city && m.claimedPlotCount() == 2, "index after move");
        require(m.interactionGrants(city).isEmpty() && m.allowsTransportAccess(city, B, BlockPos.ZERO, block),
                "static grants must be cleared without removing transport grants");
        require(port.equals(m.estates().byId(port.id())), "remote estate changed");
        m.markPylonRelocating(city);
        require(!m.placeRelocation(city, A, current.token(), dimension, target, p -> true, true).isEmpty(),
                "committed ticket replayed");
        require(m.rebindPylon(city, dimension, target), "normal placement after move");
    }

    private static void duplicatePylonRelocation() {
        CompoundTag input = new CompoundTag();
        ListTag cities = new ListTag();
        cities.add(cityRecord(A, 0, 0));
        cities.add(cityRecord(B, 1, 0, 1));
        input.put("Cities", cities);
        CityManager manager = CityManager.load(input, null);
        City second = manager.getCity(B);
        CityPlot shared = second.getPylonPlot();
        manager.markPylonRelocating(second);
        require(!manager.rebindPylon(second, Level.NETHER.location(), BlockPos.ZERO),
                "relocation would put a pylon outside the rebased claims");
        require(manager.removeCityByOwner(A) != null, "remove first owner");
        require(!manager.isPlotFree(shared), "unresolved pylon exposed as free land");
        Estate estate = new Estate(UUID.randomUUID(), B, "Port", shared.dimension(), BlockPos.ZERO, 1, Set.of(shared));
        require(manager.estates().reserve(estate, B) == EstateManager.Reservation.OCCUPIED, "reserved over pylon");
        require(manager.rebindPylon(second, shared.dimension(), new BlockPos(50, 64, 0)), "repair on own land");
        require(manager.isPlotFree(shared), "resolved conflict still blocks land");
        require(manager.estates().reserve(estate, B) == EstateManager.Reservation.OK, "freed plot cannot be reserved");
        require(CityManager.load(manager.save(new CompoundTag(), null), null).estates().at(shared).equals(estate),
                "resolved plot changed owner on reload");
    }

    private static CompoundTag cityRecord(UUID id, int pylonX, int... claims) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putUUID("Owner", id);
        tag.putString("Name", id.equals(A) ? "First" : "Second");
        tag.putInt("Level", 1);
        tag.putString("PylonDimension", Level.OVERWORLD.location().toString());
        tag.put("PylonPos", NbtUtils.writeBlockPos(new BlockPos(pylonX, 64, 0)));
        ListTag plots = new ListTag();
        for (int x : claims) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Dimension", Level.OVERWORLD.location().toString());
            entry.putInt("PlotX", x);
            entry.putInt("PlotZ", 0);
            plots.add(entry);
        }
        tag.put("Claims", plots);
        return tag;
    }

    private static void verifyRecovery(CompoundTag a, CompoundTag b, List<Integer> first,
                                       List<Integer> second, boolean repair) {
        for (boolean reverse : List.of(false, true)) {
            CompoundTag input = new CompoundTag();
            ListTag cities = new ListTag();
            cities.add(reverse ? b : a);
            cities.add(reverse ? a : b);
            input.put("Cities", cities);
            for (int pass = 0; pass < 2; pass++) {
                CityManager manager = CityManager.load(input, null);
                require(manager.cityCount() == 2, "lost a city");
                var seen = new HashSet<CityPlot>();
                for (City city : manager.getCities()) {
                    for (CityPlot claim : city.getClaimedPlots()) {
                        require(seen.add(claim), "two canonical owners for " + claim);
                        require(manager.getClaimOwner(claim) == city, "index disagrees at " + claim);
                        require(manager.getCityAt(claim.dimension(), claim.minX(), claim.minZ()) == city,
                                "block lookup disagrees at " + claim);
                    }
                    var expected = city.getId().equals(A) ? first : second;
                    var actual = city.getClaimedPlots().stream().filter(p -> p.plotZ() == 0)
                            .map(CityPlot::plotX).sorted().toList();
                    require(actual.equals(expected), city.getName() + " expected " + expected + ", got " + actual);
                }
                require(manager.claimedPlotCount() == seen.size(), "orphan index entry");
                require(manager.isDirty() == (repair && pass == 0), "repair should mark dirty exactly once");
                input = manager.save(new CompoundTag(), null);
            }
        }
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
