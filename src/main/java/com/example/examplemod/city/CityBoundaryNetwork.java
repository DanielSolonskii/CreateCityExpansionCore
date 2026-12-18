package com.example.examplemod.city;

import com.example.examplemod.hud.WorldAffiliation;
import com.example.examplemod.estate.EstateOfficeBlock;
import com.example.examplemod.network.CityBoundariesPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Small read-only neighbourhood snapshot. Does not load terrain. */
public final class CityBoundaryNetwork {
    private CityBoundaryNetwork() {}

    public static void request(ServerPlayer player) {
        long now = net.minecraft.Util.getMillis();
        var budget = player.getPersistentData();
        long previous = budget.getLong("CCECBoundaryRefresh");
        if (now >= previous && now - previous < 4000) return;
        budget.putLong("CCECBoundaryRefresh", now);
        var manager = CityManager.get(player.getServer().overworld());
        var dim = player.serverLevel().dimension().location();
        var anchor = player.blockPosition();
        var level = player.serverLevel();
        PacketDistributor.sendToPlayer(player, new CityBoundariesPayload(dim, anchor,
                nearbyViews(manager, dim, anchor, player.getUUID(), pos -> level.hasChunkAt(pos)
                        && level.getBlockState(pos).getBlock() instanceof EstateOfficeBlock)));
    }

    /** A distinct ID per holding keeps the boundary cache and the entry hint independent of the capital. */
    public static List<CityBoundariesPayload.CityView> nearbyViews(CityManager manager, ResourceLocation dim,
                                                                  BlockPos anchor, UUID player) {
        return nearbyViews(manager, dim, anchor, player, pos -> false);
    }

    private static List<CityBoundariesPayload.CityView> nearbyViews(CityManager manager, ResourceLocation dim,
            BlockPos anchor, UUID player, Predicate<BlockPos> visibleOffice) {
        int range = 128;
        var candidates = new ArrayList<CityBoundariesPayload.CityView>();
        for (var view : manager.territoryViews(dim, anchor, range, null, id -> false)) {
            City city = manager.getCity(view.cityId());
            if (city != null) candidates.add(new CityBoundariesPayload.CityView(view.cityId(), WorldAffiliation.shorten(view.name(), 64),
                    view.colorRgb(), manager.allowsTerritoryAction(city, player, true), Set.copyOf(view.plots())));
        }
        // At most 7 x 7 indexed columns, even for an estate in a different dimension from its city.
        Set<UUID> seen = new HashSet<>();
        int minX = CityPlot.plotXOf(anchor.getX() - range), maxX = CityPlot.plotXOf(anchor.getX() + range);
        int minZ = CityPlot.plotZOf(anchor.getZ() - range), maxZ = CityPlot.plotZOf(anchor.getZ() + range);
        for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
            var land = manager.territoryAt(new CityPlot(dim, x, z));
            var estate = land.estate();
            if (estate == null || !seen.add(estate.id())) continue;
            var pos = estate.office();
            int reach = CityBoundariesPayload.OFFICE_RANGE;
            boolean localDesk = pos.distSqr(anchor) <= reach * reach && visibleOffice.test(pos);
            var details = new CityBoundariesPayload.EstateInfo(WorldAffiliation.shorten(land.city().getName(), 64),
                    estate.level(), localDesk ? pos : null);
            candidates.add(new CityBoundariesPayload.CityView(estate.id(), estate.name(),
                    land.city().getColorRgb(), land.allows(manager, player, true), estate.plots(), details));
        }
        var current = CityPlot.at(dim, anchor);
        candidates.sort(Comparator.comparingInt(v -> v.plots().contains(current) ? 0 : 1));
        var result = new ArrayList<CityBoundariesPayload.CityView>();
        int remaining = CityBoundariesPayload.MAX_PLOTS;
        for (var view : candidates) {
            if (result.size() >= CityBoundariesPayload.MAX_CITIES) break;
            if (view.plots().size() > remaining) continue;
            result.add(view);
            remaining -= view.plots().size();
        }
        return result;
    }
}
