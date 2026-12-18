package com.example.examplemod.city;

import com.example.examplemod.city.WarView.*;
import com.example.examplemod.network.CampaignNetwork.*;
import com.example.examplemod.network.WarNetwork;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;

final class WarCampaignCheck {
    private static int assertions;
    private static void test(boolean ok,String name){if(!ok) throw new AssertionError(name);assertions++;}
    static void run(){
        var c=new WarCampaign();
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var ivan=UUID.randomUUID();var peter=UUID.randomUUID();var friend=UUID.randomUUID();
        var p=new CityPlot(Level.NETHER.location(),87,-23);
        long now=1_800_000_000_000L;
        c.event(new Log(now,"ACCEPT",a,null),0,false);
        for(int i=0;i<30;i++){
            now+=1000;
            c.sample(ivan,a,p,true,now);c.sample(friend,a,p,true,now);
            c.sample(ivan,a,p,true,now);
        }
        c.event(new Log(now,"CAPTURE",a,p),180050,true);
        for(int i=0;i<12;i++){
            c.event(new Log(now+=1000,"CONTEST",b,p),0,false);
            c.event(new Log(now+=1000,"CLEAR",b,p),0,false);
        }
        var original=c.page(0,UUID::toString);
        test(original.captures()==1 && original.returned()==1 && original.events().size()==2,"journal survives churn");
        test(original.soldiers().size()==2 && original.soldiers().stream().allMatch(s->s.returns()==1
                && s.assists()==1 && s.attack()==29000),"no double time or solo assist");
        test(Arrays.equals(c.changes(b,now-30_000),new int[]{0,1}),"offline losses");
        c.sample(peter,b,p,false,++now);
        c.event(new Log(now,"RESET",a,p),178000,false);
        var saved=c.save();
        c=new WarCampaign(); c.load(saved,List.of());
        var defence=c.page(0,UUID::toString);
        test(defence.repelled()==1 && defence.soldiers().stream().anyMatch(s->s.saves()==1),"last second save");
        c.sample(peter,b,p,false,++now);
        c.event(new Log(now,"RESET",a,p),178000,false);
        test(c.page(0,UUID::toString).soldiers().stream().filter(s->s.player().equals(peter)).findFirst().orElseThrow().saves()==1,
                "no farming repeated saves after reload");
        test(!c.casualty(peter,b,ivan,a,true,p,now),"death outside fight does not count");
        c.sample(peter,b,p,false,now+=1000);
        test(c.casualty(peter,b,ivan,a,true,p,now),"artillery attribution on objective");
        test(!c.casualty(peter,b,ivan,a,true,p,now),"single death");
        saved=c.save();c=new WarCampaign();c.load(saved,List.of());
        c.sample(peter,b,p,false,now+=30000);
        test(c.casualty(peter,b,ivan,a,true,p,now),"another death");
        var page=c.page(0,UUID::toString);
        test(page.soldiers().stream().anyMatch(s->s.artillery()==1 && s.kills()==1),"pair cooldown survives restart");
        for (int i=0;i<80;i++) c.event(new Log(now+=1000,"CAPTURE",a,p),180001,false);
        page=c.page(0,UUID::toString);
        test(page.pages()==2 && page.days().stream().mapToInt(WarCampaign.Day::captures).sum()==81,
                "daily tally spans multiple network pages");
        test(c.page(1,UUID::toString).events().getLast().kind().equals("ACCEPT"),"start accessible");
        test(WarCampaign.read(WarCampaign.write(page)).equals(page),"page codec");
        var war=UUID.randomUUID();
        var terms=new WarSettlement.Terms(b,4000,List.of(p));
        var order=new Order(2,war,WarSettlement.Command.PROPOSE,3,terms,null,0);
        var view=new WarView(p.dimension(),a,true,List.of(),List.of(),3,"view",now);
        var reply=new Reply(2,"ok",view,page,null,List.of(),1);
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try{
            Order.CODEC.encode(buf,order);
            test(order.equals(Order.CODEC.decode(buf)),"terms packet and dimension");
            Reply.CODEC.encode(buf,reply);
            test(reply.equals(Reply.CODEC.decode(buf)),"report packet");
            var request=new WarNetwork.Request(5,p.dimension(),Action.SURRENDER,war,3,b,16000,800);
            WarNetwork.Request.CODEC.encode(buf,request);
            test(WarNetwork.Request.CODEC.decode(buf).equals(request) && !buf.isReadable(),"quote packet");
        }finally{buf.release();}
        System.out.println("PASS: "+assertions+" campaign journal, assists, PVP cooldowns, days and network packets");
    }
}
