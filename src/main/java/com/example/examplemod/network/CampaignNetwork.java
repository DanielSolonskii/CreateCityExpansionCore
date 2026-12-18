package com.example.examplemod.network;

import com.example.examplemod.city.*;
import com.example.examplemod.city.WarSettlement.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Separate on-demand feed. Historical reports never travel in the live war ticker. */
@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class CampaignNetwork {
    private CampaignNetwork() {}
    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String key) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore",key));
    }
    private static void writePlot(RegistryFriendlyByteBuf b,CityPlot p) {
        b.writeResourceLocation(p.dimension()); b.writeInt(p.plotX()); b.writeInt(p.plotZ());
    }
    private static CityPlot readPlot(RegistryFriendlyByteBuf b) {
        var p=new CityPlot(b.readResourceLocation(),b.readInt(),b.readInt());
        if (!p.isValid()) throw new IllegalArgumentException("Invalid plot");
        return p;
    }
    public record Order(long token,UUID war,Command command,long revision,Terms terms,CityPlot inspect,int page)
            implements CustomPacketPayload {
        static final Type<Order> TYPE=id("campaign_order_v1");
        @Override public Type<Order> type(){return TYPE;}
        public static final StreamCodec<RegistryFriendlyByteBuf,Order> CODEC=StreamCodec.of((buf,r)->{
            buf.writeVarLong(r.token);buf.writeUUID(r.war);buf.writeEnum(r.command);buf.writeVarLong(r.revision);
            buf.writeVarInt(r.page);
            buf.writeBoolean(r.terms!=null);
            if (r.terms!=null) {
                buf.writeUUID(r.terms.from());buf.writeVarLong(r.terms.amount());buf.writeVarInt(r.terms.plots().size());
                for (var p:r.terms.plots()) writePlot(buf,p);
            }
            buf.writeBoolean(r.inspect!=null);
            if (r.inspect!=null) writePlot(buf,r.inspect);
        },buf->{
            long token=buf.readVarLong(); UUID war=buf.readUUID(); var command=buf.readEnum(Command.class);
            long revision=buf.readVarLong(); int page=buf.readVarInt();
            Terms terms=null;
            if (buf.readBoolean()) {
                var from=buf.readUUID();long amount=buf.readVarLong();int n=buf.readVarInt();
                if (n<0 || n>WarSettlement.MAX_PLOTS) throw new IllegalArgumentException("Too many plots");
                var plots=new ArrayList<CityPlot>(n);
                for (int i=0;i<n;i++) plots.add(readPlot(buf));
                terms=new Terms(from,amount,plots);
            }
            return new Order(token,war,command,revision,terms,buf.readBoolean()?readPlot(buf):null,page);
        });
    }
    public record Reply(long token,String result,WarView view,WarCampaign.Page page,View settlement,
                        List<Change> changes,int historyPages) implements CustomPacketPayload {
        static final Type<Reply> TYPE=id("campaign_report_v1");
        @Override public Type<Reply> type(){return TYPE;}
        public static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC=StreamCodec.of((buf,r)->{
            buf.writeVarLong(r.token);buf.writeUtf(r.result,64);
            buf.writeNbt(WarCodec.encode(r.view));
            buf.writeNbt(r.page==null?null:WarCampaign.write(r.page));
            buf.writeNbt(r.settlement==null?null:WarSettlement.write(r.settlement));
            buf.writeVarInt(r.historyPages);
            var events=new CompoundTag();var list=new ListTag();
            for(var c:r.changes) list.add(WarSettlement.write(c));
            events.put("Transfers",list);buf.writeNbt(events);
        },buf->{
            long token=buf.readVarLong();String result=buf.readUtf(64);
            var view=WarCodec.decode(buf.readNbt());
            var p=buf.readNbt();var s=buf.readNbt();int pages=buf.readVarInt();
            var log=new ArrayList<Change>();
            for (var c:buf.readNbt().getList("Transfers",Tag.TAG_COMPOUND))
                log.add(WarSettlement.readChange((CompoundTag)c));
            return new Reply(token,result,view,p==null?null:WarCampaign.read(p),s==null?null:WarSettlement.read(s),log,pages);
        });
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar=event.registrar("1");
        registrar.playToServer(Order.TYPE,Order.CODEC,(p,c)->c.enqueueWork(()->{
            if (c.player() instanceof ServerPlayer player) CampaignService.handle(player,p);
        }));
        registrar.playToClient(Reply.TYPE,Reply.CODEC,(p,c)->c.enqueueWork(()->
                com.example.examplemod.client.screen.WarCampaignScreen.accept(p)));
    }
}
