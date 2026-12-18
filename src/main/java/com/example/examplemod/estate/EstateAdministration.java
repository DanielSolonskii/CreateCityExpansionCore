package com.example.examplemod.estate;

import com.example.examplemod.city.City;
import com.example.examplemod.network.CityNotificationPayload;
import com.example.examplemod.network.GovernmentView;
import com.example.examplemod.network.LandActionPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.UUID;
import java.util.WeakHashMap;

import static com.example.examplemod.network.LandActionPayload.NONE;

/** Common commands for a validated desk or pylon. The registry checks every permission again. */
final class EstateAdministration {
    private static final WeakHashMap<ServerPlayer, Long> NEXT_REMINDER = new WeakHashMap<>();

    private EstateAdministration() {}

    static boolean accepts(String action) {
        return switch (action) {
            case "APPOINT", "UNSEAT", "REQUEST", "CANCEL_REQ", "APPROVE", "DENY",
                    "RENAME", "STEWARD", "DISMISS", "BUILD", "REVOKE" -> true;
            default -> false;
        };
    }

    // Keep an active grant bound by identity: renewing identical terms still starts a new allowance.
    static boolean current(EstateGovernment prior, EstateGovernment now) {
        return prior.mandate() == now.mandate();
    }

    static String apply(ServerPlayer player, City city, EstateManager registry, Estate estate, LandActionPayload request) {
        UUID actor = player.getUUID();
        UUID former = registry.government(estate.id()).governor();
        String action = request.action();
        String error = switch (action) {
            case "RENAME" -> registry.rename(estate, actor, request.name());
            case "STEWARD", "DISMISS", "BUILD", "REVOKE" ->
                    registry.updateAccess(estate, actor, request.subject(), action);
            case "APPOINT" -> {
                // The existing command carries the requested flags, days and decimal ceiling.
                // The client never quotes a debit, a balance, a payer or an absolute expiration.
                if (!request.name().matches("[0-9]{1,10}")) yield "Введите целый лимит от 0 до 1 000 000 000 CR.";
                yield registry.govern(estate, actor, request.subject(), action,
                        request.x(), request.z(), Long.parseLong(request.name()));
            }
            case "REQUEST", "CANCEL_REQ" -> registry.govern(estate, actor, actor, action, 0, 0, 0);
            case "UNSEAT", "APPROVE", "DENY" ->
                    registry.govern(estate, actor, request.subject(), action, 0, 0, 0);
            default -> "Неизвестное действие с владением.";
        };
        if (error.isEmpty()) notifyDecision(player, city, registry, estate, request, former);
        return error;
    }

    private static void notifyDecision(ServerPlayer actor, City city, EstateManager registry, Estate estate,
                                       LandActionPayload request, UUID former) {
        var online = actor.serverLevel().getServer().getPlayerList();
        if ("REQUEST".equals(request.action())) {
            long now = net.minecraft.Util.getMillis();
            var gov = registry.government(estate.id());
            var steward = registry.access(estate.id()).steward();
            for (var player : online.getPlayers()) {
                var id = player.getUUID();
                if (!city.hasPrimaryMember(id) || !(city.isAdmin(id) || id.equals(steward)
                        || gov.allows(id, EstateGovernment.STAFF))) continue;
                if (NEXT_REMINDER.getOrDefault(player, 0L) > now) continue;
                NEXT_REMINDER.put(player, now + 60_000);
                notice(player, estate, "Новая заявка на строительство");
            }
            return;
        }
        String message = switch (request.action()) {
            case "APPOINT" -> "Вас назначили губернатором";
            case "UNSEAT" -> "Ваши полномочия губернатора отозваны";
            case "APPROVE" -> "Заявка на строительство одобрена";
            case "DENY" -> "Заявка на строительство отклонена";
            case "REVOKE" -> "Местное разрешение отозвано";
            default -> null;
        };
        if (message != null) notice(online.getPlayer(request.subject()), estate, message);
        if ("APPOINT".equals(request.action()) && former != null && !former.equals(request.subject()))
            notice(online.getPlayer(former), estate, "Ваши полномочия губернатора прекращены");
    }

    private static void notice(ServerPlayer player, Estate estate, String text) {
        if (player != null) PacketDistributor.sendToPlayer(player, new CityNotificationPayload(estate.name(), text));
    }

    static String success(String action) {
        return switch (action) {
            case "RENAME" -> "Название владения сохранено.";
            case "APPOINT" -> "Губернатор назначен. Лимит действует до конца назначения.";
            case "UNSEAT" -> "Полномочия губернатора отозваны.";
            case "REQUEST" -> "Заявка на строительство отправлена.";
            case "CANCEL_REQ" -> "Заявка отозвана.";
            case "DENY" -> "Заявка отклонена.";
            case "STEWARD" -> "Управляющий назначен. Он может выдавать права на строительство в этом владении.";
            case "DISMISS" -> "Управляющий снят. Права от города сохранены.";
            case "BUILD", "APPROVE" -> "Строительство разрешено в этом владении.";
            case "REVOKE" -> "Местное разрешение отозвано. Права от города сохранены.";
            default -> throw new IllegalArgumentException(action);
        };
    }

    static GovernmentView snapshot(ServerPlayer player, City city, EstateManager registry, Estate estate) {
        var actor = player.getUUID();
        var gov = registry.government(estate.id());
        var access = registry.access(estate.id());
        boolean admin = city.isAdmin(actor);
        boolean details = admin || gov.governs(actor);
        boolean staff = admin || actor.equals(access.steward()) || gov.allows(actor, EstateGovernment.STAFF);
        boolean pending = gov.requests().contains(actor);
        var governor = gov.governor() == null ? null : city.getMember(gov.governor());
        return new GovernmentView(governor == null ? NONE : gov.governor(),
                governor == null ? "" : EstateDesk.residentName(player, governor),
                details ? gov.powers() : 0, details ? gov.expiresAt() : 0,
                details ? gov.budget() : 0, details ? gov.spent() : 0,
                city.isOwner(actor), staff, admin || gov.allows(actor, EstateGovernment.RENAME),
                admin || gov.allows(actor, EstateGovernment.EXPAND),
                city.hasPrimaryMember(actor) && !city.canBuild(actor) && !access.permits(actor)
                        && !gov.governs(actor) && !pending,
                pending, staff ? gov.requests().stream().sorted().toList() : List.of());
    }
}
