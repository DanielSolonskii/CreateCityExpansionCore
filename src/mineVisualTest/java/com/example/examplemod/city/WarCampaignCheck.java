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
        WarReconCheck.run();
        WarChronicleCheck.run();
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
        for(var kind:List.of("VICTORY","TRIUMPH","SUPREMACY","BLOCKADE","END_ABSENCE","PEACE")) {
            var history=new WarCampaign();
            history.event(new Log(now,"ACCEPT",b,null),0,false);
            history.event(new Log(now+1,"CAPTURE",a,p),180000,false);
            for(int i=1;i<=110;i++)history.event(new Log(now+2+i,"PEACE_OFFER",a,null),0,false);
            history.event(new Log(now+500,"REPULSE",b,null),0,false);
            history.event(new Log(now+600,kind,b,null),0,false);
            boolean peace=kind.equals("PEACE");
            if(!peace) history.event(new Log(now+60_000,"ANNEX",b,null),0,false);
            var restored=new WarCampaign();
            var stored=history.save();
            test(!stored.contains("Highlights"),"derived events never duplicate saved history");
            restored.load(stored,List.of());
            var summary=restored.page(0,UUID::toString);
            test(summary.moments().equals(restored.page(2,UUID::toString).moments())
                    && summary.moments().size()==(peace?4:5) && summary.moments().get(1).kind().equals("CAPTURE")
                    && summary.moments().get(2).kind().equals("REPULSE"),"milestones are independent of page");
            test(summary.equals(WarCampaign.read(WarCampaign.write(summary))),"milestone codec");
            var winner=peace?null:b;
            var battle=new Battle(war,a,b,Phase.FINISHED,1,null,null,0,0,now+600,0,0,0,List.of(),winner,
                    null,0,0,List.of(),24000,10000,3000,peace?0:7000);
            var terms0=new WarSettlement.Terms(a,peace?1100:0,List.of(p));
            var map=new WarSettlement.View(war,a,b,1,winner,0,null,terms0,3,3,List.of(),0,0);
            var result=WarEpilogue.describe(battle,summary,map,b);
            test(result.duration()==600 && result.reason().equals(kind) && result.area()==2500
                    && result.tone()==(peace?WarEpilogue.Tone.PEACE:WarEpilogue.Tone.VICTORY),"winner or peace "+kind);
            test(result.assessed()==(peace?1100:37000) && result.debt()==(peace?0:7000),"treaty or charge, debt not counted twice");
            test(WarEpilogue.describe(battle,summary,map,null).tone()==(peace?WarEpilogue.Tone.PEACE:WarEpilogue.Tone.RESULT)
                    && WarEpilogue.describe(battle,summary,map,a).tone()==(peace?WarEpilogue.Tone.PEACE:WarEpilogue.Tone.DEFEAT),
                    "observer and defeated party");
        }
        for(var kind:List.of("CANCELLED","DECLINE","WITHDRAW","EXPIRED","WAIVE","ANNEX","LAPSED"))
            test(!WarEpilogue.decision(kind),"not a public end "+kind);
        var fighter=new WarCampaign.Soldier(ivan,a,"Ivan",0,0,0,0,0,0,0,99,0,20);
        test(WarEpilogue.merit(fighter)==0,"kill farming has no award value");
        var medals=WarEpilogue.describe(new Battle(war,a,b,Phase.FINISHED,1,null,null,0,0,now,0,0,0,List.of(),a),
                new WarCampaign.Page(now-1000,now,0,0,0,1,0,List.of(new Log(now,"VICTORY",a,null)),
                        List.of(fighter,new WarCampaign.Soldier(friend,a,"Friend",30000,0,1,0,0,0,1,0,0,0),
                                new WarCampaign.Soldier(peter,b,"Peter",0,15000,0,0,1,1,0,0,0,0))),null,null);
        test(medals.first().player().equals(friend) && medals.second().player().equals(peter),"honours both sides");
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
            var news=new Bulletin(war,WarEpilogue.Tone.DEFEAT,"Медная республика","Северный союз",0,true);
            Bulletin.CODEC.encode(buf,news);
            OpenReport.CODEC.encode(buf,new OpenReport(war));
            test(news.equals(Bulletin.CODEC.decode(buf)) && OpenReport.CODEC.decode(buf).war().equals(war),
                    "public bulletin and exact campaign link");
            var request=new WarNetwork.Request(5,p.dimension(),Action.SURRENDER,war,3,b,16000,800);
            WarNetwork.Request.CODEC.encode(buf,request);
            test(WarNetwork.Request.CODEC.decode(buf).equals(request) && !buf.isReadable(),"quote packet");
        }finally{buf.release();}
        System.out.println("PASS: "+assertions+" campaign journal, assists, PVP cooldowns, days and network packets");
    }
}
