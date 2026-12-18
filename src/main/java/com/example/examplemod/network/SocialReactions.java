package com.example.examplemod.network;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.client.screen.SocialScreen;
import com.example.examplemod.social.ChatReactions;
import com.example.examplemod.social.SocialBook;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;

/** Optional extension to the existing dialog page. Also negotiates REACT support for both chats. */
@EventBusSubscriber(modid = CreateCityExpansionCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public record SocialReactions(UUID request, Map<Long, List<ChatReactions.Chip>> rows) implements CustomPacketPayload {
    public static final Type<SocialReactions> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "social_reactions"));

    public SocialReactions {
        rows = Map.copyOf(rows);
        if (rows.size() > 20) throw new IllegalArgumentException("Too many reaction rows");
    }

    public static SocialReactions page(UUID request, UUID viewer, List<SocialBook.Message> messages) {
        var rows = new HashMap<Long, List<ChatReactions.Chip>>();
        for (var message : messages) {
            var chips = message.reactions().summary(viewer);
            if (!chips.isEmpty()) rows.put(message.id(), chips);
        }
        return new SocialReactions(request, rows);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, SocialReactions> STREAM_CODEC = StreamCodec.of(
            (buf, page) -> {
                buf.writeUUID(page.request);
                buf.writeVarInt(page.rows.size());
                page.rows.forEach((id, chips) -> {
                    buf.writeVarLong(id);
                    buf.writeVarInt(chips.size());
                    for (var chip : chips) {
                        buf.writeUtf(chip.emoji(), 4);
                        buf.writeVarInt(chip.count());
                        buf.writeBoolean(chip.mine());
                    }
                });
            },
            buf -> {
                UUID request = buf.readUUID();
                int size = buf.readVarInt();
                if (size < 0 || size > 20) throw new IllegalArgumentException("Invalid reaction page");
                var rows = new HashMap<Long, List<ChatReactions.Chip>>();
                for (int i = 0; i < size; i++) {
                    long id = buf.readVarLong();
                    int count = buf.readVarInt();
                    if (count < 0 || count > 2) throw new IllegalArgumentException("Invalid reaction row");
                    var chips = new ArrayList<ChatReactions.Chip>();
                    for (int k = 0; k < count; k++) {
                        String emoji = buf.readUtf(4);
                        int votes = buf.readVarInt();
                        if (!ChatReactions.QUICK.contains(emoji) || votes < 1 || votes > 2)
                            throw new IllegalArgumentException("Invalid reaction");
                        chips.add(new ChatReactions.Chip(emoji, votes, buf.readBoolean()));
                    }
                    rows.put(id, List.copyOf(chips));
                }
                return new SocialReactions(request, rows);
            });

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("social-reactions-1").optional().playToClient(TYPE, STREAM_CODEC,
                (page, context) -> context.enqueueWork(() -> SocialScreen.acceptReactions(page)));
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
