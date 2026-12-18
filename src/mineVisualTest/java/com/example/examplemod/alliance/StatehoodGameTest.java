package com.example.examplemod.alliance;

import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.community.MayorDesk;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.diplomacy.TreatyBook;
import com.example.examplemod.diplomacy.DiplomacyService;
import net.minecraft.nbt.CompoundTag;
import com.google.gson.JsonObject;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.example.examplemod.alliance.AllianceBook.Action.*;

/** Two mayors on an isolated NeoForge world. Votes cross the in-game and mayor desk APIs. */
@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class StatehoodGameTest {
    @GameTest(template = "auger_empty", timeoutTicks = 200)
    public static void stateLifecycle(GameTestHelper h) {
        var level = h.getLevel().getServer().overworld();
        var cities = CityManager.get(level);
        var economy = EconomyManager.get(level);
        var book = AllianceSavedData.get(level.getServer()).book;
        var first = cities.createCity("Harbour", UUID.randomUUID(), level.dimension().location(), new BlockPos(80751,70,80751));
        var second = cities.createCity("Valley", UUID.randomUUID(), level.dimension().location(), new BlockPos(81951,70,81951));
        h.assertTrue(first!=null && second!=null, "two cities");
        var a = first.getId();
        var b = second.getId();
        h.assertTrue(economy.adminSetTreasury(a, 500) && economy.adminSetTreasury(b, 10), "seed treasuries");
        command(h,first,CREATE,null,"Coast","created");
        var state = book.city(a);
        command(h,first,INVITE,b,"","proposed");
        desk(h,second,state,"ALLIANCE_ACCEPT");
        command(h,first,FOUND,a,"Each city retains its land.","proposed");
        desk(h,second,state,"YES");
        h.assertTrue(state.founded && a.equals(state.capital) && cities.hasPoliticalMembership(b), "live founding");
        h.assertTrue(!cities.allowsTerritoryAction(first,second.getOwner(),true), "no implicit land rights");
        command(h,first,CONTRIBUTE,null,"200","ok");
        command(h,first,DISSOLVE,null,"","treasury_not_empty");
        command(h,first,PAYOUT,b,"200","proposed");
        desk(h,second,state,"YES");
        h.assertTrue(economy.treasury(a)==300 && economy.treasury(b)==210
                && economy.states().balance(state.id)==0 && economy.states().history(state.id).size()==2,
                "retries do not duplicate treasury postings");
        var contracts=economy.treaties();
        var now=System.currentTimeMillis();
        var offer=new TreatyBook.Command(TreatyBook.Action.PROPOSE,null,0,b,TreatyBook.Kind.TRANSIT,
                null,14,30,"Crossing");
        h.assertTrue("ok".equals(contracts.apply(cities,first.getOwner(),first,offer,"Harbour",now)), "transport offer");
        var snapshot=new CompoundTag();
        DiplomacyService.snapshot(level.getServer(),cities,second,second.getOwner(),economy,now,snapshot);
        var row=snapshot.getList("Treaties",10).getCompound(0);
        h.assertTrue(row.getUUID("Next").equals(b) && !row.getBoolean("SignedByUs"),"recipient signs last");
        var signature=new TreatyBook.Command(TreatyBook.Action.SIGN,row.getUUID("Id"),row.getLong("Revision"),
                null,null,null,0,0,"");
        h.assertTrue("ok".equals(contracts.apply(cities,second.getOwner(),second,signature,"Valley",now))
                && "stale".equals(contracts.apply(cities,second.getOwner(),second,signature,"Valley",now)),
                "second signature once");
        h.assertTrue(economy.treasury(a)==330 && economy.treasury(b)==180 && cities.hasTreaty(a)
                && cities.hasTreaty(b) && !cities.allowsTerritoryAction(first,second.getOwner(),true),
                "payment on live accounts without land access");
        command(h,first,DISSOLVE,null,"","proposed");
        desk(h,second,state,"YES");
        h.assertTrue(book.get(state.id)==null && !cities.hasPoliticalMembership(a) && !cities.hasPoliticalMembership(b)
                && cities.getCity(a)==first && cities.getCity(b)==second && economy.treasury(b)==180
                && contracts.valid(TreatyBook.Kind.TRANSIT,a,b,now),
                "dissolution preserves independent cities and money");
        com.example.examplemod.city.WarCheck.server(h);
        h.succeed();
    }

    private static void command(GameTestHelper h, City city, AllianceBook.Action action, UUID target,
                                String text, String expected) {
        var level = h.getLevel().getServer().overworld();
        var data = AllianceSavedData.get(level.getServer());
        var directory = AllianceService.directory(CityManager.get(level));
        var state = data.book.city(city.getId());
        var cmd = new AllianceBook.Command(UUID.randomUUID(), action, state==null ? null : state.id, target,
                state==null ? 0 : state.revision, text, "", 0xD6B454, 1);
        String result = data.book.apply(cmd,city.getOwner(),directory.get(city.getId()),directory,city.getName(),
                System.currentTimeMillis(),EconomyManager.get(level).states());
        h.assertTrue(expected.equals(result), action+" returned "+result);
        data.setDirty();
    }

    private static void desk(GameTestHelper h, City city, AllianceBook.Alliance state, String action) {
        var args = new JsonObject();
        args.addProperty("alliance",state.id.toString());
        args.addProperty("revision",state.revision);
        if (action.equals("YES")) args.addProperty("vote",state.proposals.keySet().iterator().next().toString());
        UUID request = UUID.randomUUID();
        for (int i=0;i<2;i++) {
            String result = MayorDesk.execute(h.getLevel().getServer(),city.getOwner(),city.getId(),action,args,request);
            h.assertTrue("ok".equals(result), "desk "+action+" returned "+result);
        }
    }
}
