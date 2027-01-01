package com.example.examplemod.estate;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityRelocation;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.network.LandActionPayload;
import com.example.examplemod.network.LandViewPayload;
import com.example.examplemod.network.GovernmentView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import static com.example.examplemod.network.LandActionPayload.NONE;

/** Server-thread entry point for the pylon, physical office and /estate. */
public final class LandOffice {
    private static final String STALE = "Условия изменились. Проверьте участки и запросите расчёт снова.";
    private static final Map<ServerPlayer, Offer> OFFERS = new WeakHashMap<>();
    private static final Map<ServerPlayer, EstateProfile> SESSIONS = new WeakHashMap<>();

    // No strong reference from the offer back to a player, menu, level or server.
    private record Offer(UUID token, UUID cityId, int container, long expires, String mode, Estate estate,
                         ResourceLocation dimension, BlockPos center, String name, List<CityPlot> plots, long cost,
                         BlockPos pylon, Set<CityPlot> claims, UUID deskSession, EstateGovernment.Mandate mandate) {}

    private final ServerPlayer player;
    private final CityManager manager;
    private final City city;
    private final EstateManager registry;
    private final EconomyManager bank;
    private EstateDesk desk;
    private com.example.examplemod.network.EstatePanel panel;
    private boolean deskSuccess;

    private LandOffice(ServerPlayer player, CityManager manager, City city) {
        this.player = player;
        this.manager = manager;
        this.city = city;
        this.registry = manager.estates();
        this.bank = EconomyManager.get(player.serverLevel().getServer().overworld());
    }

    /** The optional city name disambiguates a player managing multiple cities. */
    public static int openHere(ServerPlayer player, String name) {
        var manager = CityManager.get(player.serverLevel().getServer().overworld());
        UUID actor = player.getUUID();
        var choices = manager.getMemberCities(actor).stream().filter(c -> c.isAdmin(actor))
                .filter(c -> name.isBlank() || c.getName().equalsIgnoreCase(name.strip())).toList();
        if (choices.size() != 1) {
            player.sendSystemMessage(Component.literal(choices.isEmpty() ? "Нужны права мэра или администратора города."
                    : "Укажите город командой /estate <город>. Доступны " +
                    String.join(", ", choices.stream().map(City::getName).toList())));
            return 0;
        }
        City city = choices.getFirst();
        boolean full = manager.estates().list(city.getId()).size() >= manager.estates().slots(city);
        handle(player, new LandActionPayload(full ? "OPEN" : "SELECT", city.getId(), NONE, "", 0, 0, List.of(), NONE));
        return 1;
    }

    public static void handle(ServerPlayer player, LandActionPayload request) {
        LandViewPayload response = process(player, request);
        if (response != null) PacketDistributor.sendToPlayer(player, response);
    }

    public static LandViewPayload openDesk(ServerPlayer player, BlockPos pos) {
        OFFERS.remove(player);
        SESSIONS.remove(player);
        var manager = CityManager.get(player.serverLevel().getServer().overworld());
        var desk = EstateDesk.open(player, manager, pos);
        if (desk == null) return null;
        var office = new LandOffice(player, manager, manager.getCity(desk.cityId()));
        office.desk = desk;
        return office.deskView("");
    }

    private LandViewPayload deskView(String message) {
        var estate = registry.byId(desk.estateId());
        return view(estate == null ? "FOUND" : "DESK", estate, desk.pos(), List.of(), null, message);
    }

