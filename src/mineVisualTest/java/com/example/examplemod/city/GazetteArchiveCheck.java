package com.example.examplemod.city;

import com.example.examplemod.network.GazetteEditionPayload;
import com.example.examplemod.network.NewsNetwork;
import com.example.examplemod.network.WarNetwork;
import java.util.Set;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;

public final class GazetteArchiveCheck {
    public static void run() {
        var manager = new CityManager();
        UUID oldMayor = UUID.randomUUID(), newMayor = UUID.randomUUID();
        var city = manager.createCity("Port",oldMayor,BlockPos.ZERO);
        var rural = manager.createCity("Vale",UUID.randomUUID(),new BlockPos(1000,64,0));
        var audit = new CompoundTag();
        audit.putUUID("City",city.getId());
        audit.putUUID("Actor",oldMayor);
        audit.putUUID("Target",newMayor);
        audit.putLong("Time",1000);
        audit.putString("Action","ownership_transferred");
        var paper = new CityGazette();
        paper.importArchive(manager,List.of(audit),id -> id.equals(oldMayor) ? "Alex" : "Sam");
        var mayor = paper.edition(city.getId()).getFirst();
        if (!mayor.equals(new CityGazette.Story(CityGazette.Kind.LEADER,"Alex","Port","Sam",1000))
                || paper.edition(rural.getId()).getFirst().kind()!=CityGazette.Kind.CITY_REGISTER)
            throw new AssertionError("dated archive and undated register");
        paper = CityGazette.load(paper.save(new CompoundTag(),null),null);
        paper.importArchive(manager,List.of(audit),id -> "unused");
        if (paper.edition(city.getId()).size()!=1) throw new AssertionError("archive imported twice");
        paper.publish(CityGazette.Kind.FIRST_SERVICE,null,UUID.randomUUID(),"Coast","Port","Vale",2000);
        paper.publish(CityGazette.Kind.ALLY,city.getId(),oldMayor,"Port","League","4",3000);
        paper.publish(CityGazette.Kind.LEVEL,city.getId(),oldMayor,"Port","2","2",4000);
        if (paper.edition(rural.getId()).size()!=3) throw new AssertionError("edition scope");
        var payload = new GazetteEditionPayload.V3(new GazetteEditionPayload(1,paper.edition(city.getId())));
        var wire = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            GazetteEditionPayload.V3.CODEC.encode(wire,payload);
            if (!payload.equals(GazetteEditionPayload.V3.CODEC.decode(wire))) throw new AssertionError("story details lost");
        } finally { wire.release(); }
        community(city.getId(),rural.getId(),oldMayor);
    }

    private static void community(UUID a, UUID b, UUID mayor) {
        var paper = new CityGazette();
        paper.publish(CityGazette.Kind.ANNOUNCE,a,mayor,"Alex","Town","Local",100);
        var old = paper.save(new CompoundTag(),null);
        old.remove("IssueNumber");
        old.getList("Stories",10).getCompound(0).remove("Number");
        paper=CityGazette.load(old,null);
        if (new NewsNetwork.Issue(0,paper.community(Set.of(a),null)).unread()!=0)
            throw new AssertionError("legacy stories must not open the window");
        var dimension=net.minecraft.resources.ResourceLocation.parse("minecraft:overworld");
        var sides=List.of(new WarView.Side(a,"Port",1,2,1,true,true),new WarView.Side(b,"Vale",2,4,1,true,true));
        var order=new WarNetwork.Request(23,dimension,WarView.Action.REPARATIONS,a,1,b);
        var declaration=new NewsNetwork.Declaration(order,"  Return\n the  cargo!\u202e  ");
        if (!declaration.address().equals("Return the cargo!")) throw new AssertionError("address sanitization");
        if (CityGazette.cleanAddress("A".repeat(127)+"🚂").length()!=127) throw new AssertionError("unicode boundary");
        try {
            new NewsNetwork.Declaration(new WarNetwork.Request(1,dimension,WarView.Action.ACCEPT,a,1,b),"");
            throw new AssertionError("non-challenge order");
        } catch (IllegalArgumentException expected) {}
        var initial=new NewsNetwork.Issue(0,paper.community(Set.of(),null));
        if (!initial.articles().isEmpty()) throw new AssertionError("city privacy");
        for(boolean forced : List.of(false,true)) {
            var battle=new WarView.Battle(UUID.randomUUID(),a,b,forced?WarView.Phase.PREPARE:WarView.Phase.OFFER,
                    1,a,null,0,0,0,0,0,0,List.of(),null,null,0,0,List.of(),0,0,0,0,null,false,!forced);
            int before=paper.community(Set.of(),null).size();
            paper.manifesto(new WarView(dimension,a,true,sides,List.of(battle),0,"stale",200),mayor,"Alex","ignored");
            if (paper.community(Set.of(),null).size()!=before) throw new AssertionError("failed order published");
            paper.manifesto(new WarView(dimension,a,true,sides,List.of(battle),0,"ok",200),mayor,"Alex",declaration.address());
            paper=CityGazette.load(paper.save(new CompoundTag(),null),null);
            paper.manifesto(new WarView(dimension,a,true,sides,List.of(battle),0,"ok",200),mayor,"Sam","replay");
            var edition=new NewsNetwork.Issue(initial.latest(),paper.community(Set.of(),null));
            var current=edition.articles().getFirst();
            if (edition.manifesto(battle.id())!=current || edition.manifesto(a)!=null ||
                    forced && !initial.articles().getFirst().equals(edition.manifesto(initial.articles().getFirst().seal().war())))
                throw new AssertionError("declarations must match the specific war even for the same opponents");
            if (edition.unread()!=1 || edition.articles().size()!=before+1 || current.seal().forced()!=forced ||
                    current.seal().reparations()==forced || !current.seal().signer().equals("Alex") ||
                    !current.story().equals(new CityGazette.Story(CityGazette.Kind.MANIFESTO,"Port","Vale","Return the cargo!",200)))
                throw new AssertionError("server-issued manifest and same-time sequence");
            if (!paper.edition(b).isEmpty()) throw new AssertionError("new kind reached legacy reader");
            var wire=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
            try {
                NewsNetwork.Declaration.CODEC.encode(wire,declaration);
                NewsNetwork.Issue.CODEC.encode(wire,edition);
                NewsNetwork.Read.CODEC.encode(wire,new NewsNetwork.Read(edition.latest()));
                if (!NewsNetwork.Declaration.CODEC.decode(wire).equals(declaration) ||
                        !NewsNetwork.Issue.CODEC.decode(wire).equals(edition) ||
                        NewsNetwork.Read.CODEC.decode(wire).number()!=edition.latest() || wire.isReadable())
                    throw new AssertionError("newspaper wire format");
            } finally {wire.release();}
            initial=edition;
        }
        long read=initial.latest();
        paper.publish(CityGazette.Kind.ANNOUNCE,b,mayor,"Sam","Vale","Welcome",201);
        var data=new CompoundTag();
        long delivered=paper.community(Set.of(b),null).getFirst().number();
        NewsDelivery.markRead(data,read,delivered);
        NewsDelivery.markRead(data,read-1,delivered);
        NewsDelivery.markRead(data,Long.MAX_VALUE,delivered);
        var afterLogin=data.copy();
        long cursor=NewsDelivery.lastRead(afterLogin);
        if (cursor!=read || new NewsNetwork.Issue(cursor,paper.community(Set.of(b),null)).unread()!=1)
            throw new AssertionError("late receipt must not skip the next edition or move backwards");
        NewsDelivery.markRead(afterLogin,delivered,delivered);
        if (new NewsNetwork.Issue(NewsDelivery.lastRead(afterLogin.copy()),paper.community(Set.of(b),null)).unread()!=0 ||
                NewsDelivery.lastRead(new CompoundTag())!=0)
            throw new AssertionError("receipts survive a rejoin and belong to one player");
        if (new NewsNetwork.Issue(read,paper.community(Set.of(a),null)).unread()!=0 ||
                new NewsNetwork.Issue(read,paper.community(Set.of(a,b),null)).unread()!=1)
            throw new AssertionError("hidden changes and dual membership");
        for(int i=0;i<1030;i++) paper.newcomer(mayor,"Alex",202);
        var rotated=new NewsNetwork.Issue(read,CityGazette.load(paper.save(new CompoundTag(),null),null).community(Set.of(),null));
        if (rotated.unread()!=CityGazette.EDITION || rotated.latest()!=read+1031)
            throw new AssertionError("monotonic sequence despite archive eviction");
        System.out.println("PASS: community gazette, old archives, scopes, declaration, server seal, read cursors and packets");
    }
}
