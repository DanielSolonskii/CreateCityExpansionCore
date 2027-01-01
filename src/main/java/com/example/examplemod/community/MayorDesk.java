package com.example.examplemod.community;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.alliance.AllianceSavedData;
import com.example.examplemod.alliance.AllianceService;
import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.city.*;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.projects.Project;
import com.example.examplemod.projects.ProjectManager;
import com.example.examplemod.projects.ProjectNetworkHandlers;
import com.google.gson.JsonObject;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/** Public entry points for the authenticated relay. Only a live city owner can read or mutate the city. */
public final class MayorDesk {
    private MayorDesk() {}

    static boolean owns(City city, UUID actor) {
        return city != null && actor != null && city.isOwner(actor) && city.hasPrimaryMember(actor)
                && CityAuthority.role(city, actor) == CityMember.Role.OWNER;
    }

    private static City owned(MinecraftServer server, UUID actor, UUID cityId) {
        if (actor == null || cityId == null || !server.isSameThread()) return null;
        City city = CityManager.get(server.overworld()).getCity(cityId);
        return owns(city, actor) ? city : null;
    }

    public static JsonObject view(MinecraftServer server, UUID actor, UUID cityId) {
        var city = owned(server, actor, cityId);
        return city == null ? null : new MayorDeskView(server, city).build();
    }

    public static String execute(MinecraftServer server, UUID actor, UUID cityId, String kind, JsonObject args, UUID requestId) {
        if ("RECRUIT".equals(kind)) {
            if (actor == null || cityId == null || !server.isSameThread()) return "permission";
            City recruiting = CityManager.get(server.overworld()).getCity(cityId);
            if (!CityRecruitment.allowed(recruiting, actor)) return "permission";
            if (requestId == null || !valid(kind, args)) return "invalid";
            return MayorDeskReceipts.get(server).once(requestId, actor, cityId, kind, args, () ->
                    CityRecruitment.get(server).change(recruiting, actor, text(args, "specialty"), System.currentTimeMillis()));
        }
        City city = owned(server, actor, cityId);
        if (city == null) return "permission";
        if (requestId == null || !valid(kind, args)) return "invalid";
        return MayorDeskReceipts.get(server).once(requestId, actor, cityId, kind, args, () -> switch (kind) {
            case "INVITE" -> {
                UUID target = id(args, "target");
                CommunityService.reconcileInvites(server, target);
                yield CommunityService.invite(server, actor, target, cityId);
            }
            case "REVOKE" -> revoke(server, city, actor, id(args, "token"));
            case "ROLE" -> role(server, city, actor, args);
            case "ASSIGN", "RETURN" -> project(server, city, actor, kind, args, requestId);
            case "YES", "NO", "ALLIANCE_ACCEPT", "ALLIANCE_DECLINE" ->
                    alliance(server, city, actor, kind, args, requestId);
            case "ANNOUNCE" -> announce(server, city, actor, text(args, "text").strip());
            case "DECLINE_APPLICATION" -> "ok"; // Application storage is owned by the backend.
            default -> "invalid";
        });
    }

    private static String text(JsonObject args, String key) {
        var field = args.get(key);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString() ? field.getAsString() : "";
    }