    private LandViewPayload deskRequest(LandActionPayload request, Offer prior) {
        var estate = registry.byId(desk.estateId());
        String action = request.action();
        if ("DESK".equals(action)) {
            desk = EstateDesk.begin(player, registry, city.getId(), desk.estateId(), desk.pos());
            return deskView("");
        }
        var actor = player.getUUID();
        if (estate != null && EstateAdministration.accepts(action)) {
            // Concurrent residents can submit independent requests. Administrative decisions must
            // instead match the exact office, roster and authority the reviewer saw.
            boolean personal = action.equals("REQUEST") || action.equals("CANCEL_REQ");
            boolean current = desk.selected() == estate && desk.access().equals(registry.access(estate.id()))
                    && EstateAdministration.current(desk.government(), registry.government(estate.id()));
            String error = personal || current ? EstateAdministration.apply(player, city, registry, estate, request)
                    : "Владение изменилось. Проверьте обновлённые данные и повторите выбор.";
            desk = EstateDesk.begin(player, registry, city.getId(), estate.id(), desk.pos());
            deskSuccess = error.isEmpty();
            return deskView(deskSuccess ? EstateAdministration.success(action) : error);
        }
        if (!city.isAdmin(actor) && (estate == null || !registry.government(estate.id()).allows(actor, EstateGovernment.EXPAND)
                || !(action.equals("SELECT") || action.equals("EXPAND")
                || action.equals("CONFIRM") && prior != null && prior.mode.equals("EXPAND"))))
            return deskView("Нет полномочий на изменение границ этого владения.");
        if (action.equals("CONFIRM")) return confirm(request.token(), prior);
        if (estate == null && action.equals("FOUND"))
            return preview("FOUND", null, desk.pos(), request.name(), List.of(CityPlot.at(desk.dimension(), desk.pos())));
        if (estate != null && switch (action) {
            case "SELECT", "EXPAND", "RELEASE", "CLOSE" -> true;
            default -> false;
        }) return dispatch(request, prior);
        return deskView(STALE);
    }

    static LandViewPayload process(ServerPlayer player, LandActionPayload request) {
        // Any subsequent request supersedes a quote. A rejected confirmation cannot be replayed.
        Offer prior = OFFERS.remove(player);
        EstateProfile previous = SESSIONS.remove(player);
        var level = player.serverLevel();
        var manager = CityManager.get(level.getServer().overworld());
        if (!NONE.equals(request.deskSession())) {
            var desk = EstateDesk.validate(player, manager, request);
            if (desk == null) {
                player.sendSystemMessage(Component.literal("Подойдите к конторе и откройте её заново."));
                return null;
            }
            var office = new LandOffice(player, manager, manager.getCity(desk.cityId()));
            office.desk = desk;
            return office.deskRequest(request, prior);
        }
        City city = null;
        if (player.containerMenu instanceof CityPylonMenu menu) {
            var pos = menu.getPylonPos();
            if (level.dimension().location().equals(menu.getDimensionId()) && level.hasChunkAt(pos)
                    && player.distanceToSqr(pos.getCenter()) <= 64
                    && level.getBlockState(pos).is(CreateCityExpansionCore.CITY_PYLON.get())) {
                city = manager.getCityByPylon(menu.getDimensionId(), pos);
            }
        } else if (player.containerMenu == player.inventoryMenu) {
            city = manager.getCity(request.cityId());
        }
        if (city == null || player.isSpectator() || !player.isAlive() || !city.isAdmin(player.getUUID())
                || (!NONE.equals(request.cityId()) && !request.cityId().equals(city.getId()))) {
            player.sendSystemMessage(Component.literal("Откройте управление заново. Нужны права администратора города."));
            return null;
        }
        var office = new LandOffice(player, manager, city);
        if (!manager.estates().available()) return office.info("Администратору нужно проверить сохранение владений.");
        if (!city.isPylonActive()) return office.info("Завершите перенос городского пилона.");
        if (player.containerMenu instanceof CityPylonMenu
                && (request.action().equals("PROFILE") || EstateAdministration.accepts(request.action())))
            return office.pylonAction(request, previous);
        return office.dispatch(request, prior);
    }

