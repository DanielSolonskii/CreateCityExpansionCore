package com.example.examplemod.community;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.alliance.AllianceSavedData;
import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.cargo.center.*;
import com.example.examplemod.city.*;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.economy.MayorTreasury;
import com.example.examplemod.projectboard.MayorBoards;
import com.example.examplemod.projects.Project;
import com.example.examplemod.projects.ProjectManager;
import com.example.examplemod.projects.ProjectNetworkHandlers;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

/** One authenticated server-thread snapshot. The relay can serialize it off-thread without accessing the world. */
final class MayorDeskView {
    private final MinecraftServer server;
    private final City city;
    private final CityManager cities;
    private final EconomyManager economy;
    private final UUID cityId;
    private final UUID actor;
    private final long now = System.currentTimeMillis();
    private final Map<UUID, String> names = new HashMap<>();

    MayorDeskView(MinecraftServer server, City city) {
        this.server = server;
        this.city = city;
        this.cities = CityManager.get(server.overworld());
        this.economy = EconomyManager.get(server.overworld());
        this.cityId = city.getId();
        this.actor = city.getOwner();
    }

    private String name(UUID id) {
        return names.computeIfAbsent(id, player -> PlayerNames.name(server, player));
    }

    JsonObject build() {
        var result = new JsonObject();
        result.addProperty("cityId", cityId.toString());
        result.addProperty("name", city.getName());
        result.addProperty("description", city.getIdentity().description());
        result.addProperty("level", city.getLevel());
        result.addProperty("color", city.getColorRgb());
        result.addProperty("updatedAt", now);
        residents(result);
        diplomacy(result);
        result.add("projects", projects());
        result.add("territory", territory());
        result.add("treasury", MayorTreasury.view(economy, city, actor, this::name));
        result.add("logistics", logistics());
        result.add("audit", audit());
        return result;
    }

    private JsonObject player(UUID id) {
        var person = new JsonObject();
        person.addProperty("id", id.toString());
        person.addProperty("name", name(id));
        return person;
    }

    private void residents(JsonObject result) {
        var members = new JsonArray();
        int online = 0;
        var residents = city.getPrimaryMembers();
        for (var member : residents) {
            UUID id = member.getPlayerId();
            boolean present = server.getPlayerList().getPlayer(id) != null;
            if (present) online++;
            if (members.size() >= 256) continue;
            var row = player(id);
            row.addProperty("role", member.getRole().name());
            row.addProperty("online", present);
            members.add(row);
        }
        result.add("members", members);
        result.addProperty("online", online);
        result.addProperty("memberCount", residents.size());
        var invites = new JsonArray();
        var inbox = CommunityInbox.get(server);
        for (var invite : city.getInvites()) {
            UUID target = invite.getPlayerId();
            if (invite.getInvokerId() != null && !CityRecruitment.allowed(city, invite.getInvokerId())) continue;
            if (cities.getMemberCity(target) != null) continue;
            // Keep legacy invitations with no creation event, just as CommunityService.reconcileInvites does.
            if (inbox.history(target).stream().anyMatch(event -> event.id().equals(invite.token())
                    && now - event.time() > 7L * 24 * 60 * 60 * 1000)) continue;
            var row = new JsonObject();
            row.addProperty("token", invite.token().toString());
            row.addProperty("name", name(target));
            invites.add(row);
            if (invites.size() >= 64) break;
        }
        result.add("invites", invites);
    }

    private JsonArray projects() {
        return projects(actor);
    }

