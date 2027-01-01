package com.example.examplemod.diplomacy;

import com.example.examplemod.cargo.center.*;
import com.example.examplemod.city.*;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.estate.Estate;
import com.example.examplemod.estate.EstateManager;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;

import static com.example.examplemod.diplomacy.TreatyBook.Action.*;
import static com.example.examplemod.diplomacy.TreatyBook.Kind.*;
import com.example.examplemod.diplomacy.TreatyBook.*;

/** Real city, protection, commerce, toll, account and NBT implementations. */
public final class DiplomacyCheck {
    private int checks;
    private long now=System.currentTimeMillis();
    private final CityManager cities=new CityManager();
    private final EconomyManager economy=new EconomyManager();
    private final TreatyBook book=economy.treaties();
    private final City a=city("Port",0), b=city("Hill",400), c=city("Docks",800);
    private final UUID worker=UUID.randomUUID();
    private final BlockPos office=new BlockPos(-400,64,0);
    private final Estate estate=new Estate(UUID.randomUUID(),a.getId(),"Mine",Level.OVERWORLD.location(),office,1,
            Set.of(CityPlot.at(Level.OVERWORLD.location(),office)));
    private City city(String name,int x) {
        return cities.createCity(name,UUID.randomUUID(),new BlockPos(x,64,0));
    }
    private void check(boolean value,String what) {
        if (!value) throw new AssertionError(what);
        checks++;
    }
    private void send(City party,Command cmd,String result) {
        String response=book.apply(cities,party.getOwner(),party,cmd,party.getName(),now);
        check(result.equals(response),cmd.action()+" expected "+result+" got "+response);
    }
    private Command offer(Kind kind,long fee) {
        return new Command(PROPOSE,null,0,b.getId(),kind,kind.land()?estate.id():null,2,fee,"Terms");
    }
    private Command order(Pact p, Action action) {
        return new Command(action,p.id,p.revision,null,null,null,0,0,"");
    }
    private Pact find(Kind kind) {
        return book.current().stream().filter(p->p.kind==kind).findFirst().orElseThrow();
    }
    private void land() {
        cities.attachTreaties(()->book);
        a.setLevel(3);
        b.addMember(worker);
        check(economy.adminSetTreasury(a.getId(),100) && economy.adminSetTreasury(b.getId(),800),"city funds");
        check(cities.estates().reserve(estate,a.getOwner())==EstateManager.Reservation.OK,"remote estate");
        var site=cities.territoryAt(estate.dimension(),office);
        check(!site.allows(cities,worker,true),"closed before signing");
        send(a,offer(LEASE,-1),"invalid");
        send(a,new Command(PROPOSE,null,0,a.getId(),TRADE,null,1,1,""),"invalid");
        send(b,new Command(PROPOSE,null,0,a.getId(),LEASE,estate.id(),1,1,""),"invalid");
        check(book.apply(cities,worker,b,offer(TRADE,0),"worker",now).equals("permission"),"residents cannot bind city");
        send(a,offer(LEASE,920),"ok");
        var p=find(LEASE);
        var original=order(p,SIGN);
        send(a,original,"permission");
        send(c,original,"permission");
        send(b,original,"insufficient");
        check(!site.allows(cities,worker,true) && economy.treasury(b.getId())==800 && p.revision==1,"failed fee atomic");
        send(b,new Command(COUNTER,p.id,p.revision,c.getId(),TRADE,null,7,310,"Revised terms"),"ok");
        check(p.owner.equals(a.getId()) && p.guest.equals(b.getId()) && p.kind==LEASE
                && p.next.equals(a.getId()) && p.days==7 && p.estate.equals(estate.id()),"counter never changes parties or subject");
        send(b,original,"stale");
        send(b,order(p,SIGN),"permission");
        var signature=order(p,SIGN);
        send(a,signature,"ok");
        send(a,signature,"stale");
        check(economy.treasury(a.getId())==410 && economy.treasury(b.getId())==490,"one payment on second signature");
        check(site.allows(cities,worker,true) && site.allows(cities,worker,false)
                && !site.allows(cities,c.getOwner(),true) && !cities.allowsTerritoryAction(a,worker,true),
                "lease applies only to guest residents at this holding");
        send(a,offer(MANAGEMENT,0),"conflict");
        check(!cities.estates().release(estate.id(),a.getOwner()) && cities.removeCityByOwner(b.getOwner())==null,
                "cannot orphan a contract");
        check(!book.permits(cities,estate,worker,p.expires),"no grace period beyond deadline");
        send(a,order(p,END),"ok");
        send(a,order(p,END),"permission");
        check(site.allows(cities,worker,true),"one party cannot terminate early");
        send(a,order(p,CANCEL_END),"ok");
        send(b,order(p,END),"ok");
        send(a,order(p,END),"ok");
        check(!site.allows(cities,worker,true) && economy.treasury(b.getId())==490,"ended without refund");
        send(a,offer(MANAGEMENT,0),"ok");
        p=find(MANAGEMENT);
        UUID deputy=UUID.randomUUID();
        b.addMember(deputy,CityMember.Role.ADMIN);
        check(book.apply(cities,deputy,b,order(p,SIGN),"deputy",now).equals("ok")
                && site.allows(cities,deputy,true),"deputy signs and manages the estate");
        b.setMemberRole(deputy,CityMember.Role.RESIDENT);
        check(!site.allows(cities,deputy,true)
                && book.apply(cities,deputy,b,order(p,END),"former deputy",now).equals("permission"),
                "demotion revokes treaty powers immediately");
        check(site.allows(cities,b.getOwner(),true) && !site.allows(cities,worker,true),"manager only");
        var grant=new Command(GRANT,p.id,p.revision,worker,null,null,0,0,"");
        send(a,grant,"permission");
        send(b,grant,"ok");
        check(site.allows(cities,worker,true),"delegated builder");
        send(b,new Command(REVOKE,p.id,p.revision,worker,null,null,0,0,""),"ok");
        check(!site.allows(cities,worker,true),"instant revocation");
        send(b,new Command(GRANT,p.id,p.revision,worker,null,null,0,0,""),"ok");
        b.removeMember(worker);
        check(!site.allows(cities,worker,true),"departure removes permit");
        b.addMember(worker);
        check(!site.allows(cities,worker,true),"no resurrection on immediate rejoin before sweep");
    }

