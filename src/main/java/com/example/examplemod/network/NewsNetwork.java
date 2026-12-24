package com.example.examplemod.network;

import com.example.examplemod.city.CityGazette;
import com.example.examplemod.city.CityGazette.Article;
import com.example.examplemod.city.CityGazette.Kind;
import com.example.examplemod.city.CityGazette.Seal;
import com.example.examplemod.city.CityGazette.Story;
import com.example.examplemod.city.NewsDelivery;
import com.example.examplemod.city.WarService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Optional channels keep the original pylon editions and war request codec intact. */
@EventBusSubscriber(modid="createcityexpansioncore")
public final class NewsNetwork {
    private NewsNetwork() {}
    private static <P extends CustomPacketPayload> CustomPacketPayload.Type<P> typeId(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", path));
    }

    public record Issue(long read, List<Article> articles) implements CustomPacketPayload {
        public static final Type<Issue> TYPE = typeId("community_news_v1");
        public static final StreamCodec<RegistryFriendlyByteBuf,Issue> CODEC = StreamCodec.of((buf, issue) -> {
            buf.writeVarLong(issue.read);
            buf.writeVarInt(issue.articles.size());
            for (Article article : issue.articles) {
                var s = article.story();
                buf.writeVarLong(article.number());
                buf.writeEnum(s.kind());
                buf.writeUtf(s.subject(),128);
                buf.writeUtf(s.place(),128);
                buf.writeUtf(s.detail(),128);
                buf.writeLong(s.time());
                if (article.seal() != null) {
                    buf.writeUUID(article.seal().war());
                    buf.writeUtf(article.seal().signer(),128);
                    buf.writeBoolean(article.seal().reparations());
                    buf.writeBoolean(article.seal().forced());
                }
            }
        }, buf -> {
            long read = buf.readVarLong();
            int size = buf.readVarInt();
            if (size < 0 || size > CityGazette.EDITION) throw new IllegalArgumentException("Invalid edition size");
            List<Article> articles = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                long number = buf.readVarLong();
                Story s = new Story(buf.readEnum(Kind.class), buf.readUtf(128), buf.readUtf(128), buf.readUtf(128), buf.readLong());
                Seal seal = s.kind() == Kind.MANIFESTO ? new Seal(buf.readUUID(), buf.readUtf(128), buf.readBoolean(), buf.readBoolean()) : null;
                articles.add(new Article(number,s,seal));
            }
            return new Issue(read,articles);
        });
        public Issue {
            articles = List.copyOf(articles);
            if (read < 0 || articles.size() > CityGazette.EDITION) throw new IllegalArgumentException("Invalid edition");
        }
        public long latest() { return articles.isEmpty() ? 0 : articles.getFirst().number(); }
        public int unread() { return (int)articles.stream().filter(a -> a.number() > read).count(); }
        public Article manifesto(UUID war) {
            for (Article article : articles)
                if (article.seal() != null && article.seal().war().equals(war)) return article;
            return null;
        }
        @Override public Type<Issue> type() { return TYPE; }
    }

    public record Read(long number) implements CustomPacketPayload {
        public static final Type<Read> TYPE = typeId("community_news_read_v1");
        public static final StreamCodec<RegistryFriendlyByteBuf,Read> CODEC =
                StreamCodec.of((buf,p) -> buf.writeVarLong(p.number), buf -> new Read(buf.readVarLong()));
        @Override public Type<Read> type() { return TYPE; }
    }

    public record Declaration(WarNetwork.Request order, String address) implements CustomPacketPayload {
        public static final Type<Declaration> TYPE = typeId("war_manifesto_v1");
        public static final StreamCodec<RegistryFriendlyByteBuf,Declaration> CODEC = StreamCodec.of((buf,p) -> {
            WarNetwork.Request.CODEC.encode(buf,p.order);
            buf.writeUtf(p.address,CityGazette.ADDRESS_LIMIT);
        },buf -> new Declaration(WarNetwork.Request.CODEC.decode(buf),buf.readUtf(CityGazette.ADDRESS_LIMIT)));
        public Declaration {
            if (!order.action().challenge()) throw new IllegalArgumentException("Expected a war declaration");
            address = CityGazette.cleanAddress(address);
        }
        @Override public Type<Declaration> type() { return TYPE; }
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToClient(Issue.TYPE, Issue.CODEC, (p,ctx) -> ctx.enqueueWork(() -> {
            if (com.example.examplemod.client.CityPublicDirectory.currentConnection(ctx.connection()))
                com.example.examplemod.client.screen.ReleaseNewsClient.receive(p);
        }));
        registrar.playToServer(Read.TYPE, Read.CODEC, (p,ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) NewsDelivery.read(player,p.number());
        }));
        registrar.playToServer(Declaration.TYPE, Declaration.CODEC, (p,ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) WarService.handle(player,p.order(),p.address());
        }));
    }
}
