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
    public record AtlasRequest(long token,ResourceLocation dimension,CityPlot filter,int index)
            implements CustomPacketPayload {
        static final Type<AtlasRequest> TYPE=id("border_history_v1");
        @Override public Type<AtlasRequest> type(){return TYPE;}
        public static final StreamCodec<RegistryFriendlyByteBuf,AtlasRequest> CODEC=StreamCodec.of((buf,r)->{
            buf.writeVarLong(r.token); buf.writeResourceLocation(r.dimension);
            buf.writeBoolean(r.filter!=null);
            if(r.filter!=null) writePlot(buf,r.filter);
            buf.writeVarInt(r.index);
        },buf->new AtlasRequest(buf.readVarLong(),buf.readResourceLocation(),
                buf.readBoolean()?readPlot(buf):null,buf.readVarInt()));
    }
    public record AtlasReply(long token,ResourceLocation dimension,WarHeritage.Frame frame)
            implements CustomPacketPayload {
        static final Type<AtlasReply> TYPE=id("border_frame_v1");
        @Override public Type<AtlasReply> type(){return TYPE;}
        public static final StreamCodec<RegistryFriendlyByteBuf,AtlasReply> CODEC=StreamCodec.of((buf,r)->{
            buf.writeVarLong(r.token);buf.writeResourceLocation(r.dimension);
            buf.writeNbt(r.frame==null?null:r.frame.write());
        },buf->{
            long token=buf.readVarLong();
            var dim=buf.readResourceLocation();
            var body=buf.readNbt();
            return new AtlasReply(token,dim,body==null?null:WarHeritage.Frame.read(body));
        });
    }
    /** One small notice, even for a long campaign. The player explicitly requests the full report. */
    public record Bulletin(UUID war,WarEpilogue.Tone tone,String first,String second,int plots,boolean pending,int honors)
            implements CustomPacketPayload {
        public Bulletin(UUID war,WarEpilogue.Tone tone,String first,String second,int plots,boolean pending){
            this(war,tone,first,second,plots,pending,0);
        }
        static final Type<Bulletin> TYPE=id("war_bulletin_v2");
        @Override public Type<Bulletin> type(){return TYPE;}
        public static final StreamCodec<RegistryFriendlyByteBuf,Bulletin> CODEC=StreamCodec.of((buf,r)->{
            buf.writeUUID(r.war());buf.writeEnum(r.tone());buf.writeUtf(r.first());buf.writeUtf(r.second());
            buf.writeVarInt(r.plots());buf.writeBoolean(r.pending());buf.writeVarInt(r.honors());
        },buf->new Bulletin(buf.readUUID(),buf.readEnum(WarEpilogue.Tone.class),buf.readUtf(),buf.readUtf(),
                buf.readVarInt(),buf.readBoolean(),buf.readVarInt()));
    }
    public record OpenReport(UUID war) implements CustomPacketPayload {
        static final Type<OpenReport> TYPE=id("war_report_v1");
        @Override public Type<OpenReport> type(){return TYPE;}
        public static final StreamCodec<RegistryFriendlyByteBuf,OpenReport> CODEC=StreamCodec.of(
                (buf,r)->buf.writeUUID(r.war()),buf->new OpenReport(buf.readUUID()));
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar=event.registrar("1");
        registrar.playToClient(Bulletin.TYPE,Bulletin.CODEC,(p,c)->c.enqueueWork(()->
                com.example.examplemod.client.screen.WarCeremony.accept(p)));
        registrar.playToClient(OpenReport.TYPE,OpenReport.CODEC,(p,c)->c.enqueueWork(()->
                com.example.examplemod.client.screen.WarCampaignScreen.showReport(p.war())));
        registrar.playToServer(AtlasRequest.TYPE,AtlasRequest.CODEC,(p,c)->c.enqueueWork(()->{
            if(c.player() instanceof ServerPlayer player) CampaignService.atlas(player,p);
        }));
        registrar.playToClient(AtlasReply.TYPE,AtlasReply.CODEC,(p,c)->c.enqueueWork(()->
                com.example.examplemod.client.screen.HistoricAtlas.accept(p)));
        registrar.playToServer(Order.TYPE,Order.CODEC,(p,c)->c.enqueueWork(()->{
            if (c.player() instanceof ServerPlayer player) CampaignService.handle(player,p);
        }));
        registrar.playToClient(Reply.TYPE,Reply.CODEC,(p,c)->c.enqueueWork(()->
                com.example.examplemod.client.screen.WarCampaignScreen.accept(p)));
    }
}
