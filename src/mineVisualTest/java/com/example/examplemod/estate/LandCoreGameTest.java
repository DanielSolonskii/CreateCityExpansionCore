package com.example.examplemod.estate;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityClaimResult;
import com.example.examplemod.city.CityMember;
import com.example.examplemod.city.CityRelocation;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityProtectionManager;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.event.CityProtectionEvents;
import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.network.LandActionPayload;
import com.example.examplemod.network.LandViewPayload;
import com.example.examplemod.territory.CreateAction;
import com.example.examplemod.territory.LandGuard;
import com.simibubi.create.foundation.utility.BlockHelper;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static com.example.examplemod.network.LandActionPayload.NONE;

/** Run with -I tools/map-foundation-gametest.init.gradle -PlandCoreChecks in a fresh test world. */
@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class LandCoreGameTest {
    private static ServerPlayer newPlayer(ServerLevel level, String name) {
        var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
        var player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player, cookie);
        return player;
    }

    /** Exercise both codecs on the actual play registry, including signed plot coordinates. */
    private static LandViewPayload sendAction(ServerPlayer player, LandActionPayload payload) {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), player.registryAccess());
        try {
            LandActionPayload.STREAM_CODEC.encode(buf, payload);
            var request = LandActionPayload.STREAM_CODEC.decode(buf);
            if (!request.equals(payload) || buf.isReadable()) throw new AssertionError("request codec");
            var result = LandOffice.process(player, request);
            if (result == null) return null;
            LandViewPayload.STREAM_CODEC.encode(buf, result);
            var decoded = LandViewPayload.STREAM_CODEC.decode(buf);
            if (!decoded.equals(result) || buf.isReadable()) throw new AssertionError("response codec");
            return decoded;
        } finally {
            buf.release();
        }
    }

    private static LandViewPayload confirm(ServerPlayer player, LandViewPayload preview) {
        if (NONE.equals(preview.token())) throw new AssertionError("missing quote: " + preview.message());
        // Other fields are deliberately different. Confirmation must use only the stored quote.
        return sendAction(player, new LandActionPayload("CONFIRM", preview.cityId(), NONE, "ignored",
                123, 123, List.of(), preview.token()));
    }

    @GameTest(template = "auger_empty")
    public static void officePurchases(GameTestHelper h) {
        var world = h.getLevel().getServer().overworld();
        var manager = CityManager.get(world);
        var bank = EconomyManager.get(world);
        var mayor = newPlayer(world, "OfficeMayor");
        var stranger = newPlayer(world, "OfficeGuest");
        var city = manager.createCity("OfficeCity", mayor.getUUID(), new BlockPos(-400_000, 70, 800_000));
        var id = city.getId();
        var start = city.getPylonPlot();
        for (int i = 1; i < 5; i++) {
            h.assertTrue(manager.claimPlot(city, start.offset(i, 0), mayor.getUUID()) == CityClaimResult.CLAIMED,
                    "Capital growth prerequisite");
        }
        var site = new BlockPos(-500_001, 70, -5051);
        mayor.setPos(site.getX(), site.getY(), site.getZ());
        var anchor = CityPlot.at(world.dimension().location(), site);
        var found = new LandActionPayload("FOUND", id, NONE, "Северный порт", 999, 987, List.of(), NONE);
        h.assertTrue(sendAction(stranger, found) == null, "Guest cannot manage a city");
        h.assertTrue(sendAction(mayor, found).token().equals(NONE), "No credit");
        bank.adminSetTreasury(id, 5000);
        var preview = sendAction(mayor, found);
        h.assertTrue(preview.cost() == 250 && preview.center().equals(site)
                && manager.isPlotFree(anchor) && bank.treasury(id) == 5000
                && CityProtectionManager.canModify(world, stranger, site), "Quote does not protect land");
        var oldQuote = preview;
        preview = sendAction(mayor, found);
        confirm(mayor, oldQuote);
        h.assertTrue(manager.isPlotFree(anchor) && bank.treasury(id) == 5000, "A new quote invalidates the first");
        preview = sendAction(mayor, found);
        mayor.setPos(site.getX() + 1, site.getY(), site.getZ());
        confirm(mayor, preview);
        h.assertTrue(manager.isPlotFree(anchor) && bank.treasury(id) == 5000, "Moved after preview");
        mayor.setPos(site.getX(), site.getY(), site.getZ());
        preview = sendAction(mayor, found);
        var view = confirm(mayor, preview);
        var estate = manager.estates().at(anchor);
        h.assertTrue(estate != null && view.estateId().equals(estate.id()) && view.balance() == 4750
                && view.prices().equals(List.of(300L, 350L, 400L, 450L)), "One registration with progressive pricing");
        h.assertTrue(manager.getProtectionCityAt(anchor) == city && manager.getClaimOwner(anchor) == null
                && CityProtectionManager.canModify(world, mayor, site)
                && !CityProtectionManager.canModify(world, stranger, site), "Payment activates estate protection");
        confirm(mayor, preview);
        h.assertTrue(bank.treasury(id) == 4750 && manager.estates().list(id).size() == 1, "No repeat charge");
        var next = anchor.offset(1, 0);
        var edge = anchor.offset(2, 0);
        var wrongWorld = new CityPlot(net.minecraft.world.level.Level.NETHER.location(), next.plotX(), next.plotZ());
        var mismatch = sendAction(mayor, new LandActionPayload("EXPAND", id, estate.id(), "", 0, 0, List.of(wrongWorld), NONE));
        h.assertTrue(mismatch.token().equals(NONE) && manager.isPlotFree(next), "Foreign dimension rejected");
        var expand = new LandActionPayload("EXPAND", id, estate.id(), "", 0, 0, List.of(edge, next), NONE);
        var quote = sendAction(mayor, expand);
        var other = manager.createCity("LateCity", stranger.getUUID(), new BlockPos(edge.minX(), 70, edge.minZ()));
        h.assertTrue(other != null && quote.cost() == 650, "Competing claim after quote");
        var rejected = confirm(mayor, quote);
        h.assertTrue(!rejected.message().isEmpty() && rejected.blocked().contains(edge)
                && manager.isPlotFree(next) && bank.treasury(id) == 4750
                && manager.getClaimOwner(edge) == other, "Competing claim rejects complete batch before payment");
        manager.removeCityByOwner(stranger.getUUID());
        quote = sendAction(mayor, expand);
        bank.adminSetTreasury(id, 10);
        confirm(mayor, quote);
        h.assertTrue(bank.treasury(id) == 10 && manager.isPlotFree(next), "Recheck treasury on confirmation");
        bank.adminSetTreasury(id, 4750);
        var grown = confirm(mayor, sendAction(mayor, expand));
        h.assertTrue(grown.area().size() == 3 && grown.balance() == 4100 && manager.estates().at(edge).level() == 2,
                "Non-ordered expansion promotes eligible estate");
        var corner = new BlockPos(edge.maxX(), 70, edge.maxZ());
        h.assertTrue(!CityProtectionManager.canModify(world, stranger, corner)
                && CityProtectionManager.canModify(world, stranger, corner.east()), "Expansion protects exactly to the edge");
        var block = BuiltInRegistries.BLOCK.getKey(Blocks.CRAFTING_TABLE);
        manager.addInteractionGrant(city, anchor.dimension(), site, block);
        manager.addInteractionGrant(city, anchor.dimension(), corner, block);
        manager.addInteractionGrant(city, anchor.dimension(), city.getPylonPos(), block);
        var release = new LandActionPayload("RELEASE", id, estate.id(), "", 0, 0, List.of(edge), NONE);
        var reduced = confirm(mayor, sendAction(mayor, release));
        h.assertTrue(reduced.area().size() == 2 && manager.isPlotFree(edge) && bank.treasury(id) == 4100,
                "Release without refund");
        h.assertTrue(CityProtectionManager.canModify(world, stranger, corner)
                && manager.getProtectionCityAt(next) == city && !CityProtectionManager.canModify(world, stranger, site)
                && manager.interactionGrant(city, anchor.dimension(), corner) == null
                && manager.interactionGrant(city, anchor.dimension(), site) != null,
                "Only the released cell loses protection and block grants");
        var close = new LandActionPayload("CLOSE", id, estate.id(), "", 0, 0, List.of(), NONE);
        h.assertTrue(sendAction(mayor, close).token().equals(NONE), "No bulk closure");
        confirm(mayor, sendAction(mayor, new LandActionPayload("RELEASE", id, estate.id(), "", 0, 0, List.of(next), NONE)));
        var closure = sendAction(mayor, close);
        h.assertTrue(!manager.isPlotFree(anchor) && closure.mode().equals("CLOSE"), "Closing requires explicit confirmation");
        confirm(mayor, closure);
        h.assertTrue(manager.isPlotFree(anchor) && !manager.estates().hasEstates(id) && bank.treasury(id) == 4100,
                "Mayor releases the final office with no refund");
        h.assertTrue(CityProtectionManager.canModify(world, stranger, site)
                && manager.interactionGrant(city, anchor.dimension(), site) == null
                && manager.interactionGrant(city, anchor.dimension(), city.getPylonPos()) != null,
                "Closure removes estate grants without affecting the capital");
        h.assertTrue(city.getClaimedPlotCount() == 5 && manager.getClaimOwner(start) == city
                && !CityProtectionManager.canModify(world, stranger, city.getPylonPos()), "Capital unchanged");
        h.assertTrue(!world.hasChunkAt(site), "Remote property actions do not load terrain");
        checkPhysicalOffice(h, city, mayor, stranger);
        h.succeed();
    }

    private static LandActionPayload deskAction(LandViewPayload view, String action, UUID target) {
        return new LandActionPayload(action, view.cityId(), view.estateId(), "", 0, 0, List.of(), view.token())
                .withDesk(view.desk().session(), target);
    }

    private static void checkPhysicalOffice(GameTestHelper h, City city, ServerPlayer mayor, ServerPlayer stranger) {
        var world = mayor.serverLevel();
        var estates = CityManager.get(world).estates();
        var anchor = CityPlot.at(world.dimension().location(), h.absolutePos(BlockPos.ZERO)).offset(-2, 3);
        var desk = new BlockPos(anchor.centerX(), world.getMaxBuildHeight() - 6, anchor.centerZ());
        mayor.setPos(desk.getX() + 2, desk.getY(), desk.getZ());
        stranger.setPos(mayor.position());
        var estate = checkDeskPurchase(h, city, mayor, desk);
        EstateFacilitiesCheck.check(h, mayor, city, estate);
        h.assertTrue(LandOffice.openDesk(stranger, desk) == null, "A foreign visitor cannot use the estate desk");

        city.setLevel(2);
        var remote = anchor.offset(2, 0);
        var other = new Estate(UUID.randomUUID(), city.getId(), "Верфь", remote.dimension(),
                new BlockPos(remote.centerX(), desk.getY(), remote.centerZ()), 1, Set.of(remote));
        h.assertTrue(estates.reserve(other, mayor.getUUID()) == EstateManager.Reservation.OK,
                "Second holding of the same city");
        var steward = newPlayer(world, "DeskManager");
        var resident = newPlayer(world, "DeskResident");
        for (var member : List.of(steward, resident)) {
            member.setPos(mayor.position());
            city.addMember(member.getUUID(), CityMember.Role.RESIDENT);
        }
        checkDeskPermissions(h, city, mayor, steward, resident, estate, other);
        checkDeskRebind(h, mayor, steward, resident, stranger, estate);
        deskGovernment(h, city, mayor, steward, resident, estates.byId(estate.id()));
        com.example.examplemod.navigation.EstateRouteCheck.check(h, mayor, stranger, estates.byId(estate.id()));
    }

    /** A former steward and builder now have only their base city roles, at the rebound office. */
    private static void deskGovernment(GameTestHelper h, City city, ServerPlayer mayor, ServerPlayer governor,
                                       ServerPlayer resident, Estate estate) {
        var world = mayor.serverLevel();
        var registry = CityManager.get(world).estates();
        var bank = EconomyManager.get(world);
        var balance = bank.treasury(city.getId());
        var desk = estate.office();
        var observer = newPlayer(world, "DeskObserver");
        observer.setPos(mayor.position());
        city.addMember(observer.getUUID(), CityMember.Role.RESIDENT);
        long price = registry.price(city, 1);
        var appointment = new LandActionPayload("APPOINT", city.getId(), estate.id(), Long.toString(price),
                EstateGovernment.STAFF | EstateGovernment.EXPAND, 0, List.of(), NONE);
        var granted = sendAction(mayor, appointment.withDesk(LandOffice.openDesk(mayor, desk).desk().session(), governor.getUUID()));
        h.assertTrue(granted.desk().success() && granted.government().remaining() == price
                && bank.treasury(city.getId()) == balance, "A ceiling grants no cash and makes no advance debit");
        var applicant = LandOffice.openDesk(resident, desk);
        h.assertTrue(applicant.government().canRequest(), "A resident without local building rights can apply");
        var request = sendAction(resident, deskAction(applicant, "REQUEST", NONE));
        h.assertTrue(request.government().pending() && !request.desk().canBuild()
                && request.government().requests().isEmpty(), "Applicants see their own pending status only");
        var outsider = LandOffice.openDesk(observer, desk);
        h.assertTrue(!outsider.government().pending() && outsider.government().requests().isEmpty()
                && outsider.government().budget() == 0 && outsider.balance() == 0 && outsider.desk().residents().isEmpty(),
                "Unrelated residents receive neither the review queue nor the budget or roster");
        var review = LandOffice.openDesk(governor, desk);
        h.assertTrue(review.government().requests().equals(List.of(resident.getUUID()))
                && review.government().staff() && review.government().expand() && !review.government().appoint()
                && !review.desk().admin() && review.balance() == 0, "Delegation reveals only authorised desk functions");
        var approval = sendAction(governor, deskAction(review, "APPROVE", resident.getUUID()));
        h.assertTrue(approval.desk().success() && approval.government().requests().isEmpty()
                && CityProtectionManager.canModify(world, resident, desk.east()), "A reviewed application grants local building");

        var plot = CityPlot.at(estate.dimension(), desk).offset(1, 0);
        var expand = new LandActionPayload("EXPAND", city.getId(), estate.id(), "", 0, 0, List.of(plot), NONE);
        var old = sendAction(governor, expand.withDesk(approval.desk().session(), NONE));
        h.assertTrue(!NONE.equals(old.token()) && old.cost() == price && old.balance() == 0,
                "Governor can obtain a quote without seeing the treasury");
        var revoked = sendAction(mayor, deskAction(LandOffice.openDesk(mayor, desk), "UNSEAT", governor.getUUID()));
        h.assertTrue(revoked.desk().success() && !CityProtectionManager.canModify(world, governor, desk.east()),
                "Dismissal immediately removes the governor's construction rights");
        var renewed = sendAction(mayor, appointment.withDesk(revoked.desk().session(), governor.getUUID()));
        h.assertTrue(renewed.desk().success() && renewed.government().equals(granted.government()),
                "Renewing the same permanent terms still creates a new mandate");
        sendAction(governor, deskAction(old, "CONFIRM", NONE));
        h.assertTrue(registry.at(plot) == null && bank.treasury(city.getId()) == balance
                && registry.government(estate.id()).spent() == 0, "Old quote cannot draw on the new mandate");
        var fresh = sendAction(governor, expand.withDesk(LandOffice.openDesk(governor, desk).desk().session(), NONE));
        h.assertTrue(!NONE.equals(fresh.token()) && fresh.cost() == price, "A fresh preview can still use the full budget");
        var application = sendAction(observer, deskAction(outsider, "REQUEST", NONE));
        h.assertTrue(application.government().pending(), "A second resident can apply while the quote is open");
        var commit = deskAction(fresh, "CONFIRM", NONE);
        var result = sendAction(governor, commit);
        h.assertTrue(result.desk().success() && result.government().remaining() == 0
                && registry.government(estate.id()).requests().contains(observer.getUUID())
                && registry.at(plot).id().equals(estate.id()), "Purchase commits the land and consumes the ceiling");
        sendAction(governor, commit);
        h.assertTrue(bank.treasury(city.getId()) == balance - price && registry.government(estate.id()).spent() == price,
                "Replaying an accepted desk quote cannot charge the city twice");
        var privateView = LandOffice.openDesk(observer, desk);
        h.assertTrue(privateView.government().spent() == 0 && privateView.government().budget() == 0,
                "Spending history stays private after a successful purchase");
    }

    private static Estate checkDeskPurchase(GameTestHelper h, City city, ServerPlayer mayor, BlockPos desk) {
        var world = mayor.serverLevel();
        var estates = CityManager.get(world).estates();
        var anchor = CityPlot.at(world.dimension().location(), desk);
        var state = CreateCityExpansionCore.ESTATE_OFFICE.get().defaultBlockState();
        world.setBlockAndUpdate(desk, state);
        var bank = EconomyManager.get(world);
        long balance = bank.treasury(city.getId());
        var start = LandOffice.openDesk(mayor, desk);
        h.assertTrue(start != null && start.mode().equals("FOUND") && start.center().equals(desk)
                && start.desk() != null && !NONE.equals(start.desk().session()), "Physical desk anchors the new estate");
        var request = new LandActionPayload("FOUND", city.getId(), NONE, "Гавань", 0, 0, List.of(), NONE);
        var quote = sendAction(mayor, request.withDesk(start.desk().session(), NONE));
        h.assertTrue(quote != null && quote.center().equals(desk) && quote.cost() == 250 && !NONE.equals(quote.token())
                && estates.at(anchor) == null && bank.treasury(city.getId()) == balance, "Desk quote is not a purchase");
        world.removeBlock(desk, false);
        world.setBlockAndUpdate(desk, state);
        sendAction(mayor, deskAction(quote, "CONFIRM", NONE));
        h.assertTrue(estates.at(anchor) == null && bank.treasury(city.getId()) == balance,
                "A replacement at the same coordinates cannot inherit a pending purchase");
        var reopened = LandOffice.openDesk(mayor, desk);
        var buy = deskAction(sendAction(mayor, request.withDesk(reopened.desk().session(), NONE)), "CONFIRM", NONE);
        var opened = sendAction(mayor, buy);
        var estate = estates.at(anchor);
        h.assertTrue(estate != null && opened != null && opened.mode().equals("DESK") && opened.desk() != null
                && opened.estateId().equals(estate.id()) && estate.office().equals(desk)
                && bank.treasury(city.getId()) == balance - 250, "Payment opens the registered desk at the block");
        sendAction(mayor, buy);
        h.assertTrue(estates.list(city.getId()).size() == 1 && bank.treasury(city.getId()) == balance - 250,
                "A replay cannot charge twice");
        return estate;
    }

    private static void checkDeskPermissions(GameTestHelper h, City city, ServerPlayer mayor, ServerPlayer steward,
                                             ServerPlayer resident, Estate estate, Estate other) {
        var world = mayor.serverLevel();
        var estates = CityManager.get(world).estates();
        var bank = EconomyManager.get(world);
        var balance = bank.treasury(city.getId());
        var desk = estate.office();
        var anchor = CityPlot.at(estate.dimension(), desk);
        var office = LandOffice.openDesk(mayor, desk);
        var forged = new LandActionPayload("STEWARD", city.getId(), other.id(), "", 0, 0, List.of(), NONE)
                .withDesk(office.desk().session(), steward.getUUID());
        sendAction(mayor, forged);
        h.assertTrue(estates.access(other.id()).steward() == null && estates.access(estate.id()).steward() == null,
                "An administrator's desk cannot be retargeted to another holding");
        var appointment = deskAction(LandOffice.openDesk(mayor, desk), "STEWARD", steward.getUUID());
        sendAction(mayor, appointment);
        h.assertTrue(steward.getUUID().equals(estates.access(estate.id()).steward())
                && CityProtectionManager.canModify(world, steward, desk.east())
                && !CityProtectionManager.canModify(world, steward, city.getPylonPos())
                && !CityProtectionManager.canModify(world, steward, other.office()), "Stewardship applies locally");

        var local = LandOffice.openDesk(steward, desk);
        h.assertTrue(local != null && local.mode().equals("DESK") && local.desk() != null && !local.desk().admin()
                && local.balance() == 0 && local.holdings().size() == 1 && local.holdings().getFirst().id().equals(estate.id())
                && local.desk().residents().stream().anyMatch(r -> r.id().equals(resident.getUUID())),
                "Local steward manages residents without seeing the treasury or the other holding");
        sendAction(steward, deskAction(local, "STEWARD", resident.getUUID()));
        h.assertTrue(steward.getUUID().equals(estates.access(estate.id()).steward()), "Stewards cannot delegate their office");
        var expansion = new LandActionPayload("EXPAND", city.getId(), estate.id(), "", 0, 0, List.of(anchor.offset(1, 0)), NONE)
                .withDesk(LandOffice.openDesk(steward, desk).desk().session(), NONE);
        var denied = sendAction(steward, expansion);
        h.assertTrue((denied == null || denied.token().equals(NONE)) && bank.treasury(city.getId()) == balance,
                "Stewards cannot obtain a treasury quote");
        var quote = sendAction(mayor, expansion.withDesk(LandOffice.openDesk(mayor, desk).desk().session(), NONE));
        h.assertTrue(quote != null && !quote.token().equals(NONE), "The same expansion is available to the mayor");
        confirm(mayor, quote);
        h.assertTrue(estates.at(anchor.offset(1, 0)) == null && bank.treasury(city.getId()) == balance,
                "A desk offer cannot be spent through the ordinary command path");
        var permit = deskAction(LandOffice.openDesk(steward, desk), "BUILD", resident.getUUID());
        sendAction(mayor, permit);
        h.assertTrue(!CityProtectionManager.canModify(world, resident, desk.east()),
                "A valid administrator cannot borrow another player's desk session");
        steward.setPos(desk.getX() + 12, desk.getY(), desk.getZ());
        sendAction(steward, permit);
        h.assertTrue(!CityProtectionManager.canModify(world, resident, desk.east()), "Distance is checked on every request");
        steward.setPos(mayor.position());
        var stale = deskAction(LandOffice.openDesk(mayor, desk), "STEWARD", resident.getUUID());
        sendAction(steward, deskAction(LandOffice.openDesk(steward, desk), "BUILD", resident.getUUID()));
        var changed = sendAction(mayor, stale);
        h.assertTrue(changed != null && !changed.desk().success() && !changed.message().isBlank()
                && steward.getUUID().equals(estates.access(estate.id()).steward()),
                "A changed roster must be reviewed before replacing a steward");
        sendAction(mayor, stale);
        h.assertTrue(steward.getUUID().equals(estates.access(estate.id()).steward()),
                "The superseded desk session cannot be replayed");
        h.assertTrue(estates.access(estate.id()).builders().contains(resident.getUUID())
                && CityProtectionManager.canModify(world, resident, desk.east())
                && !CityProtectionManager.canModify(world, resident, city.getPylonPos())
                && !CityProtectionManager.canModify(world, resident, other.office()), "Builder rights stop at the estate border");
        var personal = LandOffice.openDesk(resident, desk);
        h.assertTrue(personal != null && personal.desk().canBuild() && personal.desk().residents().isEmpty(),
                "A local builder sees their own rights but no administration roster");
    }

    private static void checkDeskRebind(GameTestHelper h, ServerPlayer mayor, ServerPlayer steward,
                                        ServerPlayer resident, ServerPlayer stranger, Estate estate) {
        var world = mayor.serverLevel();
        var estates = CityManager.get(world).estates();
        var desk = estate.office();
        var anchor = CityPlot.at(estate.dimension(), desk);
        var bank = EconomyManager.get(world);
        var balance = bank.treasury(estate.cityId());
        var state = world.getBlockState(desk);
        var controlled = new BlockEvent.BreakEvent(world, desk, state, steward);
        var removal = new BlockEvent.BreakEvent(world, desk, state, mayor);
        CityProtectionEvents.onBlockBreak(controlled);
        CityProtectionEvents.onBlockBreak(removal);
        h.assertTrue(controlled.isCanceled() && !removal.isCanceled(), "Only administrators can remove an active desk");
        var revoke = deskAction(LandOffice.openDesk(steward, desk), "REVOKE", resident.getUUID());
        world.removeBlock(desk, false);
        sendAction(steward, revoke);
        h.assertTrue(estates.at(anchor) != null && !CityProtectionManager.canModify(world, stranger, desk)
                && CityProtectionManager.canModify(world, resident, desk.east()), "Removing the desk invalidates requests only");
        var moved = desk.east();
        world.setBlockAndUpdate(moved, CreateCityExpansionCore.ESTATE_OFFICE.get().defaultBlockState());
        h.assertTrue(LandOffice.openDesk(steward, moved) == null && estates.at(anchor).office().equals(desk),
                "A steward cannot rebind the office");
        var restored = LandOffice.openDesk(mayor, moved);
        h.assertTrue(restored != null && restored.estateId().equals(estate.id()) && estates.at(anchor).office().equals(moved)
                && steward.getUUID().equals(estates.access(estate.id()).steward())
                && CityProtectionManager.canModify(world, resident, desk), "Rebinding keeps the estate and its permissions");
        sendAction(steward, deskAction(LandOffice.openDesk(steward, moved), "REVOKE", resident.getUUID()));
        h.assertTrue(!CityProtectionManager.canModify(world, resident, desk), "Local builder revocation is immediate");
        sendAction(mayor, deskAction(LandOffice.openDesk(mayor, moved), "DISMISS", steward.getUUID()));
        h.assertTrue(estates.access(estate.id()).steward() == null && !CityProtectionManager.canModify(world, steward, desk)
                && bank.treasury(estate.cityId()) == balance, "Dismissal revokes stewardship without spending city funds");
    }

    /** Use a loaded, real block for interaction events. The purchase and persistence fixtures stay unloaded. */
    private static void checkEstateAccess(GameTestHelper h, ServerLevel world, City city, ServerPlayer owner,
                                          ServerPlayer guest, BlockPos table) {
        var manager = CityManager.get(world);
        var dimension = world.dimension().location();
        var plot = CityPlot.at(dimension, table);
        var estate = new Estate(UUID.randomUUID(), city.getId(), "Мастерская", dimension, table, 1, Set.of(plot));
        h.assertTrue(manager.estates().reserve(estate, owner.getUUID()) == EstateManager.Reservation.OK,
                "Reserve independent estate for the moving city");
        world.setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
        h.assertTrue(manager.getProtectionCityAt(dimension, table) == city && manager.getCityAt(dimension, table) == null
                && CityProtectionManager.canModify(world, owner, table)
                && CityProtectionManager.canInteract(world, owner, table), "Owner retains both estate rights");

        var member = newPlayer(world, "EstateMember");
        city.addMember(member.getUUID(), CityMember.Role.RESIDENT);
        h.assertTrue(CityProtectionManager.canInteract(world, member, table)
                && !CityProtectionManager.canModify(world, member, table)
                && !CityProtectionManager.canModify(world, member, city.getPylonPos()), "Resident can use but cannot build");
        city.setMemberRole(member.getUUID(), CityMember.Role.BUILDER);
        h.assertTrue(CityProtectionManager.canModify(world, member, table)
                && CityProtectionManager.canModify(world, member, city.getPylonPos()), "Promotion applies immediately");
        world.setBlockAndUpdate(table, CreateCityExpansionCore.ESTATE_OFFICE.get().defaultBlockState());
        h.assertTrue(!LandGuard.canEdit(world, member, table) && LandGuard.canEdit(world, owner, table),
                "Only an administrator can dismantle the registered desk");
        checkLocalMachine(h, world, table);
        world.setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
        h.assertTrue(LandGuard.canEdit(world, member, table), "An unbound replacement is an ordinary block");
        city.removeMember(member.getUUID());
        h.assertTrue(!CityProtectionManager.canInteract(world, member, table)
                && !CityProtectionManager.canModify(world, member, table), "Leaving removes both rights");

        var ally = manager.createCity("OfficeAlly", UUID.randomUUID(), new BlockPos(801_000, 70, -801_000));
        ally.addMember(member.getUUID(), CityMember.Role.RESIDENT);
        manager.setTrusted(city.getId(), ally.getId(), true);
        manager.setTrusted(ally.getId(), city.getId(), true);
        h.assertTrue(manager.partners(city.getId(), ally.getId()) && !CityProtectionManager.canModify(world, member, table)
                && !CityProtectionManager.canInteract(world, member, table), "Partnership alone grants no estate access");
        h.assertTrue(manager.setTerritoryAccess(city.getId(), ally.getId(), owner.getUUID(), true)
                && CityProtectionManager.canModify(world, member, table)
                && CityProtectionManager.canInteract(world, member, table)
                && !CityProtectionManager.canModify(world, owner, ally.getPylonPos()), "Access to the estate is directional");
        h.assertTrue(manager.setTerritoryAccess(city.getId(), ally.getId(), owner.getUUID(), false)
                && !CityProtectionManager.canModify(world, member, table)
                && !CityProtectionManager.canInteract(world, member, table), "Revocation takes effect immediately");

        var state = world.getBlockState(table);
        var hit = new BlockHitResult(table.getCenter(), Direction.UP, table, false);
        var denied = new PlayerInteractEvent.RightClickBlock(guest, InteractionHand.MAIN_HAND, table, hit);
        CityProtectionEvents.onBlockInteract(denied);
        h.assertTrue(denied.isCanceled(), "The interaction event denies a stranger");
        manager.addInteractionGrant(city, dimension, table, BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        var allowed = new PlayerInteractEvent.RightClickBlock(guest, InteractionHand.MAIN_HAND, table, hit);
        CityProtectionEvents.onBlockInteract(allowed);
        var broken = new BlockEvent.BreakEvent(world, table, state, guest);
        CityProtectionEvents.onBlockBreak(broken);
        var placed = new BlockEvent.EntityPlaceEvent(BlockSnapshot.create(world.dimension(), world, table), state, guest);
        CityProtectionEvents.onBlockPlace(placed);
        h.assertTrue(!allowed.isCanceled() && !CityProtectionManager.canInteract(world, guest, table.east())
                && broken.isCanceled() && placed.isCanceled(), "A single public block never grants building rights");

        var tool = BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("create:wrench"));
        h.assertTrue(tool instanceof com.simibubi.create.content.equipment.wrench.WrenchItem, "Create wrench is registered");
        guest.setItemInHand(InteractionHand.MAIN_HAND, tool.getDefaultInstance());
        var wrench = new PlayerInteractEvent.RightClickBlock(guest, InteractionHand.MAIN_HAND, table, hit);
        CityProtectionEvents.onBlockInteract(wrench);
        guest.setItemInHand(InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        h.assertTrue(wrench.isCanceled(), "Public interaction cannot grant wrench access");

        var inside = new BlockPos(plot.minX(), table.getY(), plot.centerZ());
        var outside = inside.west();
        h.assertTrue(CityProtectionManager.canModify(world, guest, outside)
                && !CityProtectionManager.canModify(world, guest, inside), "Fixture spans an estate border");
        try {
            LandBlockDamageCheck.verify(h, world, owner, guest, city.getPylonPos(), inside.below(25), outside.below(25));
            CannonDamageCheck.verify(h, world, inside.below(40), outside.below(40));
            EnvironmentGuardCheck.verify(h, world, inside.below(85), outside.below(85));
            ArmGuardCheck.verify(h, world, owner, guest, inside.below(65), outside.below(65));
            ContraptionGuardCheck.verify(h, world, inside.below(55), outside.below(55));
        } catch (RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().error("Estate boundary test failed", e);
            throw e;
        }
        var multi = new BlockEvent.EntityMultiPlaceEvent(List.of(
                BlockSnapshot.create(world.dimension(), world, outside),
                BlockSnapshot.create(world.dimension(), world, inside)), state, guest);
        CityProtectionEvents.onBlockPlace(multi);
        h.assertTrue(multi.getPos().equals(outside) && multi.isCanceled(),
                "A placement starting in wilderness cannot extend onto another city's estate");
        var drill = CreateCityExpansionCore.DRILL_UNIT.get();
        checkDismantling(h, world, owner, guest, outside, drill.partState(0, 0, 0), drill.partState(1, 0, 0));
        var bridge = com.example.examplemod.electrical.bridge.PowerBridge.BLOCK.get().defaultBlockState();
        checkDismantling(h, world, owner, guest, outside.south(3), bridge,
                bridge.cycle(com.example.examplemod.electrical.bridge.DcBridgeBlock.TFMG));
        var quarry = com.example.examplemod.quarry.Quarry.CONTROLLER.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, Direction.SOUTH);
        checkDismantling(h, world, owner, guest, outside.south(6), quarry,
                quarry.cycle(com.example.examplemod.quarry.QuarryController.WING));
        var saw = com.example.examplemod.sawmill.Sawmill.SAW.get().defaultBlockState();
        checkDismantling(h, world, owner, guest, outside.south(9), saw,
                saw.setValue(com.example.examplemod.sawmill.CircularSaw.CELL, 2));
        var bed = Blocks.RED_BED.defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.FACING, Direction.EAST);
        checkDismantling(h, world, owner, guest, outside.south(12), bed, bed.cycle(net.minecraft.world.level.block.BedBlock.PART));
    }

    private static void checkDismantling(GameTestHelper h, ServerLevel world, ServerPlayer owner, ServerPlayer guest,
                                         BlockPos outside, net.minecraft.world.level.block.state.BlockState first,
                                         net.minecraft.world.level.block.state.BlockState second) {
        world.setBlock(outside, first, 2);
        world.setBlock(outside.east(), second, 2);
        var denied = new BlockEvent.BreakEvent(world, outside, first, guest);
        var allowed = new BlockEvent.BreakEvent(world, outside, first, owner);
        CityProtectionEvents.onBlockBreak(denied);
        CityProtectionEvents.onBlockBreak(allowed);
        h.assertTrue(denied.isCanceled() && !allowed.isCanceled(),
                "Breaking an existing structure checks the linked block inside the estate: " + first);
        world.removeBlock(outside, false);
        h.assertTrue(world.isEmptyBlock(outside.east()), "Fixture must actually remove its partner: " + second);
    }

    private static void checkPylonOffice(GameTestHelper h, ServerPlayer mayor, City city, CityPlot port) {
        var registry = CityManager.get(mayor.serverLevel()).estates();
        var estate = registry.at(port);
        var list = sendAction(mayor, LandActionPayload.open(false));
        h.assertTrue(list.mode().equals("LIST") && list.estateId().equals(estate.id()) && list.area().contains(port)
                && list.center().equals(estate.office()) && list.panel() == null, "Pylon opens with a mapped holding");
        var request = new LandActionPayload("PROFILE", city.getId(), estate.id(), "", 0, 0, List.of(), NONE);
        UUID member = UUID.randomUUID();
        city.addMember(member, CityMember.Role.RESIDENT);
        var profile = sendAction(mayor, request);
        h.assertTrue(profile.mode().equals("PROFILE") && profile.desk() == null && profile.panel() != null
                && profile.panel().growth().nextPrice() == registry.price(city, 1)
                && profile.panel().residents().stream().anyMatch(m -> m.id().equals(member)),
                "Only the pylon provides an administrative profile and real city prices");
        var assign = new LandActionPayload("STEWARD", city.getId(), estate.id(), "", 0, 0, List.of(),
                profile.panel().session(), NONE, member);
        var managed = sendAction(mayor, assign);
        h.assertTrue(managed.panel().success() && managed.panel().steward().equals(member)
                && managed.panel().history().getFirst().action().equals("STEWARD"), "Delegation and journal");
        var duplicate = sendAction(mayor, assign);
        h.assertTrue(!duplicate.panel().success() && duplicate.panel().history().equals(managed.panel().history()),
                "One profile revision cannot be replayed");
        var rename = new LandActionPayload("RENAME", city.getId(), estate.id(), "Новый причал", 0, 0, List.of(),
                duplicate.panel().session());
        var renamed = sendAction(mayor, rename);
        h.assertTrue(renamed.panel().success() && renamed.panel().history().getFirst().action().equals("RENAME")
                && registry.at(port).name().equals("Новый причал") && registry.access(estate.id()).permits(member),
                "Renaming keeps territory and membership");
        var menu = mayor.containerMenu;
        mayor.containerMenu = mayor.inventoryMenu;
        var bypass = sendAction(mayor, new LandActionPayload("RENAME", city.getId(), estate.id(), "Подмена",
                0, 0, List.of(), renamed.panel().session()));
        h.assertTrue(bypass.panel() == null && sendAction(mayor, request).panel() == null
                && registry.at(port).name().equals("Новый причал"), "A closed pylon cannot administer the holding");
        mayor.containerMenu = menu;
        city.removeMember(member);
        h.assertTrue(!registry.access(estate.id()).permits(member), "Departure revokes pylon grants");
    }

    private static void checkLocalMachine(GameTestHelper h, ServerLevel world, BlockPos pos) {
        var original = world.getBlockState(pos);
        try (var ignored = CreateAction.machine(world, pos.below())) {
            h.assertTrue(CreateAction.permits(world, pos.above()), "Local machine can work above the desk or pylon");
            BlockHelper.destroyBlock(world, pos, 1, stack -> h.assertTrue(false, "Administrative block dropped loot"));
            h.assertTrue(world.getBlockState(pos) == original, "Local machine removed an administrative block");
        }
    }

    @GameTest(template = "auger_empty", timeoutTicks = 400)
    public static void officeRelocation(GameTestHelper h) {
        var world = h.getLevel().getServer().overworld();
        var manager = CityManager.get(world);
        var owner = newPlayer(world, "MovingMayor");
        var stranger = newPlayer(world, "MovingGuest");
        var pylon = h.absolutePos(new BlockPos(2, 1, 2)).atY(world.getMaxBuildHeight() - 6);
        var destination = pylon.offset(150, 0, 100);
        var target = CityPlot.at(world.dimension().location(), destination);
        var city = manager.createCity("MovingCity", owner.getUUID(), pylon);
        var old = city.getPylonPlot();
        var side = old.offset(1, 0);
        h.assertTrue(manager.claimPlot(city, side, owner.getUUID()) == CityClaimResult.CLAIMED, "Second city cell");
        var port = old.offset(0, -2);
        var table = new BlockPos(port.centerX(), pylon.getY(), port.centerZ());
        checkEstateAccess(h, world, city, owner, stranger, table);
        var pylonBlock = CreateCityExpansionCore.CITY_PYLON.get();
        world.setBlockAndUpdate(pylon, pylonBlock.defaultBlockState());
        checkLocalMachine(h, world, pylon);
        owner.setPos(pylon.getX() + 2, pylon.getY(), pylon.getZ());
        owner.containerMenu = new CityPylonMenu(17, owner.getInventory(), pylon);
        checkPylonOffice(h, owner, city, port);
        var open = sendAction(owner, LandActionPayload.open(true));
        h.assertTrue(open.mode().equals("MOVE") && open.area().size() == 2, "Pylon settings bound to city");
        var move = new LandActionPayload("RELOCATE", city.getId(), NONE, "", destination.getX(), destination.getZ(),
                List.of(), NONE);
        var beyond = sendAction(owner, new LandActionPayload("RELOCATE", city.getId(), NONE, "",
                Integer.MIN_VALUE, Integer.MAX_VALUE, List.of(), NONE));
        h.assertTrue(beyond.token().equals(NONE) && city.isPylonActive(), "Out-of-world preview rejected");
        var quote = sendAction(owner, move);
        h.assertTrue(quote.area().contains(target.offset(1, 0)) && quote.blocked().contains(old)
                && manager.getClaimOwner(old) == city
                && city.isPylonActive(), "Preview preserves pylon and shows whole shifted shape");
        h.assertTrue(confirm(owner, quote) == null && !city.isPylonActive() && world.isEmptyBlock(pylon)
                && manager.getClaimOwner(old) == city && manager.isPlotFree(target),
                "Collecting a pylon does not transfer the land");
        h.assertTrue(!CityProtectionManager.canModify(world, stranger, pylon)
                && !CityProtectionManager.canModify(world, stranger, table), "Both areas remain protected in transit");
        var hand = InteractionHand.MAIN_HAND;
        var stack = owner.getItemInHand(hand);
        h.assertTrue(CityRelocation.containsTicket(stack) && stack.getCount() == 1, "Exactly one linked pylon");
        var stale = stack.copy();
        var hit = new BlockHitResult(destination.getCenter(), Direction.UP, destination, false);
        owner.setPos(destination.getX() + 2, destination.getY(), destination.getZ());
        world.setBlockAndUpdate(destination.below(), Blocks.STONE.defaultBlockState());
        var late = manager.createCity("Blocker", stranger.getUUID(), destination.offset(50, 0, 0));
        h.assertTrue(late != null, "Destination can change while travelling");
        stack.useOn(new UseOnContext(owner, hand, hit));
        h.assertTrue(manager.getClaimOwner(old) == city && manager.getClaimOwner(target.offset(1, 0)) == late
                && stack.getCount() == 1 && world.isEmptyBlock(destination), "Occupied side rejects placement without consuming item");
        manager.removeCityByOwner(stranger.getUUID());
        Consumer<BlockEvent.EntityPlaceEvent> cancel = event -> {
            if (event.getPos().equals(destination)) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(cancel);
        try {
            stack.useOn(new UseOnContext(owner, hand, hit));
        } finally {
            NeoForge.EVENT_BUS.unregister(cancel);
        }
        h.assertTrue(manager.getClaimOwner(old) == city && manager.isPlotFree(target) && stack.getCount() == 1
                && world.isEmptyBlock(destination), "Canceled NeoForge event leaves old claims and item intact");
        stack.useOn(new UseOnContext(owner, hand, hit));
        h.assertTrue(city.isPylonActive() && city.getPylonPos().equals(destination) && stack.isEmpty()
                && world.getBlockState(destination).is(pylonBlock), "Successful placement commits the ticket");
        h.assertTrue(manager.isPlotFree(old) && manager.isPlotFree(side)
                && manager.getClaimOwner(target) == city && manager.getClaimOwner(target.offset(1, 0)) == city
                && !CityProtectionManager.canModify(world, stranger, destination), "Protection follows entire city shape");
        h.assertTrue(CityProtectionManager.canModify(world, stranger, pylon) && manager.getProtectionCityAt(port) == city
                && !CityProtectionManager.canModify(world, stranger, table)
                && CityProtectionManager.canInteract(world, stranger, table), "The estate and its public block stay in place");
        h.assertTrue(manager.removeInteractionGrant(city, port.dimension(), table)
                && !CityProtectionManager.canInteract(world, stranger, table), "Revoking a retained grant takes effect immediately");
        h.assertTrue(!CityRelocation.validateItem(owner, pylon, stale, true).isEmpty(), "Used move ticket cannot be replayed");
        h.succeed();
    }

    @GameTest(template = "auger_empty")
    public static void landCorePersistence(GameTestHelper h) throws IOException {
        var server = h.getLevel().getServer();
        var level = server.overworld();
        var dimension = level.dimension().location();
        var manager = CityManager.get(level);
        var owner = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), "LandOwner"),
                ClientInformation.createDefault());
        var guest = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), "LandGuest"),
                ClientInformation.createDefault());
        var pylon = new BlockPos(900_001, 70, 900_001);
        var office = new BlockPos(-900_001, 70, -51);
        var plot = CityPlot.at(dimension, office);
        h.assertTrue(EstateLimits.SPEC.isLoaded(), "Server must load the estate limits");
        h.assertTrue(!level.hasChunkAt(office), "Remote office must start outside loaded chunks");
        var city = manager.createCity("LandCore", owner.getUUID(), dimension, pylon);
        h.assertTrue(city != null && manager.isPlotFree(plot), "City and separate office plot available");

        // Flush the initial creation first. The estate alone must cause a second native write.
        level.getDataStorage().save();
        IOUtilities.waitUntilIOWorkerComplete();
        h.assertTrue(!manager.isDirty(), "Initial city save completed");
        var estate = new Estate(UUID.randomUUID(), city.getId(), "Речной порт", dimension, office, 1, Set.of(plot));
        h.assertTrue(manager.estates().reserve(estate, owner.getUUID()) == EstateManager.Reservation.OK,
                "Mayor can reserve a remote estate");
        h.assertTrue(manager.isDirty(), "Estate registration marks shared city storage dirty");
        h.assertTrue(CityProtectionManager.canModify(level, owner, pylon), "Owner still has city build rights");
        h.assertTrue(!CityProtectionManager.canModify(level, guest, pylon), "Visitor cannot build in the city");
        h.assertTrue(CityProtectionManager.canModify(level, owner, office)
                && !CityProtectionManager.canModify(level, guest, office)
                && manager.getProtectionCityAt(net.minecraft.world.level.Level.NETHER.location(), office) == null,
                "Protection follows dimension and negative coordinates without loading terrain");
        h.assertTrue(!level.hasChunkAt(office), "Indexing a remote estate must not load its chunk");

        level.getDataStorage().save();
        IOUtilities.waitUntilIOWorkerComplete();
        var file = server.getWorldPath(LevelResource.ROOT).resolve("data/createcityexpansioncore_cities.dat");
        var saved = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        var restored = CityManager.load(saved.getCompound("data"), level.registryAccess());
        var reloaded = restored.getCity(city.getId());
        h.assertTrue(reloaded != null && restored.getCityAt(dimension, pylon) == reloaded,
                "Pylon and city ownership survive the native save");
        h.assertTrue(estate.equals(restored.estates().at(plot)) && !restored.isPlotFree(plot),
                "Native city save contains the estate and rebuilds its reservation");
        h.assertTrue(restored.getClaimOwner(plot) == null && restored.getCityAt(dimension, office) == null,
                "Estate reservation is not a city claim");
        h.assertTrue(restored.getProtectionCityAt(plot) == reloaded
                && restored.getProtectionCityAt(dimension, office) == reloaded
                && restored.getProtectionCityAt(dimension, pylon) == reloaded,
                "The restored protection lookup covers both estates and ordinary city land");
        h.assertTrue(!level.hasChunkAt(office), "Saving and loading estate metadata must not load its chunk");
        h.succeed();
    }
}