    JsonArray projects(UUID viewer) {
        var rows = new JsonArray();
        if (viewer == null || !city.hasPrimaryMember(viewer) || !CityAuthority.review(city, viewer)) return rows;
        var authority = ProjectNetworkHandlers.actor(viewer, false, cities, city);
        boolean mayor = MayorDesk.owns(city, viewer);
        for (var project : economy.projects().all()) {
            if (project.scope() != Project.Scope.CITY || !ProjectManager.visibleTo(authority, project)
                    || project.status().terminal()) continue;
            var row = projectRow(project.id(), project.title(), project.status().name(), project.revision(), project.reward(), mayor);
            var description = project.description();
            if (description.length() > 256)
                description = description.substring(0, Character.isHighSurrogate(description.charAt(255)) ? 255 : 256) + "…";
            row.addProperty("description", description);
            if (project.executor() != null) row.addProperty("executor", name(project.executor().representative()));
            if (mayor && project.status() == Project.Status.OPEN) {
                var applicants = row.getAsJsonArray("applicants");
                for (var candidate : project.applicants()) {
                    if (candidate.kind() == Project.ApplicantKind.PLAYER && city.hasPrimaryMember(candidate.id()))
                        applicants.add(player(candidate.id()));
                    if (applicants.size() >= 16) break;
                }
                row.addProperty("canAssign", applicants.size() > 0);
            }
            row.addProperty("canReturn", mayor && project.status() == Project.Status.REVIEW && project.executor() != null
                    && !viewer.equals(project.executor().representative()));
            rows.add(row);
            if (rows.size() >= 64) return rows;
        }

        // Works at an industrial controller or public board have no contract lifecycle or remote inventory actions.
        for (var mine : city.getProjects()) {
            if (!cityId.equals(mine.cityId())) continue;
            var row = projectRow(mine.projectId(), "Промышленная шахта", mine.projectType().name(), 0, 0, mayor);
            row.addProperty("description", coordinates(mine.controllerPos()));
            rows.add(row);
            if (rows.size() >= 64) return rows;
        }
        for (var pin : MayorBoards.inCity(server, city, 64 - rows.size())) {
            UUID id = UUID.nameUUIDFromBytes(("board/" + cityId + "/" + pin.pos().asLong()).getBytes(StandardCharsets.UTF_8));
            var row = projectRow(id, pin.title().isBlank() ? "Доска проектов" : pin.title(),
                    pin.completed()?"COMPLETED":pin.accepting() || pin.openings()>0 ? "BOARD_OPEN" : "BOARD_PAUSED", 0, 0, mayor);
            String progress=pin.facility().large()?pin.progress()+"% · ":"";
            String jobs=pin.openings()>0?" · Подряды "+pin.openings():"";
            row.addProperty("description", progress+coordinates(pin.pos())+jobs+(pin.stage().isBlank()?"":" · "+pin.stage()));
            rows.add(row);
        }
        return rows;
    }

    private static JsonObject projectRow(UUID id, String title, String status, long revision, long reward, boolean mayor) {
        var row = new JsonObject();
        row.addProperty("id", id.toString());
        row.addProperty("title", title);
        row.addProperty("status", status);
        row.addProperty("revision", revision);
        row.addProperty("reward", reward);
        row.addProperty("canAssign", false);
        row.addProperty("canReturn", false);
        if (mayor) row.add("applicants", new JsonArray());
        return row;
    }

