package com.example.examplemod.cargo.center;

import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import com.mojang.authlib.GameProfile;
import java.util.*;

/** Opt-in companion to localShopCounter. No test accounts, rules or event listeners ship in the mod. */
@EventBusSubscriber(modid="createcityexpansioncore")
@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class ExchangeTiming {
    static boolean active,measuring;
    static long setupNs,policyNs;
    static long start;
    static int views;
    static ServerPlayer guest;
    static List<Long> elapsed=new ArrayList<>();
    static List<UUID> items;
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void pre(ServerTickEvent.Pre e){
        measuring=active;
        start=System.nanoTime();
        if(active && elapsed.size()%80==0){
            for(int i=0;i<8;i++){
                var q=new CompoundTag();q.putString("Section","trade_contracts");q.putString("Focus","MARKET_BOARD");
                q.putUUID("Selected",items.get(views%items.size()));
                var data=MasterCityCenter.snapshot(guest,q);
                if(data.getInt("Total")!=128)throw new AssertionError("incomplete board");
                data.hashCode();data.copy();views++;
            }
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void post(ServerTickEvent.Post e){
        if(active && !measuring)setupNs=System.nanoTime()-start;
        if(measuring)elapsed.add(System.nanoTime()-start);
    }
    @GameTest(template="auger_empty",timeoutTicks=1300,batch="shop_pickup")
    public static void cityTiming(GameTestHelper test){
        var level=test.getLevel();var server=level.getServer();var b=MasterCityTradeService.book(server);
        test.startSequence().thenWaitUntil(()->test.assertTrue(b.binding()!=null&&b.policies().size()==1&&!b.enabled(),"Await initial city shop trade"))
        .thenExecute(()->{
            guest=new ServerPlayer(server,level,new GameProfile(UUID.randomUUID(),"GuestLoad"),ClientInformation.createDefault());
            long begin=System.nanoTime();
            int n=1;
            for(var item:BuiltInRegistries.ITEM){
                if(item==Items.IRON_INGOT||item==Items.AIR)continue;
                var stack=new ItemStack(item);
                if(MasterCityCatalog.prohibited(stack))continue;
                var policy=new MasterCityTradeBook.Policy(UUID.randomUUID(),"Sample "+n,(CompoundTag)stack.save(server.registryAccess()),MasterCityTradeBook.Direction.EXPORT,64,128,16,128,10,20,3,false,"City",0,3_600_000,20);
                b.policy(policy,null);if(++n==128)break;
            }
            policyNs=System.nanoTime()-begin;
            items=b.policies().stream().map(MasterCityTradeBook.Policy::id).toList();
            b.configureBudget(50_000,null);b.enabled(true,null);
            active=true;
            MasterCityTradeService.run(server,null);
        }).thenIdle(650).thenExecute(()->{
            active=false;b.enabled(false,null);
            int measured=(int)items.stream().filter(id->b.market(id).isPresent()).count();
            System.out.printf(Locale.ROOT,"SETUP first tick=%.3f ms, register 127 rules=%.3f ms%n",setupNs/1e6,policyNs/1e6);
            Collections.sort(elapsed);int n=elapsed.size();
            System.out.printf(Locale.ROOT,"TIMING samples=%d policies=%d contracts=%d chart_views=%d median=%.3f ms p95=%.3f ms p99=%.3f ms max=%.3f ms over50=%d%n",
                n,measured,b.mapCandidates(128).size(),views,elapsed.get(n/2)/1e6,elapsed.get((int)(.95*n))/1e6,elapsed.get((int)(.99*n))/1e6,elapsed.get(n-1)/1e6,elapsed.stream().filter(v->v>50_000_000L).count());
            test.assertTrue(n>=640&&measured==128&&views>=64&&b.mapCandidates(128).size()==128,"measured every commodity");
        }).thenSucceed();
    }
}
