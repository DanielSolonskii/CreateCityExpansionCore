package com.example.examplemod.cargo.center;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

/** Checks the actual exchange wire projection, including old snapshots and quote retention. */
public final class MasterExchangeCheck {
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}

    public static void main(String[] args) {
        MasterCityTradeBook.Accounts accounts=new MasterCityTradeBook.Accounts(){
            public long maximum(){return 1_000_000;} public void dirty(){}
        };
        var book=new MasterCityTradeBook(accounts);
        var city=UUID.randomUUID();
        var counter=UUID.randomUUID();
        var buffer=new CargoInfrastructure.Location(ResourceLocation.parse("minecraft:overworld"),BlockPos.ZERO);
        book.bind(new MasterCityTradeBook.Binding(city,UUID.randomUUID(),UUID.randomUUID(),buffer,UUID.randomUUID()),null);
        book.storefront(counter,null);
        var item=new CompoundTag();item.putString("id","minecraft:iron_ingot");
        var p=new MasterCityTradeBook.Policy(UUID.randomUUID(),"Iron",item,MasterCityTradeBook.Direction.BOTH,
                100,200,50,100,10,20,50,false,"Morzhgrad",60_000,3_600_000,25);
        book.time(60_000,1);
        book.policy(p,null);book.configureBudget(10_000,null);book.enabled(true,null);
        var blank=MasterExchangeView.instrument(book,p,false);
        check(blank.getList("History",Tag.TAG_LONG_ARRAY).isEmpty(),"empty chart invents no prices");
        var first=book.measure(p,0,0,0,0);
        var contract=book.createContract(UUID.randomUUID(),p.id(),12,"Iron order",12_000_000,null);
        for(int i=1;i<=64;i++){
            book.time(60_000L*(i+1),1);
            book.measure(p,i,7,30,0);
        }
        var projected=MasterExchangeView.instrument(book,p,false);
        var history=projected.getList("History",Tag.TAG_LONG_ARRAY);
        check(!projected.contains("Stock")&&!projected.contains("Quota")&&!projected.contains("Target"),"public fields");
        check(history.size()==48,"bounded chart");
        var last=history.getLongArray(47);
        check(last.length==5&&last[0]==book.now()&&last[1]<first.bid()&&last[2]>last[1]&&last[3]==29&&last[4]==30,"timestamp, bid, ask, demand, supply");
        check(projected.getLong("ContractPrice")==first.bid()&&projected.getUUID("Contract").equals(contract.id()),"contract keeps agreed rate");
        var update=CenterDelta.diff(blank,projected);
        check(CenterDelta.apply(blank,update).equals(projected),"chart delta");
        var admin=MasterExchangeView.instrument(book,p,true);
        check(admin.getInt("Stock")==64&&admin.getInt("Inbound")==7&&admin.getInt("Used")==12,"admin facts");
        var restored=new MasterCityTradeBook(accounts);
        restored.load(book.save());
        check(counter.equals(restored.storefront()),"address after restart");
        check(MasterExchangeView.instrument(restored,p,true).equals(admin),"no quote changes after restart");
        check(MasterExchangeView.editor(restored.policy(p.id()).orElseThrow()).equals(MasterExchangeView.editor(p)),"editor round trip");
        var range=MasterCityRates.preview(10,20,25,true,1_000_000);
        check(range.maxBid()==first.bid()&&range.minAsk()>range.maxBid(),"editor agrees with active bid and spread");
        book.closeContract(contract.id(),false,null);
        for(int i=0;i<60;i++){
            var record=book.createContract(UUID.randomUUID(),p.id(),1,"Archive "+i,12_000_000,null);
            book.closeContract(record.id(),false,null);
        }
        var q=new CompoundTag();q.putInt("Page",1);
        q.putUUID("Selected",MasterCityTradeService.stable("settings"));
        var page=MasterLedgerPage.read(book,q);
        check(page.page()==1&&page.total()==62&&page.ids().size()==30&&page.requested().size()==31,"paged history preserves a selected item");
        q.putString("Search","archive 13");
        var search=MasterLedgerPage.read(book,q);
        check(search.total()==1&&search.page()==0&&search.selected()==null,"ledger search across older contracts");
        book.bind(new MasterCityTradeBook.Binding(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),buffer,UUID.randomUUID()),null);
        check(book.storefront()==null,"different city cannot inherit pickup address");
        System.out.println("PASS: live price chart, public privacy, fixed contract, delta, editor, counter and restart");
    }
}
