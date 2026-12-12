package com.example.examplemod.city;

import com.example.examplemod.economy.EconomyManager;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public class LandPurchaseTest {
    @GameTest(template="auger_empty")
    public static void buyAcrossBands(GameTestHelper h) {
        var manager=new CityManager();
        var owner=UUID.randomUUID();
        var city=manager.createCity("Land",owner,BlockPos.ZERO);
        var bank=EconomyManager.get(h.getLevel());
        var id=city.getId();
        var dim=city.getPylonDimension();
        java.util.function.IntFunction<CityPlot> plot=x->new CityPlot(dim,x,0);
        java.util.function.LongPredicate charge=n->bank.spendTreasury(id,n);
        var first=IntStream.rangeClosed(1,9).mapToObj(plot).toList();
        h.assertTrue(manager.purchasePlots(city,owner,first,1,0,charge)==CityClaimResult.CLAIMED,"Pylon plus nine free");
        var bulk=IntStream.rangeClosed(10,21).map(x->31-x).mapToObj(plot).toList();
        h.assertTrue(LandPrices.total(LandPrices.breakdown(LandPrices.DEFAULT,10,12))==1500,"Tier breakdown");
        h.assertTrue(manager.purchasePlots(city,owner,bulk,10,1500,charge)==CityClaimResult.INSUFFICIENT_FUNDS,"No credit");
        bank.adminSetTreasury(id,2000);
        h.assertTrue(manager.purchasePlots(city,UUID.randomUUID(),bulk,10,1500,charge)==CityClaimResult.NO_PERMISSION,"Unauthorized");
        h.assertTrue(manager.purchasePlots(city,owner,bulk,10,1200,charge)==CityClaimResult.PRICE_CHANGED,"Incorrect quote");
        h.assertTrue(manager.purchasePlots(city,owner,List.of(plot.apply(10),plot.apply(12)),10,200,charge)==CityClaimResult.NOT_ADJACENT,"No islands");
        h.assertTrue(manager.purchasePlots(city,owner,List.of(plot.apply(10),plot.apply(10)),10,200,charge)==CityClaimResult.ALREADY_OWNED,"Duplicate");
        h.assertTrue(bank.treasury(id)==2000 && city.getClaimedPlotCount()==10,"Rejections preserve both balances");
        h.assertTrue(manager.purchasePlots(city,owner,bulk,10,1500,charge)==CityClaimResult.CLAIMED,"Reverse-ordered connected batch");
        h.assertTrue(manager.purchasePlots(city,owner,bulk,10,1500,charge)==CityClaimResult.ALREADY_OWNED,"Replay");
        h.assertTrue(manager.purchasePlots(city,owner,List.of(plot.apply(22)),10,100,charge)==CityClaimResult.PRICE_CHANGED,"Concurrent expansion");
        h.assertTrue(manager.purchasePlots(city,owner,IntStream.rangeClosed(22,25).mapToObj(plot).toList(),22,1000,charge)==CityClaimResult.LIMIT_REACHED,"Level cap");
        h.assertTrue(bank.treasury(id)==500 && city.getClaimedPlotCount()==22,"Exactly one debit");
        h.assertTrue(LandPrices.total(LandPrices.breakdown(LandPrices.DEFAULT,0,100))==116000,"Full price schedule");
        h.assertTrue(manager.releasePlot(city,owner,city.getPylonPlot())==CityClaimResult.KEEP_PYLON,"Pylon protected");
        h.assertTrue(manager.releasePlot(city,owner,plot.apply(10))==CityClaimResult.DISCONNECTED,"Bridge protected");
        h.assertTrue(manager.releasePlot(city,owner,plot.apply(21))==CityClaimResult.RELEASED,"Edge released");
        h.assertTrue(bank.treasury(id)==500 && city.getClaimedPlotCount()==21,"No refund");
        h.assertTrue(manager.purchasePlots(city,owner,List.of(plot.apply(21)),21,250,charge)==CityClaimResult.CLAIMED,"Price follows current holdings");
        h.succeed();
    }
}