    private LandViewPayload pylonAction(LandActionPayload request, EstateProfile previous) {
        Estate selected = registry.byId(request.estateId());
        if (selected == null || !selected.cityId().equals(city.getId())) return info(STALE);
        String message = "";
        boolean success = false;
        if (!request.action().equals("PROFILE")) {
            if (previous == null || !previous.matches(player, request.token(), selected, registry)) {
                message = "Владение изменилось. Проверьте обновлённые данные и повторите выбор.";
            } else {
                message = EstateAdministration.apply(player, city, registry, selected, request);
                if (message.isEmpty()) {
                    selected = registry.byId(selected.id());
                    success = true;
                    message = EstateAdministration.success(request.action());
                }
            }
        }
        var current = EstateProfile.create(player, registry, selected);
        panel = current.snapshot(player, city, registry, success);
        SESSIONS.put(player, current);
        return view("PROFILE", selected, selected.office(), List.of(), null, message);
    }

    private LandViewPayload dispatch(LandActionPayload request, Offer prior) {
        Estate estate = registry.byId(request.estateId());
        if (estate != null && !estate.cityId().equals(city.getId())) estate = null;
        return switch (request.action()) {
            case "OPEN" -> estate == null ? info("") : view("LIST", estate, estate.office(), List.of(), null, "");
            case "MOVE", "RELOCATE" -> {
                if (!(player.containerMenu instanceof CityPylonMenu) || !city.isAdmin(player.getUUID()))
                    yield info("Мэр или его заместитель может перенести город в настройках пилона.");
                if (request.action().equals("MOVE")) yield moveView(null, "");
                var target = CityPlot.at(city.getPylonDimension(), request.x(), request.z());
                String error = CityRelocation.preview(player, city, target);
                if (!error.isEmpty()) yield moveView(null, error);
                var center = new BlockPos(request.x(), city.getPylonPos().getY(), request.z());
                yield moveView(quote("MOVE", null, target.dimension(), center, "", List.of(), 0), "");
            }
            case "SELECT" -> NONE.equals(request.estateId())
                    ? view("FOUND", null, player.blockPosition(), List.of(), null, "")
                    : estate == null ? info(STALE) : view("EXPAND", estate, estate.office(), List.of(), null, "");
            case "FOUND" -> {
                BlockPos pos = player.blockPosition();
                var plot = CityPlot.at(player.serverLevel().dimension().location(), pos);
                yield preview("FOUND", null, pos, request.name(), List.of(plot));
            }
            case "EXPAND", "RELEASE" -> estate == null ? info(STALE)
                    : preview(request.action(), estate, estate.office(), "", request.plots());
            case "CLOSE" -> estate == null ? info(STALE) : close(estate, false);
            case "CONFIRM" -> confirm(request.token(), prior);
            default -> info("Неизвестное действие с землёй.");
        };
    }

    private LandViewPayload close(Estate estate, boolean confirmed) {
        if (!city.isAdmin(player.getUUID()) || estate.plots().size() != 1) {
            return view("EXPAND", estate, estate.office(), List.of(), null,
                    "Закрыть владение может мэр или его заместитель. Сначала освободите все участки вокруг конторы.");
        }
        if (city.getProjects().stream().anyMatch(p -> estate.plots().contains(CityPlot.at(p.dimensionId(), p.controllerPos())))) {
            return view("EXPAND", estate, estate.office(), List.of(), null, "Сначала отвяжите предприятие на участке конторы.");
        }
        if (confirmed) {
            if (!registry.release(estate.id(), player.getUUID())) return info(STALE);
            desk = null;
            return info("Владение закрыто. Защита участка снята.");
        }
        var plots = List.copyOf(estate.plots());
        var offer = quote("CLOSE", estate, estate.dimension(), estate.office(), "", plots, 0);
        return view("CLOSE", estate, estate.office(), plots, offer, "");
    }

    private Offer quote(String mode, Estate estate, ResourceLocation dimension, BlockPos center,
                        String name, List<CityPlot> plots, long cost) {
        Offer offer = new Offer(UUID.randomUUID(), city.getId(), player.containerMenu.containerId,
                player.serverLevel().getServer().overworld().getGameTime() + 1200, mode, estate, dimension,
                center.immutable(), name, plots, cost, city.getPylonPos(), city.getClaimedPlots(),
                desk == null ? NONE : desk.session(),
                estate != null && !city.isAdmin(player.getUUID()) ? registry.government(estate.id()).mandate() : null);
        OFFERS.put(player, offer);
        return offer;
    }

