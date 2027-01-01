package com.example.examplemod.auth;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
public final class ReportForm {
    private ReportForm() {}

    public enum Kind {
        BUG("Баг"), PLAYER("Жалоба на игрока"), OTHER("Другое");

        public final String label;
        Kind(String label) { this.label = label; }
        String prefix() { return "[" + label + "] "; }
        public int limit() { return 1000 - prefix().length(); }
        public boolean valid(String text) {
            return text.length() <= limit() && ReportLimits.valid(text.replace('\n', ' '));
        }
    }

    private record Open() implements CustomPacketPayload {
        static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "report_open"));
        public Type<Open> type() { return TYPE; }
    }

    public record Submit(Kind kind, String description) implements CustomPacketPayload {
        static final Type<Submit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "report_submit"));
        static final StreamCodec<RegistryFriendlyByteBuf, Submit> CODEC = StreamCodec.of((buf, form) -> {
            buf.writeEnum(form.kind);
            buf.writeUtf(form.description, 1000);
        }, buf -> new Submit(buf.readEnum(Kind.class), buf.readUtf(1000)));
        public Type<Submit> type() { return TYPE; }
    }

    static int open(ServerPlayer player) {
        if (!player.connection.hasChannel(Open.TYPE) || !player.connection.hasChannel(Submit.TYPE)) {
            player.sendSystemMessage(Component.literal("Обновите клиент и снова введите /report, чтобы открыть форму обращения."));
            return 0;
        }
        PacketDistributor.sendToPlayer(player, new Open());
        return 1;
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var channels = event.registrar("1").optional();
        channels.playToClient(Open.TYPE, StreamCodec.unit(new Open()), (packet, ctx) -> ctx.enqueueWork(() -> {
            if (com.example.examplemod.client.CityPublicDirectory.currentConnection(ctx.connection()))
                com.example.examplemod.client.screen.ReportScreen.open();
        }));
        channels.playToServer(Submit.TYPE, Submit.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player)
                CcecReportCommands.submit(player, packet.kind, packet.description.strip());
        }));
    }
}
