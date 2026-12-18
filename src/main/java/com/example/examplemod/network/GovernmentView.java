package com.example.examplemod.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Capabilities of this viewer only. Hidden budgets are zero and a private queue is empty. */
public record GovernmentView(UUID governor, String name, int powers, long expiresAt, long budget, long spent,
                             boolean appoint, boolean staff, boolean rename, boolean expand, boolean canRequest,
                             boolean pending, List<UUID> requests) {
    public static final GovernmentView EMPTY = new GovernmentView(LandActionPayload.NONE, "", 0, 0, 0, 0,
            false, false, false, false, false, false, List.of());

    public GovernmentView {
        requests = List.copyOf(requests);
        if (requests.size() > 128 || spent < 0 || spent > budget || budget > 1_000_000_000L
                || expiresAt < 0 || (powers & ~7) != 0) throw new IllegalArgumentException("Invalid estate government");
    }

    public long remaining() { return budget - spent; }

    void write(FriendlyByteBuf buf) {
        buf.writeUUID(governor);
        buf.writeUtf(name, 96);
        buf.writeVarInt(powers);
        buf.writeVarLong(expiresAt);
        buf.writeVarLong(budget);
        buf.writeVarLong(spent);
        buf.writeBoolean(appoint);
        buf.writeBoolean(staff);
        buf.writeBoolean(rename);
        buf.writeBoolean(expand);
        buf.writeBoolean(canRequest);
        buf.writeBoolean(pending);
        buf.writeCollection(requests, (out, id) -> out.writeUUID(id));
    }

    static GovernmentView read(FriendlyByteBuf buf) {
        return new GovernmentView(buf.readUUID(), buf.readUtf(96), buf.readVarInt(), buf.readVarLong(),
                buf.readVarLong(), buf.readVarLong(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, 128), in -> in.readUUID()));
    }
}