    private LandViewPayload preview(String mode, Estate estate, BlockPos center, String name, List<CityPlot> plots) {
        var dimension = estate == null ? player.serverLevel().dimension().location() : estate.dimension();
        boolean release = mode.equals("RELEASE");
        if (!release && !checkBorder(dimension, plots))
            return view(mode, estate, center, List.of(), null, "Проверьте измерение, границу мира и зону спавна.");
        String error = registry.transact(city, player.getUUID(), estate == null ? null : estate.id(),
                name, dimension, center, plots, release, null);
        if (!error.isEmpty()) return view(mode, estate, center, plots, null, error);
        long cost = release ? 0 : registry.price(city, plots.size());
        if (bank.treasury(city.getId()) < cost)
            return view(mode, estate, center, plots, null, "В казне недостаточно средств. Нужно " + cost + " CR.");
        Offer offer = quote(mode, estate, dimension, center, name, plots, cost);
        return view(mode, estate, center, plots, offer, "");
    }

    private LandViewPayload confirm(UUID token, Offer offer) {
        if (offer == null || !offer.token.equals(token) || !city.getId().equals(offer.cityId)
                || !offer.deskSession.equals(desk == null ? NONE : desk.session())
                || player.containerMenu.containerId != offer.container
                || player.serverLevel().getServer().overworld().getGameTime() >= offer.expires
                || !city.getPylonPos().equals(offer.pylon) || !city.getClaimedPlots().equals(offer.claims)) {
            return info(STALE);
        }
        if (offer.mode.equals("MOVE")) {
            if (!(player.containerMenu instanceof CityPylonMenu) || !city.isAdmin(player.getUUID())) return info(STALE);
            String error = CityRelocation.collect(player, city, CityPlot.at(offer.dimension, offer.center));
            return error.isEmpty() ? null : moveView(null, error);
        }
        Estate estate = offer.estate;
        if (estate == null) {
            if (!player.serverLevel().dimension().location().equals(offer.dimension)
                    || !(desk == null ? player.blockPosition() : desk.pos()).equals(offer.center))
                return info("Вы сменили место. Снова откройте /estate.");
        } else if (registry.byId(estate.id()) != estate) return info(STALE);
        // A preview cannot be transferred to a new appointment or to the unrestricted city account.
        if (offer.mandate == null ? !city.isAdmin(player.getUUID())
                : estate == null || city.isAdmin(player.getUUID()) || offer.mandate != registry.government(estate.id()).mandate())
            return info(STALE);
        if (offer.mode.equals("CLOSE")) return close(estate, true);
        boolean release = offer.mode.equals("RELEASE");
        if (!release && (registry.price(city, offer.plots.size()) != offer.cost
                || !checkBorder(offer.dimension, offer.plots))) return info(STALE);

        String error = registry.transact(city, player.getUUID(), estate == null ? null : estate.id(),
                offer.name, offer.dimension, offer.center, offer.plots, release,
                amount -> amount == offer.cost && (amount == 0 || bank.spendTreasury(city.getId(), amount)));
        if (!error.isEmpty()) return view(offer.mode, estate, offer.center, offer.plots, null, error);
        Estate updated = registry.at(CityPlot.at(offer.dimension, offer.center));
        String message = release ? "Участок освобождён. Защита снята, средства не возвращаются."
                : (estate == null ? "Владение основано. " : "Земля приобретена. ") + "Списано " + offer.cost + " CR.";
        if (desk != null) {
            deskSuccess = true;
            desk = EstateDesk.begin(player, registry, city.getId(), updated.id(), desk.pos());
            if (estate == null) {
                return deskView(message);
            }
        }
        return view("EXPAND", updated, updated.office(), List.of(), null, message);
    }

    private boolean checkBorder(ResourceLocation dimension, List<CityPlot> plots) {
        ServerLevel level = player.serverLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        return level != null && plots.stream().allMatch(p -> dimension.equals(p.dimension()) && withinWorld(level, p));
    }

