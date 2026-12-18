package com.example.examplemod.estate;

import com.example.examplemod.city.City;
import com.example.examplemod.city.CityInviteDirectory;
import com.example.examplemod.city.CityProjectType;
import com.example.examplemod.network.EstatePanel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.UUID;

import static com.example.examplemod.network.LandActionPayload.NONE;

/** A single-use administration snapshot. The pylon and current administrator are checked separately on every request. */
record EstateProfile(UUID token, int container, Estate estate, EstateAccess access,
                     EstateGovernment government, long expires) {
    static EstateProfile create(ServerPlayer player, EstateManager registry, Estate estate) {
        return new EstateProfile(UUID.randomUUID(), player.containerMenu.containerId, estate,
                registry.access(estate.id()), registry.government(estate.id()), player.serverLevel().getGameTime() + 12000);
    }

    boolean matches(ServerPlayer player, UUID request, Estate selected, EstateManager registry) {
        return token.equals(request) && container == player.containerMenu.containerId && estate == selected
                && player.serverLevel().getGameTime() < expires && access.equals(registry.access(estate.id()))
                && EstateAdministration.current(government, registry.government(estate.id()));
    }

    EstatePanel snapshot(ServerPlayer player, City city, EstateManager registry, boolean success) {
        int level = estate.level();
        int mines = (int) city.getProjects().stream()
                .filter(p -> p.projectType() == CityProjectType.INDUSTRIAL_MINE).count();
        var growth = new EstatePanel.Growth(EstateLimits.levels(city.getLevel()), EstateLimits.plots(level),
                city.getClaimedPlotCount(), level < 4 ? EstateLimits.cityPlots(level) : 0,
                mines, level < 4 ? EstateLimits.projects(level) : 0, registry.nextLevel(city, estate), registry.price(city, 1));
        var facilities = EstateFacilities.inspect(player, city, estate);
        var sites = facilities.entries().stream().map(s -> new EstatePanel.Site(s.kind(), s.name(), s.pos())).toList();
        var names = new HashMap<UUID, String>();
        java.util.function.Function<UUID, String> display = id ->
                names.computeIfAbsent(id, key -> CityInviteDirectory.displayName(player.serverLevel().getServer(), key));
        var history = registry.history(estate.id()).stream().map(e ->
                new EstatePanel.Activity(e.timestamp(), display.apply(e.actor()), e.action(),
                        e.subject() == null ? "" : display.apply(e.subject()), e.plots(), e.cost(),
                        e.powers(), e.expiresAt())).toList();
        return new EstatePanel(token, access.steward() == null ? NONE : access.steward(),
                EstateDesk.residents(player, city, access), success, growth, facilities.projects(), facilities.stations(),
                facilities.cargoPoints(), sites, history);
    }
}
