package com.example.examplemod.city;

import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.city.WarChronicle.*;
import java.util.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** One edition and one public award case, fetched only while browsing the gazette. */
@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class ChronicleNetwork {
    private ChronicleNetwork(){}
    private static void id(RegistryFriendlyByteBuf buf,UUID value){
        buf.writeBoolean(value!=null);
        if(value!=null)buf.writeUUID(value);
    }
    private static UUID id(RegistryFriendlyByteBuf buf){return buf.readBoolean()?buf.readUUID():null;}
    public record Request(long token,UUID player,UUID state,UUID war,int page) implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","chronicle_request"));
        @Override public Type<Request> type(){return TYPE;}
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((buf,r)->{
            buf.writeLong(r.token);buf.writeUUID(r.player);id(buf,r.state);id(buf,r.war);buf.writeVarInt(r.page);
        },buf->new Request(buf.readLong(),buf.readUUID(),id(buf),id(buf),buf.readVarInt()));
    }
    public record Reply(long token,Page page) implements CustomPacketPayload {
        static final Type<Reply> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","chronicle_page"));
        @Override public Type<Reply> type(){return TYPE;}
        public static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC=StreamCodec.of((buf,r)->{
            var p=r.page;
            buf.writeLong(r.token);buf.writeVarInt(p.index());buf.writeVarInt(p.total());buf.writeBoolean(p.report());
            buf.writeNbt(p.issue()==null?null:WarChronicle.write(p.issue()));
            buf.writeUUID(p.player());buf.writeUtf(p.name());buf.writeVarInt(p.tours());
            buf.writeCollection(p.awards(),(out,a)->{
                out.writeEnum(a.medal());out.writeUUID(a.war());out.writeLong(a.date());
                out.writeUtf(a.state());out.writeUtf(a.rival());
            });
        },buf->{
            long token=buf.readLong();
            int index=buf.readVarInt(),total=buf.readVarInt();
            boolean report=buf.readBoolean();
            var news=buf.readNbt();
            var player=buf.readUUID();
            var name=buf.readUtf();
            int tours=buf.readVarInt(),count=buf.readVarInt();
            if(count<0 || count>Medal.values().length)throw new IllegalArgumentException("Invalid medal count");
            var list=new ArrayList<Award>(count);
            for(int i=0;i<count;i++)list.add(new Award(buf.readEnum(Medal.class),buf.readUUID(),buf.readLong(),
                    buf.readUtf(),buf.readUtf()));
            return new Reply(token,new Page(index,total,news==null?null:WarChronicle.read(news),report,player,name,tours,List.copyOf(list)));
        });
    }
    static Page displayPage(Page page,java.util.function.BiFunction<UUID,String,String> historical) {
        var issue=page.issue();
        if (issue!=null && !issue.roll().isEmpty()) {
            var roll=issue.roll().stream().map(m->new Member(m.player(),m.side(),
                    historical.apply(m.player(),m.name()),m.marks())).toList();
            issue=new Issue(issue.war(),issue.a(),issue.b(),issue.first(),issue.second(),issue.end(),
                    issue.captures(),issue.repelled(),issue.transferred(),issue.from(),issue.events(),roll);
        }
        // A request can contain any UUID. Only look up players with an actual service record.
        String name=page.tours()>0 ? historical.apply(page.player(),page.name()) : page.name();
        return new Page(page.index(),page.total(),issue,page.report(),page.player(),name,page.tours(),page.awards());
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar=event.registrar("1");
        registrar.playToServer(Request.TYPE,Request.CODEC,(r,c)->c.enqueueWork(()->{
            if(!(c.player() instanceof ServerPlayer player) || !CampaignService.allowed(player))return;
            var server=player.serverLevel().getServer();
            var book=WarService.book(server);
            var page=book.chronicle(r.player(),r.state(),r.war(),r.page());
            PacketDistributor.sendToPlayer(player,new Reply(r.token(),
                    displayPage(page,(id,name)->PlayerNames.historical(server,id,name))));
        }));
        registrar.playToClient(Reply.TYPE,Reply.CODEC,(r,c)->c.enqueueWork(()->
                com.example.examplemod.client.screen.WarChronicleScreen.accept(r)));
    }
}
