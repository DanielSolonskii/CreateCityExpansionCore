package com.example.examplemod.estate;

import com.example.examplemod.city.City;
import com.example.examplemod.city.CityBoundaryNetwork;
import com.example.examplemod.city.CityClaimResult;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityMember;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityProject;
import com.example.examplemod.city.CityProjectType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongPredicate;
import java.util.stream.IntStream;

import static com.example.examplemod.estate.EstateManager.Reservation.*;

/** Headless regression suite against the actual CityManager and its save format. */
public final class LandCoreCheck {
    private static final UUID MAYOR = new UUID(0, 41);
    private static final UUID NEIGHBOR = new UUID(0, 42);
    private static final CityPlot ORIGIN = new CityPlot(Level.OVERWORLD.location(), 0, 0);
    private static int checks;

    public static void main(String[] args) {
        invalidEstates();
        reservations();
        accessLifecycle();
        officeAccess();
        checks += EstateGovernmentCheck.run();
        estateHistory();
        renameHistory();
        limits();
        transactions();
        progression();
        releaseChecks();
        relocation();
        persistence();
        corruptData();
        System.out.println("PASS: " + checks + " Land Core checks");
    }

    private static void require(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static Estate fixture(UUID cityId, CityPlot anchor, int level, CityPlot... more) {
        Set<CityPlot> area = new HashSet<>(List.of(more));
        area.add(anchor);
        return new Estate(UUID.randomUUID(), cityId, "Восточный порт", anchor.dimension(),
                new BlockPos(anchor.minX(), 70, anchor.minZ()), level, area);
    }

    private static void expectInvalid(Runnable factory) {
        try {
            factory.run();
            throw new AssertionError("Invalid estate accepted");
        } catch (IllegalArgumentException expected) {
            checks++;
        }
    }

    private static void invalidEstates() {
        expectInvalid(() -> fixture(MAYOR, ORIGIN, 0));
        expectInvalid(() -> fixture(MAYOR, ORIGIN, 5));
        expectInvalid(() -> fixture(MAYOR, ORIGIN, 2, ORIGIN.offset(1, 1)));
        expectInvalid(() -> fixture(MAYOR, ORIGIN, 2, ORIGIN.offset(2, 0)));
        expectInvalid(() -> fixture(MAYOR, ORIGIN, 2, new CityPlot(Level.NETHER.location(), 1, 0)));
        expectInvalid(() -> fixture(MAYOR, ORIGIN.offset(Integer.MIN_VALUE, 0), 1));
        expectInvalid(() -> new Estate(MAYOR, MAYOR, "Missing office", ORIGIN.dimension(),
                BlockPos.ZERO, 1, Set.of(ORIGIN.offset(1, 0))));
        expectInvalid(() -> new Estate(MAYOR, MAYOR, " ", ORIGIN.dimension(), BlockPos.ZERO, 1, Set.of(ORIGIN)));
    }

    private static void reservations() {
        var m = new CityManager();
        var city = m.createCity("Home", MAYOR, BlockPos.ZERO);
        var other = m.createCity("Neighbor", NEIGHBOR, new BlockPos(150, 70, 0));
        var registry = m.estates();
        var first = ORIGIN.offset(1, 0);
        var last = ORIGIN.offset(2, 0);
        var remote = fixture(city.getId(), last, 1);
        m.setDirty(false);
        require(registry.reserve(fixture(NEIGHBOR, first, 1), MAYOR) == NO_CITY, "orphan");
        require(registry.reserve(remote, NEIGHBOR) == NO_PERMISSION, "wrong actor");
        require(registry.reserve(fixture(city.getId(), ORIGIN, 1), MAYOR) == OCCUPIED, "own capital");
        require(registry.reserve(fixture(city.getId(), last, 2, other.getPylonPlot()), MAYOR) == OCCUPIED,
                "one occupied plot rejects the whole reservation");
        require(!m.isDirty() && m.isPlotFree(last) && !registry.hasEstates(city.getId()), "no partial reservation");
        require(registry.reserve(remote, MAYOR) == OK && m.isDirty(), "valid reservation");
        m.setDirty(false);
        require(registry.reserve(remote, MAYOR) == DUPLICATE, "replay");
        require(registry.reserve(fixture(other.getId(), last, 1), NEIGHBOR) == OCCUPIED, "another estate");
        require(m.createCity("Third", UUID.randomUUID(), remote.office()) == null, "pylon blocked");
        require(m.purchasePlots(city, MAYOR, List.of(first, last), 1, 0, price -> {
            throw new AssertionError("Charge called for conflicting plot");
        }) == CityClaimResult.OWNED_BY_OTHER_CITY, "reject entire purchase");
        require(m.claimPlot(other, last, NEIGHBOR) == CityClaimResult.OWNED_BY_OTHER_CITY, "reject single claim");
        require(m.isPlotFree(first) && !m.isPlotFree(last) && m.claimedPlotCount() == 2, "independent counts");
        require(m.getClaimOwner(last) == null && m.getCityAt(last.dimension(), remote.office()) == null,
                "estate protection does not turn a remote plot into a core claim");
        require(m.getClaimOwner(ORIGIN) == city && m.allowsTerritoryAction(city, MAYOR, true)
                && !m.allowsTerritoryAction(city, NEIGHBOR, true), "unchanged city permissions");
        require(m.removeCityByOwner(MAYOR) == null && m.removeCityByPylon(BlockPos.ZERO) == null, "no orphaning");
        require(!registry.release(remote.id(), NEIGHBOR) && !m.isDirty(), "failed actions are side-effect free");
        require(registry.release(remote.id(), MAYOR) && m.isDirty() && m.isPlotFree(last), "release frees index");
        require(!registry.release(remote.id(), MAYOR) && registry.byId(remote.id()) == null, "repeated release");
        require(m.claimPlot(other, last, NEIGHBOR) == CityClaimResult.CLAIMED, "released plot reusable");
        require(m.removeCityByOwner(MAYOR) == city && m.getClaimOwner(last) == other, "normal city removal");
    }

    private static void accessLifecycle() {
        CityManager manager = new CityManager();
        City city = manager.createCity("Home", MAYOR, BlockPos.ZERO);
        UUID id = city.getId();
        var core = city.getPylonPlot();
        var dim = Level.NETHER.location();
        CityPlot anchor = new CityPlot(dim, core.plotX(), core.plotZ());
        var estate = fixture(id, anchor, 1);
        BlockPos pos = estate.office();
        var chest = net.minecraft.resources.ResourceLocation.parse("minecraft:chest");
        var lever = net.minecraft.resources.ResourceLocation.parse("minecraft:lever");
        manager.addInteractionGrant(city, core.dimension(), pos, chest);
        require(manager.territoryAt(dim, pos).isWilderness(), "same XYZ is wild before foreign-dimension purchase");
        require(manager.estates().reserve(estate, MAYOR) == OK, "same XYZ can be owned in different dimensions");
        require(manager.getProtectionCityAt(anchor) == city && manager.getClaimOwner(anchor) == null,
                "protection index and core ownership are separate");
        require(!manager.allowsInteraction(city, dim, pos, chest), "no overworld grant in nether");
        manager.addInteractionGrant(city, dim, pos, lever);
        require(manager.interactionGrants(city).size() == 2, "independent grant keys");
        manager = CityManager.load(manager.save(new CompoundTag(), null), null);
        city = manager.getCity(id);
        require(manager.allowsInteraction(city, core.dimension(), pos, chest)
                && manager.allowsInteraction(city, dim, pos, lever), "two dimension-specific grants persist together");
        var land = manager.territoryAt(dim, pos);
        require(land.estate().id().equals(estate.id()) && land.city() == city, "restored canonical owner");
        require(manager.territoryAt(core).estate() == null && manager.getProtectionCityAt(core) == city, "core unchanged");
        require(manager.getProtectionCityAt(dim, pos.atY(-54)) == city
                && manager.getProtectionCityAt(dim, pos.atY(300)) == city, "protection covers full column");
        require(manager.territoryAt(dim, pos.west()).isWilderness(), "negative adjacent plot is free");
        var ally = manager.createCity("Ally", NEIGHBOR, new BlockPos(-400, 0, 0));
        require(!land.allows(manager, NEIGHBOR, false) && !land.allows(manager, NEIGHBOR, true), "guest denied");
        manager.setTrusted(id, ally.getId(), true);
        manager.setTrusted(ally.getId(), id, true);
        require(!land.allows(manager, NEIGHBOR, true), "trust alone is not territory access");
        manager.setTerritoryAccess(id, ally.getId(), MAYOR, true);
        require(land.allows(manager, NEIGHBOR, true) && land.allows(manager, NEIGHBOR, false), "explicit access");
        require(!manager.territoryAt(ally.getPylonPlot()).allows(manager, MAYOR, false), "grant is directional");
        manager.setTerritoryAccess(id, ally.getId(), MAYOR, false);
        require(!land.allows(manager, NEIGHBOR, false), "grant revoked without a reload");
        var player = new UUID(0, 84);
        for (CityMember.Role role : List.of(CityMember.Role.RESIDENT, CityMember.Role.BUILDER,
                CityMember.Role.ENGINEER, CityMember.Role.ADMIN, CityMember.Role.TREASURER)) {
            city.addMember(player, role);
            require(land.allows(manager, player, false) && land.allows(manager, player, true) == city.canBuild(player),
                    "estate role matches core " + role);
            city.removeMember(player);
            require(!land.allows(manager, player, false), "leaving revokes " + role);
        }
        var views = CityBoundaryNetwork.nearbyViews(manager, dim, pos, NEIGHBOR);
        require(views.size() == 1 && views.getFirst().id().equals(estate.id()) && !views.getFirst().canBuild()
                && views.getFirst().name().contains(estate.name()), "estate hint and guest boundaries in another dimension");
        var details = views.getFirst().estate();
        require(details != null && details.cityName().equals(land.city().getName()) && details.level() == estate.level()
                && details.office() == null, "local hint carries identity but no unverified desk position");
        require(CityBoundaryNetwork.nearbyViews(manager, dim, pos, MAYOR).getFirst().canBuild(), "mayor boundary access");
        require(CityBoundaryNetwork.nearbyViews(manager, dim, pos.offset(800, 0, 0), MAYOR).isEmpty(), "local boundaries only");
        manager.onBlockChanged(dim, pos, lever, chest);
        require(!manager.allowsInteraction(city, dim, pos, lever) && manager.allowsInteraction(city, core.dimension(), pos, chest),
                "block replacement revokes only the matching world");
        manager.addInteractionGrant(city, dim, pos, lever);
        require(manager.estates().release(estate.id(), MAYOR) && manager.territoryAt(anchor).isWilderness(),
                "closing drops protection");
        require(manager.estates().reserve(estate, MAYOR) == OK && !manager.allowsInteraction(city, dim, pos, lever),
                "re-founding does not resurrect access");
        require(manager.interactionGrants(city).size() == 1 && manager.allowsInteraction(city, core.dimension(), pos, chest),
                "coincident core grant survives closing");
    }

    private static void officeAccess() {
        CityManager m = new CityManager();
        City city = m.createCity("Home", MAYOR, BlockPos.ZERO);
        city.setLevel(2);
        UUID id = city.getId();
        UUID admin = new UUID(0, 211), steward = new UUID(0, 212), worker = new UUID(0, 213);
        city.addMember(admin, CityMember.Role.ADMIN);
        city.addMember(steward);
        city.addMember(worker);
        var reg = m.estates();
        var anchor = ORIGIN.offset(-10, -5);
        var edge = anchor.offset(1, 0);
        var first = fixture(id, anchor, 2, edge);
        var other = fixture(id, ORIGIN.offset(10, -5), 1);
        require(reg.reserve(first, MAYOR) == OK && reg.reserve(other, MAYOR) == OK, "two estates in one city");
        m.setDirty(false);
        require(reg.access(first.id()).equals(EstateAccess.EMPTY), "legacy default access");
        var desk = new BlockPos.MutableBlockPos(anchor.centerX(), 75, anchor.centerZ());
        require(!reg.bindOffice(first, worker, desk)
                && !reg.bindOffice(first, admin, new BlockPos(edge.centerX(), 77, edge.centerZ())),
                "office stays within its founding plot");
        require(reg.bindOffice(first, admin, first.office()) && reg.byId(first.id()) == first && !m.isDirty(),
                "opening an existing desk preserves pending purchase identity");
        require(reg.bindOffice(first, admin, desk) && m.isDirty(), "city administration can bind the physical desk");
        var estate = reg.byId(first.id());
        var pos = desk.immutable();
        desk.set(0, 0, 0);
        require(reg.at(anchor) == estate && reg.at(edge) == estate && estate.office().equals(pos)
                && estate.plots().equals(first.plots()) && !reg.bindOffice(first, MAYOR, first.office()),
                "desk placement refreshes every index and rejects stale records");
        m.setDirty(false);
        require(!reg.updateAccess(first, MAYOR, steward, "STEWARD").isEmpty()
                && !reg.updateAccess(estate, worker, worker, "STEWARD").isEmpty()
                && !reg.updateAccess(estate, MAYOR, NEIGHBOR, "STEWARD").isEmpty()
                && !reg.updateAccess(estate, MAYOR, admin, "STEWARD").isEmpty()
                && !reg.updateAccess(estate, MAYOR, worker, "UNKNOWN").isEmpty() && !m.isDirty(),
                "stale and unauthorised requests are rejected without writes");
        require(reg.updateAccess(estate, admin, steward, "STEWARD").isEmpty() && m.isDirty(),
                "admin appoints a resident");
        require(m.territoryAt(anchor).allows(m, steward, true) && m.territoryAt(edge).allows(m, steward, true)
                && !m.territoryAt(ORIGIN).allows(m, steward, true)
                && !m.territoryAt(other.dimension(), other.office()).allows(m, steward, true)
                && !city.isAdmin(steward) && !city.canBuild(steward), "steward rights are local");
        require(!reg.updateAccess(estate, steward, worker, "STEWARD").isEmpty()
                && !reg.updateAccess(estate, steward, steward, "DISMISS").isEmpty()
                && !reg.updateAccess(estate, steward, steward, "BUILD").isEmpty()
                && !reg.updateAccess(estate, steward, MAYOR, "REVOKE").isEmpty()
                && !reg.updateAccess(other, steward, worker, "BUILD").isEmpty()
                && !reg.updateAccess(estate, steward, NEIGHBOR, "BUILD").isEmpty(),
                "no self-promotion, delegation to outsiders, editing other estates or removing base permissions");
        require(reg.updateAccess(estate, steward, worker, "BUILD").isEmpty()
                && m.territoryAt(edge).allows(m, worker, true) && !city.canBuild(worker), "grant one local build permit");
        m.setDirty(false);
        require(reg.updateAccess(estate, steward, worker, "BUILD").isEmpty() && !m.isDirty(),
                "repeating a grant is idempotent");
        require(!reg.transact(city, steward, estate.id(), "", estate.dimension(), pos, List.of(edge),
                true, amount -> { throw new AssertionError("unauthorised debit"); }).isEmpty(),
                "delegation cannot release land");
        var save = m.save(new CompoundTag(), null);
        m = CityManager.load(save, null);
        reg = m.estates();
        city = m.getCity(id);
        estate = reg.byId(first.id());
        require(!m.isDirty() && estate.office().equals(pos)
                && reg.access(estate.id()).equals(new EstateAccess(steward, Set.of(worker)))
                && m.territoryAt(anchor).allows(m, worker, true) && !m.territoryAt(ORIGIN).allows(m, worker, true),
                "office and roles persisted without changing the capital");
        require(reg.updateAccess(estate, steward, worker, "REVOKE").isEmpty()
                && !m.territoryAt(edge).allows(m, worker, true) && m.territoryAt(edge).allows(m, worker, false),
                "revoke local building without changing resident interactions");
        require(reg.updateAccess(estate, steward, worker, "BUILD").isEmpty()
                && reg.updateAccess(estate, MAYOR, worker, "STEWARD").isEmpty()
                && !reg.access(estate.id()).builders().contains(worker)
                && !reg.updateAccess(estate, MAYOR, steward, "DISMISS").isEmpty()
                && !reg.updateAccess(estate, steward, worker, "REVOKE").isEmpty()
                && !m.territoryAt(edge).allows(m, steward, true), "replacing steward invalidates previous authority");
        require(reg.updateAccess(estate, admin, worker, "DISMISS").isEmpty()
                && !m.territoryAt(anchor).allows(m, worker, true), "dismissal does not revive prior builder grant");
        require(reg.updateAccess(estate, MAYOR, steward, "STEWARD").isEmpty()
                && reg.updateAccess(estate, steward, worker, "BUILD").isEmpty()
                && reg.updateAccess(reg.byId(other.id()), admin, worker, "STEWARD").isEmpty(), "departure fixture");
        m.setDirty(false);
        city.removeMember(steward);
        city.removeMember(worker);
        city.addMember(steward);
        city.addMember(worker);
        require(m.isDirty() && reg.access(estate.id()).equals(EstateAccess.EMPTY)
                && reg.access(other.id()).equals(EstateAccess.EMPTY)
                && !m.territoryAt(anchor).allows(m, worker, true) && !m.territoryAt(anchor).allows(m, steward, true),
                "leaving and rejoining before saving removes all local roles");
        require(reg.updateAccess(estate, MAYOR, worker, "STEWARD").isEmpty()
                && reg.release(estate.id(), MAYOR) && reg.reserve(estate, MAYOR) == OK
                && reg.access(estate.id()).equals(EstateAccess.EMPTY), "closure clears access even if an ID is reused");
    }

    private static void estateHistory() {
        var m = new CityManager();
        var city = m.createCity("Home", MAYOR, BlockPos.ZERO);
        addProject(city, 1);
        var reg = m.estates();
        var anchor = ORIGIN.offset(10, -5);
        var desk = new BlockPos(anchor.centerX(), 70, anchor.centerZ());
        var dim = anchor.dimension();
        require(reg.transact(city, MAYOR, null, "Порт", dim, desk, List.of(anchor), false, v -> v == 250).isEmpty(),
                "history foundation");
        UUID id = reg.at(anchor).id();
        var found = reg.history(id);
        var event = found.getFirst();
        require(found.size() == 1 && event.timestamp() > 0 && event.actor().equals(MAYOR)
                && event.action().equals("FOUND") && event.plots() == 1 && event.cost() == 250 && event.subject() == null,
                "one committed plot and its actual debit");
        var additions = List.of(anchor.offset(1, 0), anchor.offset(2, 0));
        require(reg.transact(city, MAYOR, id, null, dim, null, additions, false, null).isEmpty()
                && !reg.transact(city, MAYOR, id, null, dim, null, additions, false, v -> false).isEmpty()
                && reg.history(id).equals(found), "previews and failed payment cannot append entries");
        require(reg.transact(city, MAYOR, id, null, dim, null, additions, false, v -> v == 650).isEmpty(),
                "purchase and level change");
        var growth = reg.history(id).getFirst();
        require(growth.action().equals("GROW") && growth.plots() == 2 && growth.cost() == 650 && found.size() == 1,
                "a whole batch is one event, prior snapshots do not change");
        var edge = List.of(anchor.offset(3, 0));
        require(reg.transact(city, MAYOR, id, null, dim, null, edge, false, v -> v == 400).isEmpty()
                && reg.transact(city, MAYOR, id, null, dim, null, edge, true, v -> v == 0).isEmpty(),
                "expansion and release");
        var estate = reg.byId(id);
        require(reg.bindOffice(estate, MAYOR, desk) && reg.history(id).size() == 4
                && reg.bindOffice(estate, MAYOR, desk.east()), "only relocation produces an entry");
        estate = reg.byId(id);
        var steward = new UUID(0, 331);
        var worker = new UUID(0, 332);
        city.addMember(steward);
        city.addMember(worker);
        require(reg.updateAccess(estate, MAYOR, steward, "STEWARD").isEmpty()
                && reg.updateAccess(estate, steward, worker, "BUILD").isEmpty()
                && reg.updateAccess(estate, steward, worker, "BUILD").isEmpty()
                && !reg.updateAccess(estate, worker, steward, "REVOKE").isEmpty(),
                "repeated or disallowed access requests");
        var changed = reg.history(id);
        require(changed.stream().map(EstateEvent::action).toList().equals(
                List.of("BUILD", "STEWARD", "BIND", "RELEASE", "EXPAND", "GROW", "FOUND"))
                && changed.getFirst().actor().equals(steward) && changed.getFirst().subject().equals(worker)
                && changed.get(3).cost() == 0 && changed.get(4).cost() == 400, "newest first with grant target and prices");
        var saved = m.save(new CompoundTag(), null);
        var restored = CityManager.load(saved, null);
        require(!restored.isDirty() && restored.estates().history(id).equals(changed),
                "loading does not replay events");
        var entry = saved.getCompound(EstateManager.KEY).getList("Entries", Tag.TAG_COMPOUND).getCompound(0);
        var journal = entry.getList("History", Tag.TAG_COMPOUND);
        journal.getCompound(0).putIntArray("Subject", new int[]{1, 2});
        journal.getCompound(1).putString("Action", "UNKNOWN");
        journal.getCompound(2).putLong("Cost", -1);
        restored = CityManager.load(saved, null);
        require(restored.estates().available() && restored.estates().history(id).equals(changed.subList(3, changed.size()))
                && restored.territoryAt(anchor).allows(restored, worker, true), "damaged events cannot erase rights or adjacent entries");
        entry.putString("History", "invalid");
        restored = CityManager.load(saved, null);
        require(restored.estates().available() && restored.estates().history(id).isEmpty()
                && restored.estates().byId(id).equals(estate), "invalid optional journal ignored");
        entry.remove("History");
        require(CityManager.load(saved, null).estates().history(id).isEmpty(), "no invented history for legacy records");
        require(reg.updateAccess(estate, steward, worker, "REVOKE").isEmpty()
                && reg.updateAccess(estate, MAYOR, steward, "DISMISS").isEmpty()
                && reg.updateAccess(estate, MAYOR, worker, "BUILD").isEmpty(), "revocation and fresh permit");
        city.removeMember(worker);
        require(reg.history(id).stream().limit(4).map(EstateEvent::action).toList().equals(
                List.of("LEAVE", "BUILD", "DISMISS", "REVOKE")), "one departure event for one revoked local role");
    }

    private static void renameHistory() {
        var m = new CityManager();
        var city = m.createCity("Home", MAYOR, BlockPos.ZERO);
        city.setLevel(2);
        UUID admin = new UUID(0, 451), worker = new UUID(0, 452);
        city.addMember(admin, CityMember.Role.ADMIN);
        city.addMember(worker);
        var reg = m.estates();
        var anchor = ORIGIN.offset(20, 1);
        var edge = anchor.offset(1, 0);
        var first = fixture(city.getId(), anchor, 2, edge);
        var other = new Estate(UUID.randomUUID(), city.getId(), "Верфь", anchor.dimension(),
                new BlockPos(900, 70, 50), 1, Set.of(ORIGIN.offset(18, 1)));
        require(reg.reserve(first, MAYOR) == OK && reg.reserve(other, MAYOR) == OK
                && reg.updateAccess(first, MAYOR, worker, "STEWARD").isEmpty(), "two names and an existing steward");
        UUID id = first.id();
        m.setDirty(false);
        require(!reg.rename(first, worker, "Залив").isEmpty() && !reg.rename(first, MAYOR, " верфь ").isEmpty()
                && !reg.rename(first, MAYOR, " ").isEmpty() && !reg.rename(first, MAYOR, "§4Порт").isEmpty()
                && !reg.rename(first, MAYOR, "а".repeat(49)).isEmpty()
                && reg.rename(first, MAYOR, " Восточный порт ").isEmpty() && !m.isDirty()
                && reg.history(id).size() == 1 && reg.byId(id) == first, "rejected names and no-op leave the snapshot intact");
        require(reg.rename(first, admin, "  Залив  ").isEmpty() && m.isDirty() && reg.at(edge) == reg.at(anchor)
                && reg.at(edge).name().equals("Залив") && reg.at(edge).office().equals(first.office())
                && reg.access(id).steward().equals(worker) && reg.history(id).getFirst().actor().equals(admin)
                && reg.history(id).getFirst().action().equals("RENAME") && !reg.rename(first, MAYOR, "Старый").isEmpty(),
                "authorised rename updates the entire index and invalidates the old estate snapshot");
        for (int i = 0; i < 21; i++) require(reg.rename(reg.byId(id), MAYOR, "Порт " + i).isEmpty(), "rename history");
        var saved = CityManager.load(m.save(new CompoundTag(), null), null).estates();
        require(saved.history(id).size() == 20 && saved.history(id).equals(reg.history(id))
                && saved.history(id).stream().allMatch(e -> e.actor().equals(MAYOR) && e.action().equals("RENAME"))
                && saved.at(edge).name().equals("Порт 20") && saved.history(other.id()).isEmpty(), "per-estate history cap");
        require(saved.release(id, MAYOR) && saved.history(id).isEmpty() && saved.access(id).equals(EstateAccess.EMPTY)
                && saved.byId(other.id()) != null, "closing clears history alongside local rights");
    }

    private static void limits() {
        require(!EstateLimits.validSteps(List.of(1, 3, 2), 3, 0, 100), "descending config");
        require(!EstateLimits.validSteps(List.of(1, 3), 3, 0, 100), "short config");
        require(!EstateLimits.validSteps(List.of(1, 2, 101), 3, 0, 100), "excessive config");
        var m = new CityManager();
        var city = m.createCity("Home", MAYOR, BlockPos.ZERO);
        var id = city.getId();
        var reg = m.estates();
        var p = ORIGIN.offset(10, 0);
        require(reg.reserve(fixture(id, p, 1, p.offset(1, 0)), MAYOR) == LIMIT_REACHED, "plot limit");
        require(reg.reserve(fixture(id, p, 3), MAYOR) == LIMIT_REACHED, "estate level limit");
        require(reg.reserve(fixture(id, p, 2, p.offset(1, 0)), MAYOR) == OK, "city level 1");
        require(reg.reserve(fixture(id, p.offset(0, 1), 1), MAYOR) == LIMIT_REACHED, "city slot limit");
        city.setLevel(2);
        require(reg.reserve(fixture(id, p.offset(0, 1), 3), MAYOR) == OK, "city level 2");
        city.setLevel(3);
        require(reg.reserve(fixture(id, p.offset(0, 2), 4), MAYOR) == OK, "city level 3");
        city.setLevel(1);
        var restored = CityManager.load(m.save(new CompoundTag(), null), null);
        require(restored.estates().available() && restored.estates().at(p.offset(0, 2)).level() == 4,
                "lower limits do not erase holdings");
        require(restored.estates().reserve(fixture(id, p.offset(0, 3), 1), MAYOR) == LIMIT_REACHED,
                "restored count enforced");
    }

    private static void transactions() {
        var m = new CityManager();
        var city = m.createCity("Home", MAYOR, BlockPos.ZERO);
        var other = m.createCity("Other", NEIGHBOR, new BlockPos(250, 70, 0));
        var reg = m.estates();
        var dim = Level.NETHER.location();
        var office = new BlockPos(-1, 69, -51);
        var anchor = CityPlot.at(dim, office);
        var seed = List.of(anchor);
        var next = anchor.offset(1, 0);
        var nextPos = new BlockPos(next.minX(), 69, next.minZ());
        var charges = new ArrayList<Long>();
        LongPredicate reject = cost -> { throw new AssertionError("Unexpected debit " + cost); };
        expectInvalid(() -> reg.price(city, 0));
        expectInvalid(() -> reg.price(city, 101));
        require(EstateLimits.cost(Integer.MAX_VALUE, 100) == 25_000L + 50L * (100L * Integer.MAX_VALUE + 4_950),
                "price arithmetic must stay in long");
        m.setDirty(false);
        require(reg.slots(city) == 1 && reg.price(city, 1) == 250L, "initial slots and price");
        require(reg.transact(city, MAYOR, null, "Порт", dim, office, seed, false, null).isEmpty(), "preview");
        require(!reg.transact(city, NEIGHBOR, null, "Порт", dim, office, seed, false, reject).isEmpty(), "permission");
        require(!reg.transact(city, MAYOR, null, "Порт", dim, office, List.of(next), false, reject).isEmpty(),
                "office and seed must match");
        require(!reg.transact(city, MAYOR, null, "Порт", dim, office, List.of(anchor, next), false, reject).isEmpty(),
                "no initial bonus plots");
        require(!reg.transact(city, MAYOR, null, "§4Порт", dim, office, seed, false, reject).isEmpty(), "invalid name");
        require(!reg.transact(city, MAYOR, null, "Порт", dim, office, seed, false, cost -> {
            charges.add(cost);
            return false;
        }).isEmpty(), "unfunded registration");
        require(!m.isDirty() && m.isPlotFree(anchor) && charges.equals(List.of(250L)), "preview and failures are atomic");
        require(reg.transact(city, MAYOR, null, " Порт ", dim, office, seed, false, charges::add).isEmpty(), "found");
        var first = reg.at(anchor);
        require(first.name().equals("Порт") && first.level() == 1 && first.office().equals(office), "canonical office");
        require(m.isDirty() && !m.isPlotFree(anchor) && m.getClaimOwner(anchor) == null
                && m.getProtectionCityAt(anchor) == city, "paid protection without extra city claims");
        require(reg.list(city.getId()).equals(List.of(first)) && reg.list(other.getId()).isEmpty(), "city filter");
        require(reg.price(city, 2) == 650 && reg.price(other, 1) == 250, "price scoped to city");
        m.setDirty(false);
        require(!reg.transact(city, MAYOR, null, "Двор", dim, nextPos, List.of(next), false, reject).isEmpty(), "slots");
        city.setLevel(2);
        require(!reg.transact(city, MAYOR, null, " порт ", dim, nextPos, List.of(next), false, reject).isEmpty(),
                "duplicate name");
        require(!reg.transact(other, NEIGHBOR, first.id(), null, dim, null, List.of(next), false, reject).isEmpty(),
                "cannot modify another city's estate");
        require(!reg.transact(other, NEIGHBOR, null, "Порт", dim, office, seed, false, reject).isEmpty(),
                "overlap across cities");
        require(!m.isDirty() && reg.slots(city) == 2, "rejected requests do not mutate saved data");
        require(reg.transact(city, MAYOR, null, "Двор", dim, nextPos, List.of(next), false, charges::add).isEmpty(),
                "second foundation");
        require(charges.equals(List.of(250L, 250L, 300L)) && reg.price(city, 1) == 350,
                "opening another estate cannot reset price");
        var restored = CityManager.load(m.save(new CompoundTag(), null), null);
        require(restored.estates().list(city.getId()).equals(reg.list(city.getId())), "persisted paid reservations");
        require(!restored.estates().transact(city, MAYOR, first.id(), null, dim, null, List.of(next), false, reject)
                .isEmpty(), "reject stale city reference");
    }

    private static void addProject(City city, int x) {
        require(city.addProject(new CityProject(UUID.randomUUID(), city.getId(), CityProjectType.INDUSTRIAL_MINE,
                ORIGIN.dimension(), new BlockPos(x, 68, 0), MAYOR, ORIGIN.dimension(), ORIGIN.dimension(), 1.0)),
                "register mine");
    }

    private static void progression() {
        var m = new CityManager();
        var city = m.createCity("Home", MAYOR, BlockPos.ZERO);
        var reg = m.estates();
        var dim = ORIGIN.dimension();
        var anchor = ORIGIN.offset(-30, 0);
        var office = new BlockPos(anchor.minX(), 70, 0);
        CityPlot side = anchor.offset(1, 0), end = anchor.offset(2, 0);
        LongPredicate reject = cost -> { throw new AssertionError("Unexpected debit " + cost); };
        require(reg.transact(city, MAYOR, null, "Рудник", dim, office, List.of(anchor), false, p -> p == 250)
                .isEmpty(), "found at level I");
        UUID id = reg.at(anchor).id();
        require(reg.capacity(city, reg.byId(id)) == 1 && !reg.growthHint(city, reg.byId(id)).isBlank(),
                "explain locked level");
        require(!reg.transact(city, MAYOR, id, null, dim, null, List.of(side), false, reject).isEmpty(),
                "payment alone cannot unlock growth");
        for (int i = 1; i < 5; i++) {
            require(m.claimPlot(city, ORIGIN.offset(i, 0), MAYOR) == CityClaimResult.CLAIMED, "city growth");
        }
        require(reg.capacity(city, reg.byId(id)) == 5, "non-industrial alternative for II");
        m.setDirty(false);
        for (var invalid : List.of(List.of(side, side), List.of(end), List.of(anchor.offset(1, 1)),
                List.of(side, ORIGIN), List.of(new CityPlot(Level.NETHER.location(), side.plotX(), 0)))) {
            require(!reg.transact(city, MAYOR, id, null, dim, null, invalid, false, reject).isEmpty(), "invalid batch");
        }
        var batch = List.of(end, side);
        require(reg.transact(city, MAYOR, id, null, dim, null, batch, false, null).isEmpty(), "unordered preview");
        require(!reg.transact(city, MAYOR, id, null, dim, null, batch, false, cost -> false).isEmpty(),
                "insufficient funds");
        require(!m.isDirty() && reg.byId(id).level() == 1 && m.isPlotFree(side) && m.isPlotFree(end),
                "no partial allocation, level change or dirty flag");
        var charges = new ArrayList<Long>();
        require(reg.transact(city, MAYOR, id, "Замена", dim, BlockPos.ZERO, batch, false, charges::add).isEmpty(),
                "batch growth");
        require(charges.equals(List.of(650L)) && reg.byId(id).level() == 2 && reg.byId(id).office().equals(office)
                && reg.byId(id).name().equals("Рудник"), "one debit, original identity");
        require(reg.at(anchor) == reg.at(side) && reg.at(side) == reg.at(end) && reg.at(side) == reg.byId(id),
                "all cells point at the replacement");
        require(!reg.transact(city, MAYOR, id, null, dim, null, batch, false, reject).isEmpty(), "no replay");
        addProject(city, 1);
        addProject(city, 2);
        city.setLevel(2);
        require(reg.capacity(city, reg.byId(id)) == 5, "projects cannot skip area milestones");
        require(reg.transact(city, MAYOR, id, null, dim, null, List.of(anchor.offset(3, 0), anchor.offset(4, 0)),
                false, p -> p == 850).isEmpty(), "finish previous tier");
        city.setLevel(1);
        require(reg.capacity(city, reg.byId(id)) == 5, "city level cap");
        city.setLevel(2);
        require(reg.capacity(city, reg.byId(id)) == 12, "mines unlock III");
        var seven = IntStream.range(5, 12).mapToObj(i -> anchor.offset(i, 0)).toList();
        require(reg.transact(city, MAYOR, id, null, dim, null, seven, false, p -> p == 4550).isEmpty(),
                "reach twelve");
        city.setLevel(3);
        require(reg.capacity(city, reg.byId(id)) == 12, "still needs third achievement");
        addProject(city, 3);
        require(reg.capacity(city, reg.byId(id)) == 25, "unlock IV");
        var thirteen = IntStream.range(12, 25).mapToObj(i -> anchor.offset(i, 0)).toList();
        require(reg.transact(city, MAYOR, id, null, dim, null, thirteen, false, p -> p == 14_950).isEmpty(),
                "reach twenty-five");
        var restored = CityManager.load(m.save(new CompoundTag(), null), null);
        var loaded = restored.estates().byId(id);
        require(loaded.level() == 4 && loaded.plots().size() == 25 && loaded.equals(reg.byId(id)), "growth persisted");
        require(loaded.plots().stream().allMatch(p -> restored.estates().at(p) == loaded
                && restored.getClaimOwner(p) == null && !restored.isPlotFree(p)), "all expanded plots indexed");
        require(restored.claimedPlotCount() == 5 && restored.estates().price(restored.getCity(city.getId()), 1) == 1500,
                "city claims and estate pricing remain separate");
    }

    private static void releaseChecks() {
        var m = new CityManager();
        var city = m.createCity("Home", MAYOR, BlockPos.ZERO);
        var reg = m.estates();
        city.addMember(NEIGHBOR, CityMember.Role.ADMIN);
        var dim = ORIGIN.dimension();
        CityPlot anchor = ORIGIN.offset(10, 0), side = anchor.offset(1, 0), edge = anchor.offset(2, 0);
        var estate = fixture(city.getId(), anchor, 2, side, edge);
        require(reg.reserve(estate, MAYOR) == OK, "release fixture");
        var id = estate.id();
        var block = net.minecraft.resources.ResourceLocation.parse("minecraft:lever");
        var gate = new BlockPos(edge.minX(), 64, edge.minZ());
        m.addInteractionGrant(city, dim, gate, block);
        LongPredicate reject = cost -> { throw new AssertionError("Unexpected debit " + cost); };
        m.setDirty(false);
        for (var invalid : List.of(List.of(anchor), List.of(side), List.of(side, edge), List.of(ORIGIN))) {
            require(!reg.transact(city, MAYOR, id, null, dim, null, invalid, true, reject).isEmpty(), "invalid release");
        }
        require(reg.transact(city, NEIGHBOR, id, null, dim, null, List.of(edge), true, null).isEmpty(),
                "deputy previews release");
        require(!m.isDirty() && reg.at(edge) == estate, "release preview has no side effects");
        require(m.allowsInteraction(city, dim, gate, block), "preview does not revoke a grant");
        var charges = new ArrayList<Long>();
        require(reg.transact(city, NEIGHBOR, id, null, dim, null, List.of(edge), true, charges::add).isEmpty(),
                "deputy releases edge");
        require(charges.equals(List.of(0L)) && m.isDirty() && m.isPlotFree(edge) && reg.at(anchor) == reg.at(side)
                && reg.at(anchor).level() == 2 && reg.at(anchor).plots().size() == 2, "no refund or downgrade");
        var restored = CityManager.load(m.save(new CompoundTag(), null), null);
        require(restored.isPlotFree(edge) && restored.estates().byId(id).equals(reg.byId(id)), "release persisted");
        var savedCity = restored.getCity(city.getId());
        require(restored.estates().transact(savedCity, NEIGHBOR, id, null, dim, null, List.of(side), true,
                cost -> cost == 0).isEmpty(), "deputy can release the last plot around the office");
        savedCity.setMemberRole(NEIGHBOR, CityMember.Role.RESIDENT);
        require(!restored.estates().release(id, NEIGHBOR), "demotion immediately prevents closure");
        savedCity.setMemberRole(NEIGHBOR, CityMember.Role.ADMIN);
        require(restored.estates().release(id, NEIGHBOR) && restored.isPlotFree(anchor), "deputy closes the office");
        require(reg.transact(city, NEIGHBOR, id, null, dim, null, List.of(edge), false, p -> p == 350).isEmpty(),
                "admin may buy back released plot at current price");
        require(!m.allowsInteraction(city, dim, gate, block), "rebuy cannot restore a revoked public block");
    }

    private static void relocation() {
        var m = new CityManager();
        var city = m.createCity("Home", MAYOR, BlockPos.ZERO);
        var side = ORIGIN.offset(1, 0);
        require(m.claimPlot(city, side, MAYOR) == CityClaimResult.CLAIMED, "adjacent city plot");
        var nether = new CityPlot(Level.NETHER.location(), 1, 0);
        var estate = fixture(city.getId(), nether, 1);
        require(m.estates().reserve(estate, MAYOR) == OK, "same grid coordinates in another dimension");
        m.markPylonRelocating(city);
        require(!m.rebindPylon(city, nether.dimension(), BlockPos.ZERO), "non-pylon cell would overlap");
        require(m.getClaimOwner(side) == city && m.getClaimOwner(ORIGIN) == city
                && m.isPlotFree(nether.offset(-1, 0)), "no partial move");
        require(m.rebindPylon(city, nether.dimension(), new BlockPos(-500, 60, 0)), "unrelated relocation");
        require(m.isPlotFree(ORIGIN) && m.isPlotFree(side) && m.estates().at(nether) == estate,
                "estate stays at its absolute coordinates");
    }

    private static void persistence() {
        var m = new CityManager();
        var id = m.createCity("Home", MAYOR, BlockPos.ZERO).getId();
        var legacy = m.save(new CompoundTag(), null);
        require(!legacy.contains(EstateManager.KEY), "no extra tag in old-style save");
        m = CityManager.load(legacy, null);
        require(m.estates().available() && !m.estates().hasEstates(id), "legacy save");
        var office = new BlockPos.MutableBlockPos(-1, 68, -51);
        var anchor = ORIGIN.offset(-1, -2);
        var edge = anchor.offset(-1, 0);
        var plots = new HashSet<>(Set.of(anchor, edge, edge.offset(0, -1)));
        var estate = new Estate(UUID.randomUUID(), id, "Север", anchor.dimension(), office, 2, plots);
        office.set(0, 0, 0);
        plots.clear();
        require(estate.office().getX() == -1 && estate.plots().size() == 3, "input copies");
        require(m.estates().reserve(estate, MAYOR) == OK, "negative office coordinates");
        for (int i = 0; i < 2; i++) {
            m = CityManager.load(m.save(new CompoundTag(), null), null);
            require(!m.isDirty() && estate.equals(m.estates().byId(estate.id())), "clean restart");
            require(m.getClaimOwner(ORIGIN).getId().equals(id), "capital unchanged");
            for (CityPlot p : estate.plots()) {
                require(estate.equals(m.estates().at(CityPlot.at(p.dimension(), p.maxX(), p.minZ()))), "index rebuilt");
                require(!m.isPlotFree(p) && m.getClaimOwner(p) == null, "reservation survives");
            }
        }
        require(m.estates().release(estate.id(), MAYOR) && m.isPlotFree(edge)
                && !m.save(new CompoundTag(), null).contains(EstateManager.KEY), "release persisted");
    }

    private static void corruptData() {
        var m = new CityManager();
        var id = m.createCity("Home", MAYOR, BlockPos.ZERO).getId();
        var estate = fixture(id, ORIGIN.offset(-3, -1), 1);
        require(m.estates().reserve(estate, MAYOR) == OK, "quarantine fixture");
        var baseline = m.save(new CompoundTag(), null);
        List<CompoundTag> damaged = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            var input = baseline.copy();
            var root = input.getCompound(EstateManager.KEY);
            var entries = root.getList("Entries", Tag.TAG_COMPOUND);
            var tag = entries.getCompound(0);
            switch (i) {
                case 0 -> root.putInt("Version", 999);
                case 1 -> entries.add(tag.copy());
                case 2 -> tag.putUUID("City", NEIGHBOR);
                case 3 -> tag.putIntArray("Plots", new int[]{-3, -1, -3, -1});
                case 4 -> {
                    tag.putIntArray("Plots", new int[]{0, 0});
                    tag.putIntArray("Office", new int[]{0, 70, 0});
                }
                case 5 -> tag.remove("Office");
            }
            damaged.add(input);
        }
        for (var input : damaged) {
            var restored = CityManager.load(input, null);
            require(!restored.estates().available() && restored.estates().byId(estate.id()) == null, "no partial registry");
            require(restored.getClaimOwner(ORIGIN).getId().equals(id), "city still protected");
            require(restored.territoryAt(ORIGIN).allows(restored, MAYOR, true), "city takes precedence over corrupt entries");
            var rawPlots = input.getCompound(EstateManager.KEY).getList("Entries", Tag.TAG_COMPOUND)
                    .getCompound(0).getIntArray("Plots");
            var recorded = new CityPlot(ORIGIN.dimension(), rawPlots[0], rawPlots[1]);
            if (!recorded.equals(ORIGIN)) {
                var land = restored.territoryAt(recorded);
                require(land.quarantined() && !land.allows(restored, MAYOR, true) && !land.allows(restored, NEIGHBOR, false),
                        "recognisable damaged claims are not treated as public land");
            }
            require(restored.territoryAt(ORIGIN.offset(2, 3)).isWilderness(), "unaffected wilderness remains usable");
            require(!restored.isPlotFree(ORIGIN.offset(2, 3)) && restored.removeCityByOwner(MAYOR) == null,
                    "no conflicting new allocation or deletion during recovery");
            require(restored.estates().reserve(estate, MAYOR) == UNAVAILABLE, "reject mutation");
            require(restored.save(new CompoundTag(), null).get(EstateManager.KEY).equals(input.get(EstateManager.KEY)),
                    "preserve malformed or future data");
        }
    }
}
