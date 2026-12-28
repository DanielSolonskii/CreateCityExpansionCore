package com.example.examplemod.outpost;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.alliance.AllianceSavedData;
import com.example.examplemod.alliance.AllianceService;
import com.example.examplemod.city.City;
import com.example.examplemod.economy.EconomyManager;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.UUID;

import static com.example.examplemod.alliance.AllianceBook.Action.*;

/** Exercise ownership using the server's real city directory, council votes and state ledger. */
public final class OutpostStateCheck {
    public static void verify(GameTestHelper h) {
        var ctx = new OutpostCampaign(h.getLevel());
        var dimension = ctx.world.dimension().location();
        var capital = ctx.cities.createCity("Larchport", UUID.randomUUID(), dimension, new BlockPos(-145125, 70, 51125));
        var garrison = ctx.cities.createCity("Coppervale", UUID.randomUUID(), dimension, new BlockPos(-146325, 70, 51125));
        var rival = ctx.cities.createCity("Millbank", UUID.randomUUID(), dimension, new BlockPos(-147525, 70, 51125));
        h.assertTrue(capital != null && garrison != null && rival != null, "State check cities missing");
        var book = AllianceSavedData.get(ctx.world.getServer()).book;
        h.assertTrue(ctx.politics == book, "Campaign did not bind the level's alliance book");
        UUID a = capital.getId(), b = garrison.getId(), c = rival.getId();
        var site = new OutpostSite(new BlockPos(-148725, 70, 51125), true, false);
        site.capture(b, ctx.state(b), ctx.now - OutpostRules.TRUCE, garrison.getName());
        site.level = 4;
        site.fitted = 3;
        site.localStock = 10;

        outpostVote(h, ctx, capital, null, CREATE, null, "Iron Coast", "created");
        var state = book.city(a);
        outpostVote(h, ctx, capital, state, INVITE, b, "", "proposed");
        outpostVote(h, ctx, garrison, state, ACCEPT, null, "", "ok");
        ctx.reconcile(site);
        h.assertTrue(site.own(b, null) && site.state == null && ctx.state(b) == null,
                "A draft took control before the founding vote");
        outpostVote(h, ctx, capital, state, FOUND, a, "Common defence.", "proposed");
        outpostVote(h, ctx, garrison, state, YES, null, "", "voted");
        ctx.reconcile(site);
        h.assertTrue(state.founded && a.equals(state.capital) && b.equals(site.garrison)
                && state.id.equals(site.state) && site.own(a, ctx.state(a)) && !site.own(b, null),
                "Founding did not convert title while retaining the garrison");

        // A live challenge opens exactly when protection ends and closes exclusively.
        site.challenger = c;
        site.opens = ctx.now;
        site.closes = ctx.now + OutpostRules.HOUR;
        ctx.reconcile(site);
        h.assertTrue(!OutpostRules.eligible(site, c, null, site.opens - 1)
                && OutpostRules.eligible(site, c, null, site.opens)
                && OutpostRules.eligible(site, c, null, site.closes - 1)
                && !OutpostRules.eligible(site, c, null, site.closes)
                && !OutpostRules.eligible(site, a, state.id, ctx.now), "State assault boundaries");
        outpostVote(h, ctx, capital, state, INVITE, c, "", "proposed");
        outpostVote(h, ctx, garrison, state, YES, null, "", "voted");
        outpostVote(h, ctx, rival, state, ACCEPT, null, "", "ok");
        ctx.reconcile(site);
        h.assertTrue(site.challenger == null && site.opens == 0 && site.closes == 0
                && site.own(c, ctx.state(c)) && !OutpostRules.eligible(site, c, ctx.state(c), ctx.now),
                "An attacker joining the owner retained its assault");

        site.nationalStock = 14;
        outpostVote(h, ctx, garrison, state, LEAVE, null, "", "left");
        ctx.reconcile(site);
        h.assertTrue(ctx.state(b) == null && state.id.equals(site.state) && a.equals(site.garrison)
                && !site.own(b, null) && site.nationalStock == 14, "Departure did not transfer the garrison");
        site.challenger = b;
        site.opens = ctx.now - OutpostRules.HOUR;
        site.closes = ctx.now;
        ctx.reconcile(site);
        h.assertTrue(site.challenger == null && !OutpostRules.eligible(site, b, null, ctx.now),
                "Expired challenge survived reconciliation");

        outpostVote(h, ctx, capital, state, DISSOLVE, null, "", "proposed");
        outpostVote(h, ctx, rival, state, YES, null, "", "voted");
        ctx.reconcile(site);
        ctx.reconcile(site);
        h.assertTrue(book.get(state.id) == null && ctx.state(a) == null && site.state == null
                && site.own(a, null) && !site.own(b, null) && !site.own(c, null)
                && site.localStock == 24 && site.nationalStock == 0, "Dissolution settlement was not idempotent");
        h.assertTrue(site.level == 4 && site.active(1) && site.active(2) && site.captures == 1
                && site.protectedUntil == ctx.now, "Political changes reset upgrades or awarded a new truce");
    }

    private static void outpostVote(GameTestHelper h, OutpostCampaign ctx, City city, AllianceBook.Alliance state,
                                    AllianceBook.Action action, UUID target, String text, String expected) {
        var data = AllianceSavedData.get(ctx.world.getServer());
        var directory = AllianceService.directory(ctx.cities);
        if (action == YES) {
            h.assertTrue(state.proposals.size() == 1, "Expected exactly one open motion");
            target = state.proposals.keySet().iterator().next();
        }
        var command = new AllianceBook.Command(UUID.randomUUID(), action, state == null ? null : state.id,
                target, state == null ? 0 : state.revision, text, "", 0x617984, 1);
        var result = data.book.apply(command, city.getOwner(), directory.get(city.getId()), directory,
                city.getName(), ctx.now, EconomyManager.get(ctx.world).states());
        h.assertTrue(expected.equals(result), city.getName() + " " + action + " returned " + result);
        data.setDirty();
    }
}