    private void diplomacy(JsonObject result) {
        var book = AllianceSavedData.get(server).book;
        var own = book.city(cityId);
        var votes = new JsonArray();
        var alliances = new JsonArray();
        if (own != null) {
            result.addProperty("allianceName", own.name);
            var members = new HashSet<UUID>();
            for (var member : city.getPrimaryMembers()) members.add(member.getPlayerId());
            var ref = new AllianceBook.CityRef(cityId, city.getName(), actor, members);
            if (city.isOwner(actor)) {
                for (var proposal : own.proposals.values()) {
                    if (proposal.expires <= now || !book.canVote(own, ref, actor, proposal)) continue;
                    var target = proposal.target == null ? null : cities.getCity(proposal.target);
                    var state = proposal.target == null ? null : book.get(proposal.target);
                    String title = switch (proposal.kind) {
                        case INVITE -> target == null ? null : "Пригласить город «" + target.getName() + "»";
                        case EXCLUDE -> target == null ? null : "Исключить город «" + target.getName() + "»";
                        case RENAME -> "Утвердить название «" + proposal.text + "»";
                        case RESOLUTION -> "Решение без автоматических действий — " + proposal.text;
                        case FOUND -> target == null ? null : "Учредить государство «" + proposal.stateName
                                + "». Столица — " + target.getName() + ". Устав — " + proposal.text;
                        case CHARTER -> "Принять устав «" + proposal.text + "»";
                        case CAPITAL -> target == null ? null : "Перенести столицу в «" + target.getName() + "»";
                        case ELECT -> target == null ? null : "Избрать главой на 30 дней представителя города «"
                                + target.getName() + "» — " + name(book.representative(own,
                                new AllianceBook.CityRef(target.getId(), target.getName(), target.getOwner(),
                                target.getPrimaryMembers().stream().map(CityMember::getPlayerId).collect(java.util.stream.Collectors.toSet()))));
                        case HERALDRY -> "Изменить герб на №" + (proposal.emblem + 1)
                                + " и цвет на " + String.format(Locale.ROOT, "#%06X", proposal.color);
                        case TRUST, UNTRUST -> state == null ? null : (proposal.kind == AllianceBook.Action.TRUST
                                ? "Доверять государству «" : "Отозвать доверие к государству «") + state.name + "»";
                        case PAYOUT -> target == null ? null : "Выплатить " + proposal.text + " CR из государственной казны городу «" + target.getName() + "»";
                        case DISSOLVE -> "Расформировать государство «" + own.name + "»";
                        default -> null;
                    };
                    if (title == null) continue;
                    var row = new JsonObject();
                    row.addProperty("id", proposal.id.toString());
                    row.addProperty("title", title);
                    row.addProperty("expires", proposal.expires);
                    row.addProperty("revision", own.revision);
                    row.addProperty("alliance", own.id.toString());
                    votes.add(row);
                }
            }
        } else {
            for (var alliance : book.all()) {
                long expires = alliance.invitations.getOrDefault(cityId, 0L);
                if (expires <= now) continue;
                var row = new JsonObject();
                row.addProperty("id", alliance.id.toString());
                row.addProperty("name", alliance.name);
                row.addProperty("revision", alliance.revision);
                row.addProperty("expires", expires);
                alliances.add(row);
                if (alliances.size() >= 32) break;
            }
        }
        result.add("votes", votes);
        result.add("alliances", alliances);
        var relations = new JsonArray();
        for (var other : cities.getCities()) {
            UUID id = other.getId();
            if (cityId.equals(id)) continue;
            var labels = new ArrayList<String>();
            if (own != null && own.cities.contains(id)) labels.add(own.founded ? "Одно государство" : "Участник проекта");
            if (cities.partners(cityId, id)) labels.add("Взаимное доверие");
            else if (cities.trusts(cityId, id)) labels.add("Мы доверяем");
            else if (cities.trusts(id, cityId)) labels.add("Нам доверяют");
            if (cities.grantsTerritoryAccess(cityId, id)) labels.add("Есть доступ к нам");
            if (cities.grantsTerritoryAccess(id, cityId)) labels.add("Нам открыт доступ");
            if (cities.grantsStateAccess(cityId, id)) labels.add("Доступ к нам через государство");
            if (cities.grantsStateAccess(id, cityId)) labels.add("Наш доступ через государство");
            if (labels.isEmpty()) continue;
            var row = new JsonObject();
            row.addProperty("name", other.getName());
            row.addProperty("status", String.join(" · ", labels));
            relations.add(row);
            if (relations.size() >= 64) break;
        }
        result.add("relations", relations);
    }

    private static String coordinates(BlockPos pos) {
        return "X " + pos.getX() + " · Y " + pos.getY() + " · Z " + pos.getZ();
    }

    private JsonObject territory() {
        var result = new JsonObject();
        result.addProperty("plots", city.getClaimedPlotCount());
        result.addProperty("blocks", city.getTerritoryBlockCount());
        var areas = new JsonArray();
        var pylon = city.getPylonPlot();
        var plots = city.getClaimedPlots().stream().sorted(Comparator.comparing((CityPlot plot) -> !plot.equals(pylon))
                .thenComparing(Comparator.naturalOrder())).limit(64).toList();
        for (var plot : plots) {
            var row = new JsonObject();
            boolean central = plot.equals(pylon);
            row.addProperty("name", central ? "Городской пилон" : "Участок " + plot.plotX() + ", " + plot.plotZ());
            row.addProperty("x", central ? city.getPylonPos().getX() : plot.centerX());
            row.addProperty("z", central ? city.getPylonPos().getZ() : plot.centerZ());
            areas.add(row);
        }
        result.add("areas", areas);
        return result;
    }

