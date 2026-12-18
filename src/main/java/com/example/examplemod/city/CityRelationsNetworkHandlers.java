package com.example.examplemod.city;

import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.network.CityRelationSnapshot;
import com.example.examplemod.network.CityRelationsCommandPayload;
import com.example.examplemod.network.CityRelationsStatePayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Comparator;

public final class CityRelationsNetworkHandlers {
    private CityRelationsNetworkHandlers() {}

    public static void handle(ServerPlayer player, CityRelationsCommandPayload payload) {
        if (!(player.containerMenu instanceof CityPylonMenu menu) || !menu.getPylonPos().equals(payload.pylonPos())
                || !player.level().dimension().location().equals(menu.getDimensionId())
                || player.distanceToSqr(payload.pylonPos().getCenter()) > 64.0D) return;
        CityManager manager = CityManager.get(player.getServer().overworld());
        City city = manager.getCityByPylon(player.serverLevel().dimension().location(), payload.pylonPos());
        if (city == null || !city.hasMember(player.getUUID())) return;
        if (payload.action() != CityRelationsCommandPayload.Action.REQUEST_STATE) {
            if (!city.isAdmin(player.getUUID()) || payload.targetCityId() == null) return;
            switch(payload.action()) {
                case ADD_TRUST, REMOVE_TRUST -> manager.setTrusted(city.getId(),payload.targetCityId(),payload.action()==CityRelationsCommandPayload.Action.ADD_TRUST);
                case ALLOW_TERRITORY, DENY_TERRITORY -> manager.setTerritoryAccess(city.getId(),payload.targetCityId(),player.getUUID(),payload.action()==CityRelationsCommandPayload.Action.ALLOW_TERRITORY);
                default -> {}
            }
        }
        sendState(player, manager, city);
    }

    private static void sendState(ServerPlayer player, CityManager manager, City city) {
        PacketDistributor.sendToPlayer(player, state(player, manager, city));
    }

    static CityRelationsStatePayload state(ServerPlayer player, CityManager manager, City city) {
        var snapshots = manager.getCities().stream().filter(other -> !other.getId().equals(city.getId()))
                .sorted(Comparator.comparing(City::getName, String.CASE_INSENSITIVE_ORDER))
                .map(other -> new CityRelationSnapshot(other.getId(), other.getName(), status(manager, city, other),
                        manager.grantsTerritoryAccess(city.getId(), other.getId()),
                        manager.grantsTerritoryAccess(other.getId(), city.getId()),
                        manager.grantsStateAccess(city.getId(), other.getId()),
                        manager.grantsStateAccess(other.getId(), city.getId())))
                .toList();
        return new CityRelationsStatePayload(city.getPylonPos(), city.getId(),
                city.isAdmin(player.getUUID()), snapshots);
    }

    /**
     * Sends relations for the player's own city, with no pylon in reach.
     *
     * <p>The command path needs an open container and a distance limit, which
     * cannot hold for a map opened from a key binding. Membership is the property
     * that actually grants access, so it decides here.
     *
     * <p>{@link #sendState} marks the payload as manageable only for admins, and
     * that flag stays computed the same way: a plain member sees the relations but
     * cannot act on them, which is why the read-only map needs no extra check.
     */
    public static boolean sendMemberView(ServerPlayer player) {
        CityManager manager = CityManager.get(player.getServer().overworld());
        City city = manager.getMemberCity(player.getUUID());
        if (city == null) {
            return false;
        }
        sendState(player, manager, city);
        return true;
    }

    private static CityRelationSnapshot.Status status(CityManager manager, City city, City other) {
        boolean ours = manager.trusts(city.getId(), other.getId());
        boolean theirs = manager.trusts(other.getId(), city.getId());
        if (ours && theirs) return CityRelationSnapshot.Status.PARTNER;
        if (ours) return CityRelationSnapshot.Status.TRUSTED;
        return theirs ? CityRelationSnapshot.Status.TRUSTS_US : CityRelationSnapshot.Status.NONE;
    }
}
