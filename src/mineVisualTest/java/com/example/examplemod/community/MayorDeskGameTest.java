package com.example.examplemod.community;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.alliance.AllianceSavedData;
import com.example.examplemod.alliance.AllianceService;
import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityGazette;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityMember.Role;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.profile.PlayerProfile;
import com.example.examplemod.profile.ProfileSavedData;
import com.example.examplemod.projects.*;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class MayorDeskGameTest {
    @GameTest(template = "auger_empty", timeoutTicks = 200)
    public static void offlineCityDesk(GameTestHelper h) {
        var server = h.getLevel().getServer();
        var cities = CityManager.get(server.overworld());
        UUID owner = UUID.randomUUID(), worker = UUID.randomUUID(), guest = UUID.randomUUID();
        City city = cities.createCity("Mayor test", owner, h.getLevel().dimension().location(), new BlockPos(74751, 70, 74751));
        city.addMember(worker);
        UUID id = city.getId();
        PlayerNames.remember(server, owner, "MayorAda");
        PlayerNames.remember(server, worker, "WorkerAlex");
        PlayerNames.remember(server, guest, "GuestSam");
        ProfileSavedData.get(server).update(guest, guest, new PlayerProfile.Settings("Test", PlayerProfile.DEFAULT_SHOWCASE, 0));
        check(h, MayorDesk.view(server, worker, id) == null, "resident cannot access desk");
        var desk = MayorDesk.view(server, owner, id);
        check(h, desk.getAsJsonArray("members").size() == 2 && desk.get("online").getAsInt() == 0, "offline city");
        check(h, desk.getAsJsonObject("territory").get("plots").getAsInt() == 1, "actual claims");
        check(h, desk.getAsJsonObject("treasury").get("balance").getAsLong() == EconomyManager.get(server.overworld()).treasury(id),
                "city treasury");

        var invite = new JsonObject();
        invite.addProperty("target", guest.toString());
        UUID request = UUID.randomUUID();
        check(h, "permission".equals(MayorDesk.execute(server, worker, id, "INVITE", invite, request)), "worker denied");
        check(h, "ok".equals(MayorDesk.execute(server, owner, id, "INVITE", invite, request)), "invite offline guest");
        var revoke = new JsonObject();
        revoke.addProperty("token", city.getInvite(guest).token().toString());
        check(h, "ok".equals(MayorDesk.execute(server, owner, id, "REVOKE", revoke, UUID.randomUUID())), "revoke invitation");
        check(h, "ok".equals(MayorDesk.execute(server, owner, id, "INVITE", invite, request)) && !city.hasInvite(guest),
                "retry after revocation does not reissue invitation");
        MayorDesk.execute(server, owner, id, "INVITE", invite, UUID.randomUUID());
        check(h, "stale".equals(MayorDesk.execute(server, owner, id, "REVOKE", revoke, UUID.randomUUID())) && city.hasInvite(guest),
                "old token does not revoke a new invite");
        var news = new JsonObject();
        news.addProperty("text", "Please meet at the city hall");
        request = UUID.randomUUID();
        var paper = CityGazette.get(server);
        long revision = paper.revision();
        for (int i = 0; i < 2; i++)
            check(h, "ok".equals(MayorDesk.execute(server, owner, id, "ANNOUNCE", news, request)), "announce");
        check(h, paper.revision() == revision + 1, "one publication on retry");

        contracts(h, server, cities, city, worker);
        council(h, server, cities, city);
        check(h, city.transferOwnership(owner, worker), "transfer in game");
        check(h, MayorDesk.view(server, owner, id) == null, "previous mayor loses view");
        check(h, "permission".equals(MayorDesk.execute(server, owner, id, "ANNOUNCE", news, request)), "rights before replay");
        h.succeed();
    }

    private static void contracts(GameTestHelper h, MinecraftServer server, CityManager cities, City city, UUID worker) {
        UUID owner = city.getOwner();
        var manager = EconomyManager.get(server.overworld()).projects();
        var mayor = ProjectNetworkHandlers.actor(owner, false, cities, city);
        var member = ProjectNetworkHandlers.actor(worker, false, cities, city);
        var zone = new ProjectZone(city.getPylonDimension(), ProjectZone.Shape.RECTANGLE, 74750, 74750, 74759, 74759);
        var draft = new ProjectManager.Draft(Project.Scope.CITY, "Station", "", Project.Category.RAILWAY, zone,
                List.of(new Project.Stage("Roof", false)), Project.Funding.FREE, 0);
        UUID create = UUID.randomUUID();
        check(h, "ok".equals(manager.execute(mayor, new ProjectManager.Command(create, null, 0, ProjectManager.Action.CREATE,
                null, 0, false, "", draft))), "seed city contract");
        UUID project = manager.all().stream().filter(p -> create.equals(p.creationRequest())).findFirst().orElseThrow().id();
        UUID official = UUID.randomUUID();
        city.addMember(official, Role.ENGINEER);
        UUID cityId = city.getId();
        check(h, MayorOffice.view(server, owner, cityId) == null && MayorOffice.view(server, worker, cityId) == null,
                "owner and resident do not receive office projection");
        check(h, MayorOffice.view(server, official, UUID.randomUUID()) == null, "office bound to city");
        var engineer = MayorOffice.view(server, official, cityId);
        check(h, engineer.keySet().equals(Set.of("cityId", "officeRole", "projects"))
                && engineer.get("officeRole").getAsString().equals("ENGINEER")
                && engineer.getAsJsonArray("projects").size() == 0, "engineer cannot read another author's draft");
        city.setMemberRole(official, Role.ADMIN);
        var admin = MayorOffice.view(server, official, cityId);
        check(h, admin.keySet().equals(Set.of("cityId", "officeRole", "projects", "treasury"))
                && admin.get("officeRole").getAsString().equals("ADMIN")
                && admin.getAsJsonArray("projects").size() == 1, "administrator sees drafts, projects and treasury only");
        check(h, MayorDesk.view(server, official, cityId) == null && "permission".equals(MayorDesk.execute(
                server, official, cityId, "DECLINE_APPLICATION", new JsonObject(), UUID.randomUUID())), "admin has no owner actions");
        city.setMemberRole(official, Role.TREASURER);
        var treasurer = MayorOffice.view(server, official, cityId);
        check(h, treasurer.keySet().equals(Set.of("cityId", "officeRole", "treasury"))
                && treasurer.get("officeRole").getAsString().equals("TREASURER")
                && treasurer.getAsJsonObject("treasury").get("balance").getAsLong() == EconomyManager.get(server.overworld()).treasury(cityId),
                "treasurer only sees the city treasury");
        for (var action : List.of(ProjectManager.Action.PUBLISH, ProjectManager.Action.APPLY)) {
            var command = new ProjectManager.Command(UUID.randomUUID(), project, manager.get(project).revision(), action,
                    null, 0, false, "", null);
            check(h, "ok".equals(manager.execute(action == ProjectManager.Action.APPLY ? member : mayor, command)), action.name());
        }
        city.setMemberRole(official, Role.ENGINEER);
        var open = MayorOffice.view(server, official, cityId).getAsJsonArray("projects").get(0).getAsJsonObject();
        check(h, !open.has("applicants") && !open.get("canAssign").getAsBoolean() && !open.get("canReturn").getAsBoolean(),
                "candidate identities and actions withheld even when an application exists");
        check(h, MayorDesk.view(server, owner, cityId).getAsJsonArray("projects").get(0).getAsJsonObject()
                .get("canAssign").getAsBoolean(), "owner capabilities remain unchanged");
        var args = new JsonObject();
        args.addProperty("project", project.toString());
        args.addProperty("target", worker.toString());
        args.addProperty("revision", manager.get(project).revision() - 1);
        check(h, "stale".equals(MayorDesk.execute(server, owner, city.getId(), "ASSIGN", args, UUID.randomUUID())), "old version");
        args.addProperty("revision", manager.get(project).revision());
        check(h, "ok".equals(MayorDesk.execute(server, owner, city.getId(), "ASSIGN", args, UUID.randomUUID())), "assign applicant");
        for (var action : List.of(ProjectManager.Action.STAGE, ProjectManager.Action.SUBMIT)) {
            var command = new ProjectManager.Command(UUID.randomUUID(), project, manager.get(project).revision(), action,
                    null, 0, true, "", null);
            check(h, "ok".equals(manager.execute(member, command)), action.name());
        }
        args.remove("target");
        city.setMemberRole(official, Role.ADMIN);
        check(h, !MayorOffice.view(server, official, cityId).getAsJsonArray("projects").get(0).getAsJsonObject()
                .get("canReturn").getAsBoolean(), "review is read only for administrators");
        city.setMemberRole(official, Role.BUILDER);
        check(h, MayorOffice.view(server, official, cityId) == null, "office disappears on demotion");
        city.removeMember(official);
        check(h, MayorOffice.view(server, official, cityId) == null, "former member denied");
        args.addProperty("revision", manager.get(project).revision());
        args.addProperty("note", "Check roof");
        check(h, "ok".equals(MayorDesk.execute(server, owner, city.getId(), "RETURN", args, UUID.randomUUID()))
                && manager.get(project).status() == Project.Status.REWORK, "returned for rework");
    }

    private static void council(GameTestHelper h, MinecraftServer server, CityManager cities, City city) {
        UUID peer = UUID.randomUUID();
        City other = cities.createCity("Mayor peer", peer, city.getPylonDimension(), new BlockPos(76400, 70, 76400));
        var directory = AllianceService.directory(cities);
        var book = AllianceSavedData.get(server).book;
        var ref = directory.get(other.getId());
        long now = System.currentTimeMillis();
        var create = new AllianceBook.Command(UUID.randomUUID(), AllianceBook.Action.CREATE, null, null, 0,
                "Council-" + UUID.randomUUID(), "", 42, 0);
        check(h, "created".equals(book.apply(create, peer, ref, directory, "Peer", now)), "create alliance");
        var alliance = book.city(other.getId());
        var offer = new AllianceBook.Command(UUID.randomUUID(), AllianceBook.Action.INVITE, alliance.id, city.getId(),
                alliance.revision, "", "", 0, 0);
        check(h, "proposed".equals(book.apply(offer, peer, ref, directory, "Peer", now)), "invite city");
        var args = new JsonObject();
        args.addProperty("alliance", alliance.id.toString());
        args.addProperty("revision", alliance.revision);
        check(h, "ok".equals(MayorDesk.execute(server, city.getOwner(), city.getId(), "ALLIANCE_ACCEPT", args, UUID.randomUUID())),
                "accept as owner");
        var rename = new AllianceBook.Command(UUID.randomUUID(), AllianceBook.Action.RENAME, alliance.id, null,
                alliance.revision, "League-" + UUID.randomUUID(), "", 0, 0);
        check(h, "proposed".equals(book.apply(rename, peer, ref, directory, "Peer", now)), "rename vote");
        args.addProperty("revision", alliance.revision);
        args.addProperty("vote", alliance.proposals.keySet().iterator().next().toString());
        check(h, "ok".equals(MayorDesk.execute(server, city.getOwner(), city.getId(), "YES", args, UUID.randomUUID()))
                && rename.text().equals(alliance.name), "council majority");
    }

    private static void check(GameTestHelper h, boolean condition, String reason) {
        h.assertTrue(condition, reason);
    }
}