    private void tradeAndRail() {
        var port=new OwnerRef(OwnerRef.Kind.CITY,a.getId());
        var hill=new OwnerRef(OwnerRef.Kind.CITY,b.getId());
        var cargo=economy.cargo();
        var item=new CompoundTag();
        item.putString("id","minecraft:iron_ingot");
        var listing=cargo.publish(UUID.randomUUID(),a.getOwner(),port,UUID.randomUUID(),item,"Iron",50,25);
        check(cargo.goodsPrice(listing,hill,4)==100,"normal quote");
        send(a,offer(TRADE,0),"ok");
        var sale=find(TRADE);
        send(b,order(sale,SIGN),"ok");
        long price=cargo.goodsPrice(listing,hill,4);
        check(price==90 && cargo.goodsPrice(listing,OwnerRef.player(hill.id()),4)==100
                && cargo.goodsPrice(listing,port,4)==100,"trade between cities only");
        var shipment=UUID.randomUUID();
        var order=cargo.reserve(shipment,hill,port,shipment,listing.id(),4,price,List.of());
        check(order.goods()==90 && economy.treasury(b.getId())==400,"honours negotiated price");
        send(a,order(sale,END),"ok");
        send(b,order(sale,END),"ok");
        try {
            cargo.reserve(UUID.randomUUID(),hill,port,UUID.randomUUID(),listing.id(),4,price,List.of());
            throw new AssertionError("obsolete quote accepted");
        } catch (IllegalArgumentException expected) {
            check(cargo.goodsPrice(listing,hill,4)==100 && economy.treasury(b.getId())==400,
                    "stale discounted quote rejected before charge");
        }
        var tolls=economy.roadTolls();
        var track=new RailGeometry.Span("west",0,100);
        tolls.register(UUID.randomUUID(),port,"West",100,List.of(track));
        check(tolls.estimate(List.of(track),hill)==10,"normal road cost");
        send(a,offer(TRANSIT,0),"ok");
        var pass=find(TRANSIT);
        send(b,order(pass,SIGN),"ok");
        check(tolls.estimate(List.of(track),hill)==0 && tolls.estimate(List.of(track),OwnerRef.player(hill.id()))==10,
                "city toll exemption not a private pass");
        var frozen=tolls.quotedCharges(track,hill);
        check(frozen.size()==1 && frozen.getFirst().rate()==0,"rate frozen at booking");
        tolls.travel(UUID.randomUUID(),hill,tolls.charges(track));
        check(economy.treasury(b.getId())==400 && tolls.debts().isEmpty(),"no new debt during transit");
        var raw=new CompoundTag();
        book.save(raw);
        var recovered=new EconomyManager().treaties();
        recovered.load(raw.copy());
        check(recovered.available() && recovered.valid(TRANSIT,a.getId(),b.getId(),now)
                && !recovered.valid(TRANSIT,b.getId(),a.getId(),now)
                && recovered.permits(cities,estate,b.getOwner(),now),"rights survive restart");
        check(recovered.history().iterator().next().getString("Action").equals("SIGN"),"history survives");
        raw.getCompound("Diplomacy").putInt("Version",99);
        var protectedLedger=new EconomyManager().treaties();
        protectedLedger.load(raw.copy());
        var saved=new CompoundTag();
        protectedLedger.save(saved);
        check(!protectedLedger.available() && saved.equals(raw) && !protectedLedger.permits(cities,estate,b.getOwner(),now),
                "future format quarantined");
        var projection=new CompoundTag();
        DiplomacyService.snapshot(null,cities,c,c.getOwner(),economy,now,projection);
        check(projection.getList("Treaties",10).isEmpty() && projection.getList("History",10).isEmpty(),"third party privacy");
        book.reconcile(cities,pass.expires);
        check(!cities.estateUnderTreaty(estate.id()) && !book.valid(TRANSIT,a.getId(),b.getId(),pass.expires)
                && tolls.estimate(List.of(track),hill)==10,"expired rights, normal quote");
        tolls.travel(UUID.randomUUID(),hill,tolls.charges(track));
        check(economy.treasury(b.getId())==390 && economy.treasury(a.getId())==420,"tolls resume");
        check(book.history().iterator().next().getString("Action").equals("EXPIRED"),"expired recorded");
    }

