package com.example.examplemod.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Details for one selected estate, delivered only to an administrator at its city's pylon. */
public record EstatePanel(UUID session, UUID steward, List<LandViewPayload.Resident> residents, boolean success,
                          Growth growth, int projects, int stations, int cargoPoints,
                          List<Site> sites, List<Activity> history) implements LandViewPayload.Staff {
    public record Growth(int maxLevel, int plotsForLevel, int cityPlots, int requiredCityPlots,
                         int mines, int requiredMines, int potentialLevel, long nextPrice) {}
    public record Site(String kind, String name, BlockPos pos) {}
    public record Activity(long timestamp, String actor, String action, String subject, int plots, long cost,
                           int powers, long expiresAt) {}

    public EstatePanel {
        residents = List.copyOf(residents);
        sites = List.copyOf(sites);
        history = List.copyOf(history);
        if (residents.size() > 1024 || sites.size() > 64 || history.size() > 20)
            throw new IllegalArgumentException("Invalid estate details");
    }

    @Override public boolean admin() { return true; }

    static void write(FriendlyByteBuf buf, EstatePanel p) {
        buf.writeUUID(p.session);
        buf.writeUUID(p.steward);
        LandViewPayload.writeResidents(buf, p.residents);
        buf.writeBoolean(p.success);
        var g = p.growth;
        buf.writeVarInt(g.maxLevel);
        buf.writeVarInt(g.plotsForLevel);
        buf.writeVarInt(g.cityPlots);
        buf.writeVarInt(g.requiredCityPlots);
        buf.writeVarInt(g.mines);
        buf.writeVarInt(g.requiredMines);
        buf.writeVarInt(g.potentialLevel);
        buf.writeVarLong(g.nextPrice);
        buf.writeVarInt(p.projects);
        buf.writeVarInt(p.stations);
        buf.writeVarInt(p.cargoPoints);
        buf.writeCollection(p.sites, (b, s) -> {
            b.writeUtf(s.kind, 12);
            b.writeUtf(s.name, 96);
            b.writeBlockPos(s.pos);
        });
        buf.writeCollection(p.history, (b, e) -> {
            b.writeLong(e.timestamp);
            b.writeUtf(e.actor, 96);
            b.writeUtf(e.action, 12);
            b.writeUtf(e.subject, 96);
            b.writeVarInt(e.plots);
            b.writeVarLong(e.cost);
            b.writeVarInt(e.powers);
            b.writeVarLong(e.expiresAt);
        });
    }

    static EstatePanel read(FriendlyByteBuf buf) {
        return new EstatePanel(buf.readUUID(), buf.readUUID(), LandViewPayload.readResidents(buf), buf.readBoolean(),
                new Growth(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                        buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarLong()),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, 64),
                        b -> new Site(b.readUtf(12), b.readUtf(96), b.readBlockPos())),
                buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, 20),
                        b -> new Activity(b.readLong(), b.readUtf(96), b.readUtf(12), b.readUtf(96), b.readVarInt(),
                                b.readVarLong(), b.readVarInt(), b.readVarLong())));
    }
}
