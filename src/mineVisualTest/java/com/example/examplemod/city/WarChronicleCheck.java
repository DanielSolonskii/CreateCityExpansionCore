package com.example.examplemod.city;

import com.example.examplemod.city.WarChronicle.*;
import com.example.examplemod.city.WarView.Log;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;

final class WarChronicleCheck {
    private static int assertions;
    private static void test(boolean ok,String name){if(!ok)throw new AssertionError(name);assertions++;}
    static void run(){
        var c=new WarCampaign();
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),p=UUID.randomUUID(),q=UUID.randomUUID(),enemy=UUID.randomUUID();
        var point=new CityPlot(Level.OVERWORLD.location(),-2,3);
        var pos=new BlockPos(point.centerX(),65,point.centerZ());
        long now=1_800_000_000_000L;
        var id=UUID.randomUUID();
        c.event(new Log(now,"DECLARE",a,null),0,false);
        c.event(new Log(now,"ACCEPT",b,null),0,false);
        c.event(new Log(now,"TARGET",a,point),0,false);
        for(int i=0;i<18;i++) {
            now+=1000;
            c.sample(p,a,point,true,now);c.sample(q,a,point,true,now);c.sample(enemy,b,point,false,now);
            if(i<15)test(!c.supplied(p,q,a,point,now),"delivery requires active service");
        }
        c.remember(p,"Mednik");
        c.remember(q,"cs0123456789abcd");
        var roster=c.page(0,player->"Builder").soldiers();
        test(roster.stream().anyMatch(s->s.player().equals(p) && s.name().equals("Mednik")),"stored nickname retained");
        test(roster.stream().anyMatch(s->s.player().equals(q) && s.name().equals("Builder")),"legacy fighter resolved");
        test(!c.supplied(p,p,a,point,now) && !c.supplied(p,enemy,a,point,now),"no self or enemy");
        test(!c.supplied(p,q,a,point,now+2000) && !c.supplied(p,q,a,point.offset(1,0),now),"stale or different objective");
        test(c.supplied(p,q,a,point,now) && !c.supplied(p,q,a,point,now),"one delivery per campaign");
        for(int i=0;i<5;i++)test(!c.fortified(p,a,point,now,pos,x->true),"no replacing one block");
        test(!c.fortified(p,a,point,now,pos.east(),x->true),"two walls");
        test(!c.fortified(p,a,point,now,pos.east(2),x->true),"three walls");
        test(!c.fortified(p,a,point,now,pos.east(3),x->!x.equals(pos)),"broken line");
        test(!c.fortified(p,a,point,now,pos.west(),x->true),"disconnected wall");
        test(c.fortified(p,a,point,now,pos,x->true),"intact wall");
        test(!c.fortified(p,a,point,now,pos.east(4),x->true),"no second credit");
        var live=c.edition(id,a,b,"West","East",0,null);
        test(live.end()==0 && live.roll().isEmpty(),"no live identity leak");
        var history=new WarChronicle();
        history.publish(live);
        test(history.empty(),"ongoing wars cannot award");
        c.event(new Log(now,"CAPTURE",a,point),180100,true);
        var loaded=new WarCampaign();
        loaded.load(c.save(),List.of());
        loaded.event(new Log(now+1,"VICTORY",a,null),0,false);
        var first=loaded.edition(id,a,b,"West","East",0,null);
        history.publish(first); history.publish(first);
        int four=Medal.ENGINEER.bit|Medal.SUPPLY.bit|Medal.ASSAULT.bit|Medal.LIBERATOR.bit;
        test(history.earned(id,p)==four,"support, assault and liberation persisted");
        test(history.earned(id,q)==5 && history.earned(id,enemy)==0,"only earned service");
        var fighter=new WarCampaign.Soldier(p,b,"Mednik",0,300000,0,0,2,0,0,1,1,1);
        var member=WarChronicle.contribution(fighter,0);
        test(member.marks()==(Medal.DEFENDER.bit|Medal.ARTILLERY.bit|Medal.WILL.bit),"defender, will and gunner");
        test(WarChronicle.contribution(new WarCampaign.Soldier(q,b,"",59000,0,0,0,0,0,0,20,3,0),0)==null,
                "kills alone do not add tours");
        var wars=new ArrayList<UUID>();
        for(int n=20;n>=2;n--){
            var uuid=new UUID(8,n);wars.add(uuid);
            history.publish(new Issue(uuid,a,b,"West","East",now+n,0,1,0,null,
                    List.of(new Entry(now+n,"PEACE",b)),List.of(member)));
        }
        test(history.earned(new UUID(8,3),p)==128 && history.earned(new UUID(8,4),p)==0,"veteran once in third war");
        var page=history.browse(p,a,id,0,List.of(),Set.copyOf(wars));
        test(page.index()==19 && page.awards().size()==8 && page.tours()==20 && !page.report(),"older than report ring");
        test(page.issue().roll().size()==2,"first edition retains two recipients");
        var displayed=ChronicleNetwork.displayPage(history.browse(q,a,id,0,List.of(),Set.copyOf(wars)),
                (player,name)->com.example.examplemod.auth.PlayerDisplayNames.orElse(player,name,"Builder"));
        test(displayed.name().equals("Builder") && displayed.issue().roll().stream()
                .anyMatch(m->m.player().equals(q) && m.name().equals("Builder")),"award case and roll resolve legacy names");
        test(page.issue().roll().stream().anyMatch(m->m.player().equals(q) && m.name().startsWith("cs")),
                "displaying awards does not rewrite the archive");
        test(history.browse(p,UUID.randomUUID(),null,1,List.of(),Set.of()).total()==0,"state filter");
        test(history.browse(p,b,null,Integer.MAX_VALUE,List.of(),Set.of()).index()==19,"page clamped");
        var t=new CompoundTag();history.save(t);
        var restored=new WarChronicle();
        restored.restore(t);
        test(page.equals(restored.browse(p,a,id,0,List.of(),Set.copyOf(wars))),"restart preserves awards");
        var corrupt=t.copy();corrupt.getList("WarChronicle",Tag.TAG_COMPOUND).add(new CompoundTag());
        var recovered=new WarChronicle();recovered.restore(corrupt);
        test(page.equals(recovered.browse(p,a,id,0,List.of(),Set.copyOf(wars))),"isolate damaged edition");
        var declined=new WarCampaign();
        declined.event(new Log(now,"DECLARE",a,null),0,false);
        declined.event(new Log(now+2000,"DECLINE",b,null),0,false);
        test(declined.edition(id,a,b,"West","East",0,null)==null,"no fictitious war");
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try{
            var ask=new ChronicleNetwork.Request(5,p,a,id,19);
            var reply=new ChronicleNetwork.Reply(5,page);
            ChronicleNetwork.Request.CODEC.encode(buf,ask);ChronicleNetwork.Reply.CODEC.encode(buf,reply);
            test(ask.equals(ChronicleNetwork.Request.CODEC.decode(buf)) && reply.equals(ChronicleNetwork.Reply.CODEC.decode(buf))
                    && !buf.isReadable(),"chronicle packets");
        }finally{buf.release();}
        System.out.println("PASS: "+assertions+" chronicle, eight medals, support, migration and award replay checks");
    }
}