    private JsonObject logistics() {
        // Only assets owned by the city itself. An owner's personal goods and shared access are unrelated.
        var owner = new OwnerRef(OwnerRef.Kind.CITY, cityId);
        var lines = CargoLineRegistry.get(server);
        var stations = lines.stations();
        var routes = new JsonArray();
        for (var line : lines.all()) {
            if (!owner.equals(CargoLineRegistry.access(server, line).owner())) continue;
            boolean broken = line.stops().size() < 2 || line.stops().stream()
                    .anyMatch(stop -> !stop.point().equals(stations.get(stop.station())));
            var row = new JsonObject();
            row.addProperty("name", line.name());
            row.addProperty("status", !line.enabled() ? "Приостановлен" : broken ? "Нарушена привязка станций"
                    : line.trains().isEmpty() ? "Нет поездов" : "Включён · станций " + line.stops().size());
            row.addProperty("problem", line.enabled() && (broken || line.trains().isEmpty()));
            routes.add(row);
            if (routes.size() >= 24) break;
        }
        var warehouses = new JsonArray();
        for (var warehouse : CargoWarehouseRegistry.get(server).all()) {
            if (!owner.equals(CargoWarehouseRegistry.access(server, warehouse).owner())) continue;
            var row = new JsonObject();
            row.addProperty("name", warehouse.name());
            row.addProperty("detail", coordinates(warehouse.ticker().pos()));
            warehouses.add(row);
            if (warehouses.size() >= 24) break;
        }
        var deliveries = new JsonArray();
        for (var shipment : CargoShipmentRegistry.get(server).all().reversed()) {
            if (!owner.equals(shipment.owner())) continue;
            var row = new JsonObject();
            row.addProperty("name", shipment.type().getHoverName().getString() + " × " + shipment.quantity());
            row.addProperty("status", switch (shipment.stage()) {
                case REQUESTED -> "Ожидает упаковки";
                case PACKAGED -> "Упакована";
                case IN_TRANSIT -> "В пути";
                case TRANSSHIPMENT -> "Перегрузка";
                case ARRIVED -> "Прибыла";
                case DELIVERED -> "Доставлена";
                case COMPLETED -> "Завершена";
                case BLOCKED -> "Заблокирована";
                case FAILED -> "Ошибка";
                case CANCELLED -> "Отменена";
            });
            deliveries.add(row);
            if (deliveries.size() >= 24) break;
        }
        var result = new JsonObject();
        result.add("routes", routes);
        result.add("warehouses", warehouses);
        result.add("deliveries", deliveries);
        return result;
    }

    private JsonArray audit() {
        var rows = new JsonArray();
        for (var event : CommunityData.get(server).audit.reversed()) {
            if (!event.hasUUID("City") || !cityId.equals(event.getUUID("City")) || !event.hasUUID("Actor")) continue;
            String action = switch (event.getString("Action")) {
                case "invited" -> "Приглашение в город";
                case "revoked" -> "Отзыв приглашения";
                case "joined" -> "Вступление в город";
                case "declined" -> "Отказ от приглашения";
                case "kicked" -> "Исключение из города";
                case "left" -> "Выход из города";
                case "ownership_transferred" -> "Передача полномочий мэра";
                case "role:ADMIN" -> "Назначение администратора";
                case "role:BUILDER" -> "Назначение строителя";
                case "role:ENGINEER" -> "Назначение инженера";
                case "role:TREASURER" -> "Назначение казначея";
                case "role:RESIDENT" -> "Назначение жителя";
                case "ASSIGN" -> "Назначение исполнителя";
                case "RETURN" -> "Возврат проекта на доработку";
                case "YES" -> "Голос за предложение совета";
                case "NO" -> "Голос против предложения совета";
                case "ALLIANCE_ACCEPT" -> "Принято приглашение города";
                case "ALLIANCE_DECLINE" -> "Отклонено приглашение города";
                case "ANNOUNCE" -> "Объявление в городской газете";
                default -> null;
            };
            if (action == null) continue;
            String participants = name(event.getUUID("Actor"));
            if (event.hasUUID("Target")) participants += " → " + name(event.getUUID("Target"));
            var row = new JsonObject();
            row.addProperty("at", event.getLong("Time"));
            row.addProperty("text", action + " · " + participants);
            rows.add(row);
            if (rows.size() >= 32) break;
        }
        return rows;
    }
}
