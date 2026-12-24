package com.example.examplemod.city;

import com.example.examplemod.network.NewsNetwork;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

/** A cache per player entity. No edition scans or network traffic while the newspaper is unchanged. */
public final class NewsDelivery {
    private static final String READ = "CcecCommunityNewsRead";
    private record Sent(long revision, Set<UUID> memberships, long latest) {}
    private static final Map<ServerPlayer,Sent> sent = new WeakHashMap<>();
    private NewsDelivery() {}

    static void sync(ServerPlayer player) {
        if (!player.connection.hasChannel(NewsNetwork.Issue.TYPE)) return;
        var paper = CityGazette.get(player.server);
        var previous = sent.get(player);
        boolean unchanged = previous != null && previous.revision == paper.revision();
        if (unchanged && player.tickCount % 200 != 0) return;
        var cities = CityManager.get(player.server.overworld()).getMemberCities(player.getUUID())
                .stream().map(City::getId).collect(Collectors.toUnmodifiableSet());
        boolean sameScope = previous != null && previous.memberships.equals(cities);
        if (unchanged && sameScope) return;
        var issue = new NewsNetwork.Issue(lastRead(player.getPersistentData()),paper.community(cities,player.server));
        sent.put(player,new Sent(paper.revision(),cities,issue.latest()));
        if (!sameScope || previous.latest != issue.latest()) PacketDistributor.sendToPlayer(player,issue);
    }

    public static void read(ServerPlayer player, long number) {
        var delivery = sent.get(player);
        if (delivery != null) markRead(player.getPersistentData(),number,delivery.latest);
    }

    static long lastRead(CompoundTag data) {
        return Math.max(0,data.getCompound(Player.PERSISTED_NBT_TAG).getLong(READ));
    }

    static void markRead(CompoundTag data, long number, long delivered) {
        if (number > delivered || number <= lastRead(data)) return;
        var personal = data.getCompound(Player.PERSISTED_NBT_TAG);
        personal.putLong(READ,number);
        data.put(Player.PERSISTED_NBT_TAG,personal);
    }
}