    private static UUID id(JsonObject args, String key) {
        String raw = text(args, key);
        if (raw.length() != 36) return null;
        try {
            UUID id = UUID.fromString(raw);
            return id.toString().equalsIgnoreCase(raw) ? id : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean versioned(JsonObject args) {
        var value = args.get("revision");
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return false;
        try {
            long revision = Long.parseLong(value.getAsString());
            return revision >= 0 && revision < Long.MAX_VALUE;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    static boolean valid(String kind, JsonObject args) {
        if (kind == null || args == null) return false;
        return switch (kind) {
            case "RECRUIT" -> args.size() == 1 && CityRecruitment.valid(text(args, "specialty"));
            case "INVITE" -> args.size() == 1 && id(args, "target") != null;
            case "REVOKE" -> args.size() == 1 && id(args, "token") != null;
            case "ROLE" -> args.size() == 3 && id(args, "target") != null
                    && assignable(text(args, "role")) && assignable(text(args, "previousRole"));
            case "ASSIGN" -> args.size() == 3 && id(args, "project") != null && versioned(args) && id(args, "target") != null;
            case "RETURN" -> args.size() == 3 && id(args, "project") != null && versioned(args)
                    && AllianceBook.validText(text(args, "note"), 512, false);
            case "YES", "NO" -> args.size() == 3 && id(args, "alliance") != null && versioned(args) && id(args, "vote") != null;
            case "ALLIANCE_ACCEPT", "ALLIANCE_DECLINE" -> args.size() == 2 && id(args, "alliance") != null && versioned(args);
            case "ANNOUNCE" -> args.size() == 1 && AllianceBook.validText(text(args, "text"), 128, false);
            case "DECLINE_APPLICATION" -> args.size() == 0;
            default -> false;
        };
    }

    private static boolean assignable(String role) {
        return switch (role) {
            case "ADMIN", "BUILDER", "ENGINEER", "RESIDENT", "TREASURER" -> true;
            default -> false;
        };
    }

    private static String revoke(MinecraftServer server, City city, UUID actor, UUID token) {
        var invite = city.getInvites().stream().filter(i -> i.token().equals(token)).findFirst().orElse(null);
        if (invite == null) return "stale";
        UUID target = invite.getPlayerId();
        CommunityService.reconcileInvites(server, target);
        if (city.getInvite(target) != invite) return "stale";
        city.removeInvite(target);
        CityManager.get(server.overworld()).setDirty();
        CommunityInbox.get(server).resolve(target, token, "city_invite_revoked");
        var data = CommunityData.get(server);
        data.outbox.removeIf(n -> token.equals(n.token()));
        data.audit(city.getId(), actor, target, "revoked");
        return "ok";
    }

    static String setRole(City city, UUID actor, UUID target, CityMember.Role previous, CityMember.Role next) {
        if (!owns(city, actor) || !CityAuthority.assign(city, actor, target, next)) return "permission";
        if (CityAuthority.role(city, target) != previous) return "stale";
        if (previous == next) return "state";
        city.setMemberRole(target, next);
        return "ok";
    }

    private static String role(MinecraftServer server, City city, UUID actor, JsonObject args) {
        UUID target = id(args, "target");
        var next = CityMember.Role.valueOf(text(args, "role"));
        String result = setRole(city, actor, target, CityMember.Role.valueOf(text(args, "previousRole")), next);
        if (!"ok".equals(result)) return result;
        CityManager.get(server.overworld()).setDirty();
        CommunityData.get(server).audit(city.getId(), actor, target, "role:" + next.name());
        CityInviteDirectory.publishMembers(server, city);
        return "ok";
    }

    private static String project(MinecraftServer server, City city, UUID actor, String kind, JsonObject args, UUID request) {
        var manager = EconomyManager.get(server.overworld()).projects();
        var project = manager.get(id(args, "project"));
        if (project == null || project.scope() != Project.Scope.CITY || !city.getId().equals(project.city())) return "missing";
        long revision = args.get("revision").getAsLong();
        if (revision != project.revision()) return "stale";
        var action = ProjectManager.Action.valueOf(kind);
        UUID target = id(args, "target");
        if (action == ProjectManager.Action.ASSIGN && (project.status() != Project.Status.OPEN
                || !city.hasPrimaryMember(target))) return "applicant";
        var authority = ProjectNetworkHandlers.actor(actor, false, CityManager.get(server.overworld()), city);
        var command = new ProjectManager.Command(request, project.id(), revision, action, target, 0, false,
                text(args, "note").strip(), null);
        String result = manager.execute(authority, command);
        if ("ok".equals(result)) CommunityData.get(server).audit(city.getId(), actor, target, kind);
        return result;
    }

    private static String alliance(MinecraftServer server, City city, UUID actor, String kind, JsonObject args, UUID request) {
        var directory = AllianceService.directory(CityManager.get(server.overworld()));
        var own = directory.get(city.getId());
        var data = AllianceSavedData.get(server);
        var book = data.book;
        long now = System.currentTimeMillis();
        var funds = com.example.examplemod.economy.EconomyManager.get(server.overworld()).states();
        if (book.reconcile(directory, now, funds)) data.setDirty();
        var alliance = book.get(id(args, "alliance"));
        if (alliance == null) return "missing";
        var action = switch (kind) {
            case "ALLIANCE_ACCEPT" -> AllianceBook.Action.ACCEPT;
            case "ALLIANCE_DECLINE" -> AllianceBook.Action.DECLINE;
            default -> AllianceBook.Action.valueOf(kind);
        };
        var command = new AllianceBook.Command(request, action, alliance.id, id(args, "vote"),
                args.get("revision").getAsLong(), "", "", 0, 0);
        var invitations = new HashSet<>(alliance.invitations.keySet());
        var previousProposals = java.util.Map.copyOf(alliance.proposals);
        boolean foundedBefore = alliance.founded;
        String result = book.apply(command, actor, own, directory, PlayerNames.name(server, actor), now, funds);
        if (!"ok".equals(result) && !"voted".equals(result)) return result;
        data.setDirty();
        CommunityData.get(server).audit(city.getId(), actor, null, kind);
        if (!foundedBefore && alliance.founded)
            AllianceService.publishFoundation(server, alliance, directory, actor, now);
        var inbox = CommunityInbox.get(server);
        if (action == AllianceBook.Action.ACCEPT || action == AllianceBook.Action.DECLINE) {
            for (var event : inbox.history(actor))
                if ("alliance_invite".equals(event.kind()) && alliance.id.equals(event.alliance())) inbox.read(actor, event.id());
            if (action == AllianceBook.Action.ACCEPT && alliance.founded)
                CityGazette.get(server).publish(CityGazette.Kind.ALLY, city.getId(), actor, city.getName(),
                        alliance.name, Integer.toString(alliance.cities.size()), now);
        }
        // Match the in-game service when a majority issues an invitation or closes a council question.
        for (UUID invited : alliance.invitations.keySet()) {
            if (!invitations.contains(invited) && directory.containsKey(invited))
                inbox.add(directory.get(invited).owner(), request, "alliance_invite", actor, null, alliance.id, alliance.name, now);
        }
        for (UUID recipient : AllianceService.ballotRecipients(book, alliance, directory, previousProposals))
            inbox.add(recipient, request, "council_closed", actor, null, alliance.id, alliance.name, now);
        return "ok";
    }

    private static String announce(MinecraftServer server, City city, UUID actor, String text) {
        CityGazette.get(server).publish(CityGazette.Kind.ANNOUNCE, city.getId(), actor,
                PlayerNames.name(server, actor), city.getName(), text, System.currentTimeMillis());
        CommunityData.get(server).audit(city.getId(), actor, null, "ANNOUNCE");
        var message = Component.translatable("gui.createcityexpansioncore.community.mayor.announcement", city.getName(), text);
        for (var player : server.getPlayerList().getPlayers()) {
            if (city.hasPrimaryMember(player.getUUID())) player.sendSystemMessage(message);
        }
        return "ok";
    }
}