    private void proposals() {
        check(cities.setTrusted(a.getId(),b.getId(),true)
                && book.history().iterator().next().getString("Action").equals("TRUST"),"trust logged");
        check(cities.setTerritoryAccess(a.getId(),b.getId(),a.getOwner(),true)
                && book.history().iterator().next().getString("Action").equals("OPEN"),"direct permission logged");
        var last=book.history().iterator().next().getUUID("Id");
        check(!cities.setTrusted(a.getId(),b.getId(),true)
                && !cities.setTerritoryAccess(a.getId(),b.getId(),worker,false)
                && last.equals(book.history().iterator().next().getUUID("Id")),"no audit entry on denial or no-op");
        check(cities.setTrusted(a.getId(),b.getId(),false)
                && book.history().iterator().next().getString("Action").equals("UNTRUST")
                && cities.grantsTerritoryAccess(a.getId(),b.getId()),"trust withdrawal is independent");
        check(cities.setTerritoryAccess(a.getId(),b.getId(),a.getOwner(),false)
                && book.history().iterator().next().getString("Action").equals("CLOSE"),"revocation logged");
        send(a,offer(LEASE,0),"ok");
        var p=find(LEASE);
        send(b,order(p,DECLINE),"ok");
        send(a,offer(TRADE,0),"ok");
        p=find(TRADE);
        send(a,order(p,WITHDRAW),"ok");
        send(a,offer(TRADE,0),"ok");
        p=find(TRADE);
        book.reconcile(cities,p.expires);
        send(b,order(p,SIGN),"missing");
        send(a,offer(TRADE,0),"ok");
        p=find(TRADE);
        check(b.transferOwnership(b.getOwner(),worker),"new mayor");
        send(b,order(p,SIGN),"missing");
        check(book.history().iterator().next().getString("Action").equals("CANCELLED"),"changed mayor cancels stale offer");
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            var request=new DiplomacyNetwork.Request(UUID.randomUUID(),offer(MANAGEMENT,783));
            DiplomacyNetwork.Request.CODEC.encode(buf,request);
            check(request.equals(DiplomacyNetwork.Request.CODEC.decode(buf)) && !buf.isReadable(),"bounded request");
            var out=new CompoundTag();
            DiplomacyService.snapshot(null,cities,a,a.getOwner(),economy,now,out);
            var state=new DiplomacyNetwork.State(out);
            DiplomacyNetwork.State.CODEC.encode(buf,state);
            check(state.equals(DiplomacyNetwork.State.CODEC.decode(buf)) && !buf.isReadable()
                    && out.getList("History",10).size()>12,"personal snapshot and history");
        } finally { buf.release(); }
    }

    public static void run() {
        var test=new DiplomacyCheck();
        test.land();
        test.tradeAndRail();
        test.proposals();
        System.out.println("PASS: "+test.checks+" treaty, land rights, signature, cargo, rail, account and persistence checks");
    }
}
