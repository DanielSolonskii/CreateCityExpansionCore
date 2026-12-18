package com.example.examplemod.estate;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.auth.PlayerDisplayNames;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityInviteDirectory;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityMember;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.network.LandActionPayload;
import com.example.examplemod.network.LandViewPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import static com.example.examplemod.network.LandActionPayload.NONE;

/** Server-thread capability created only by interacting with a real desk. No world or player references in values. */
record EstateDesk(UUID session, UUID cityId, UUID estateId, ResourceLocation dimension, BlockPos pos,
                  long expires, EstateAccess access, EstateGovernment government, Estate selected) {
    private static final Map<ServerPlayer, EstateDesk> ACTIVE = new WeakHashMap<>();

    private static boolean atDesk(ServerPlayer player, BlockPos pos) {
        var world = player.serverLevel();
        return player.isAlive() && !player.isSpectator() && player.containerMenu == player.inventoryMenu
                && player.distanceToSqr(pos.getCenter()) <= 64 && world.hasChunkAt(pos)
                && world.getBlockState(pos).is(CreateCityExpansionCore.ESTATE_OFFICE.get());
    }

    private static EstateDesk deny(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal(message));
        return null;
    }

    static EstateDesk open(ServerPlayer player, CityManager manager, BlockPos pos) {
        ACTIVE.remove(player);
        if (!atDesk(player, pos)) return null;
        var world = player.serverLevel();
        var dim = world.dimension().location();
        var land = manager.territoryAt(dim, pos);
        if (!manager.estates().available() || land.quarantined())
            return deny(player, "Администратору нужно проверить сохранение владений.");
        UUID actor = player.getUUID();
        Estate estate = land.estate();
        City city = land.city();
        if (land.isWilderness()) {
            var cities = manager.getMemberCities(actor).stream().filter(c -> c.isAdmin(actor)).toList();
            if (cities.isEmpty()) return deny(player, "Основать владение может мэр или администратор города.");
            if (cities.size() != 1) return deny(player, "Укажите город через /estate <город>, затем откройте контору.");
            city = cities.getFirst();
            if (manager.estates().list(city.getId()).size() >= manager.estates().slots(city))
                return deny(player, "У города нет свободных мест для владений.");
        } else if (estate == null) {
            return deny(player, "Здесь городская земля. Поставьте контору на свободной земле или в центре владения.");
        } else if (!city.hasMember(actor)) {
            return deny(player, "Эта контора доступна только жителям города.");
        }
        if (!city.isPylonActive()) return deny(player, "Завершите перенос городского пилона.");
        if (estate != null && !estate.office().equals(pos)) {
            var previous = estate.office();
            if (!CityPlot.at(dim, pos).equals(CityPlot.at(dim, previous)))
                return deny(player, "Поставьте контору на участке с флажком. Центр участка — X "
                        + CityPlot.at(dim, previous).centerX() + ", Z " + CityPlot.at(dim, previous).centerZ() + ".");
            if (!city.isAdmin(actor)) return deny(player, "Привязать стол может мэр или администратор города.");
            if (!world.hasChunkAt(previous))
                return deny(player, "Подойдите к прежнему месту конторы и повторите попытку. " + previous.toShortString());
            if (world.getBlockState(previous).is(CreateCityExpansionCore.ESTATE_OFFICE.get()))
                return deny(player, "Сначала заберите прежнюю контору. " + previous.toShortString());
            if (!manager.estates().bindOffice(estate, actor, pos))
                return deny(player, "Не удалось привязать контору. Проверьте участок.");
        }
        return begin(player, manager.estates(), city.getId(), estate == null ? NONE : estate.id(), pos);
    }

    static EstateDesk begin(ServerPlayer player, EstateManager registry, UUID city, UUID estate, BlockPos pos) {
        var desk = new EstateDesk(UUID.randomUUID(), city, estate, player.serverLevel().dimension().location(),
                pos.immutable(), player.serverLevel().getGameTime() + 12000, registry.access(estate),
                registry.government(estate), registry.byId(estate));
        ACTIVE.put(player, desk);
        return desk;
    }

    static EstateDesk validate(ServerPlayer player, CityManager manager, LandActionPayload request) {
        var desk = ACTIVE.get(player);
        var world = player.serverLevel();
        if (desk == null || !desk.session.equals(request.deskSession()) || !desk.cityId.equals(request.cityId())
                || !desk.estateId.equals(request.estateId()) || !desk.dimension.equals(world.dimension().location())
                || world.getGameTime() >= desk.expires || !atDesk(player, desk.pos)) return null;
        var city = manager.getCity(desk.cityId);
        if (city == null || !city.isPylonActive() || !manager.estates().available()) return null;
        var land = manager.territoryAt(desk.dimension, desk.pos);
        if (desk.estateId.equals(NONE)) return land.isWilderness() && city.isAdmin(player.getUUID()) ? desk : null;
        return land.city() == city && land.estate() != null && desk.estateId.equals(land.estate().id())
                && desk.pos.equals(land.estate().office()) && city.hasMember(player.getUUID()) ? desk : null;
    }

    static void invalidate(ServerLevel level, BlockPos pos) {
        ACTIVE.entrySet().removeIf(entry -> entry.getKey().getServer() == level.getServer()
                && entry.getValue().dimension.equals(level.dimension().location()) && entry.getValue().pos.equals(pos));
    }

    static String residentName(ServerPlayer player, CityMember member) {
        var id = member.getPlayerId();
        var name = CityInviteDirectory.displayName(player.serverLevel().getServer(), id);
        if (PlayerDisplayNames.placeholder(id, name) && !PlayerDisplayNames.placeholder(id, member.getDisplayName()))
            name = member.getDisplayName();
        return name.substring(0, Math.min(64, name.length()));
    }

    LandViewPayload.Desk snapshot(ServerPlayer player, City city, CityManager manager, boolean roster, boolean success) {
        UUID actor = player.getUUID();
        boolean admin = city.isAdmin(actor);
        var access = manager.estates().access(estateId);
        var steward = access.steward() == null ? NONE : access.steward();
        var people = roster && (admin || actor.equals(steward)
                || manager.estates().government(estateId).allows(actor, EstateGovernment.STAFF)) ? residents(player, city, access)
                : List.<LandViewPayload.Resident>of();
        return new LandViewPayload.Desk(session, pos, admin,
                manager.territoryAt(dimension, pos).allows(manager, actor, true), steward,
                stewardName(player, city, access), success, people);
    }

    static String stewardName(ServerPlayer player, City city, EstateAccess access) {
        var member = access.steward() == null ? null : city.getMember(access.steward());
        return member == null ? "" : residentName(player, member);
    }

    static List<LandViewPayload.Resident> residents(ServerPlayer player, City city, EstateAccess access) {
        UUID steward = access.steward();
        return city.getPrimaryMembers().stream().map(m -> {
                UUID id = m.getPlayerId();
                return new LandViewPayload.Resident(id, residentName(player, m), city.isAdmin(id),
                        city.canBuild(id), access.builders().contains(id));
            }).sorted(Comparator.comparing((LandViewPayload.Resident r) -> !r.id().equals(steward))
                    .thenComparing(LandViewPayload.Resident::name, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(LandViewPayload.Resident::id)).limit(1024).toList();
    }
}
