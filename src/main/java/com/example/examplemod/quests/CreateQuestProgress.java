package com.example.examplemod.quests;

import com.example.examplemod.client.quests.CreateQuestScreen;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = "createcityexpansioncore", bus = EventBusSubscriber.Bus.MOD)
public record CreateQuestProgress(int flags) implements CustomPacketPayload {
    public static final int SPOUT = 1;
    public static final int BRASS_CASING = 2;
    public static final int RAIL_REQUIREMENTS = SPOUT | BRASS_CASING;
    public static final Type<CreateQuestProgress> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "create_quest_progress"));
    private static final StreamCodec<ByteBuf, CreateQuestProgress> CODEC =
            ByteBufCodecs.VAR_INT.map(CreateQuestProgress::new, CreateQuestProgress::flags);

    @Override
    public Type<CreateQuestProgress> type() {
        return TYPE;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("create-quests-1").optional().playToClient(TYPE, CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> CreateQuestScreen.acceptProgress(context.connection(), payload.flags())));
    }

    static void send(ServerPlayer player, int flags) {
        if (player.connection.hasChannel(TYPE)) {
            PacketDistributor.sendToPlayer(player, new CreateQuestProgress(flags));
        }
    }
}