    private boolean withinWorld(ServerLevel level, CityPlot plot) {
        return level != null && CityRelocation.allowedPlot(player, level, plot);
    }

    private List<CityPlot> blocked(CityPlot origin, List<CityPlot> area) {
        var level = player.serverLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, origin.dimension()));
        var cells = new HashSet<CityPlot>();
        for (int x = -12; x <= 12; x++) {
            for (int z = -12; z <= 12; z++) cells.add(origin.offset(x, z));
        }
        for (var plot : area) cells.addAll(plot.neighbours());
        cells.removeAll(Set.copyOf(area));
        return cells.stream().filter(p -> !manager.isPlotFree(p) || !withinWorld(level, p)).sorted().toList();
    }

    private LandViewPayload info(String message) {
        if (desk != null) return deskView(message);
        var first = registry.list(city.getId()).stream().findFirst().orElse(null);
        return view("LIST", first, first == null ? city.getPylonPos() : first.office(), List.of(), null, message);
    }

    private LandViewPayload moveView(Offer offer, String error) {
        return view("MOVE", null, offer == null ? city.getPylonPos() : offer.center, List.of(), offer, error);
    }

    private LandViewPayload view(String mode, Estate estate, BlockPos center, List<CityPlot> selection,
                                 Offer offer, String message) {
        var estates = registry.list(city.getId());
        var holdings = estates.stream().filter(e -> desk == null || e.id().equals(desk.estateId()))
                .map(e -> new LandViewPayload.Holding(e.id(), e.name(), e.level(),
                e.plots().size(), registry.capacity(city, e), e.dimension(), e.office(),
                mode.equals("LIST") || panel != null ? EstateDesk.stewardName(player, city, registry.access(e.id())) : "",
                registry.nextLevel(city, e) > e.level())).toList();
        var dimension = city.getPylonDimension();
        List<CityPlot> area = List.of();
        var prices = new ArrayList<Long>();
        String hint = "";
        if (mode.equals("MOVE")) {
            CityPlot old = city.getPylonPlot();
            CityPlot target = CityPlot.at(dimension, center);
            area = city.getClaimedPlots().stream().map(p -> p.offset(target.plotX() - old.plotX(),
                    target.plotZ() - old.plotZ())).toList();
        } else if (estate != null) {
            dimension = estate.dimension();
            area = estate.plots().stream().sorted().toList();
            hint = registry.growthHint(city, estate);
            int owned = estates.stream().mapToInt(e -> e.plots().size()).sum();
            int remaining = registry.capacity(city, estate) - area.size();
            if (mode.equals("EXPAND") || mode.equals("RELEASE") || mode.equals("CLOSE"))
                for (int i = 0; i < remaining; i++) prices.add(EstateLimits.cost(owned + i, 1));
        } else if (mode.equals("FOUND")) {
            dimension = player.serverLevel().dimension().location();
            prices.add(registry.price(city, 1));
        }
        CityPlot anchor = CityPlot.at(dimension, center);
        List<CityPlot> unavailable = mode.equals("LIST") && estate == null ? List.of() : blocked(anchor, area);
        if (mode.equals("FOUND") && unavailable.contains(anchor) && message.isEmpty())
            message = "Участок недоступен. Выберите свободное место за пределами спавна.";
        var snapshot = desk == null ? null : desk.snapshot(player, city, manager, mode.equals("DESK"), deskSuccess);
        return new LandViewPayload(mode, city.getId(), city.getName(), city.isOwner(player.getUUID()),
                registry.slots(city), snapshot == null || snapshot.admin() ? bank.treasury(city.getId()) : 0,
                holdings, estate == null ? NONE : estate.id(),
                dimension, center, area, unavailable, selection, prices, hint, message,
                offer == null ? NONE : offer.token, offer == null ? 0 : offer.cost, snapshot, panel,
                estate != null && (desk != null || panel != null)
                        ? EstateAdministration.snapshot(player, city, registry, estate) : GovernmentView.EMPTY);
    }
}
