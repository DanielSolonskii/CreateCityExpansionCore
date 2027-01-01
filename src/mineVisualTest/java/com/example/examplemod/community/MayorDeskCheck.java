package com.example.examplemod.community;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityMember.Role;
import com.google.gson.JsonObject;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

public final class MayorDeskCheck {
    private static int checks;
    private static void check(boolean passed, String message) {
        checks++;
        if (!passed) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        UUID mayor = UUID.randomUUID(), admin = UUID.randomUUID(), member = UUID.randomUUID();
        var city = new CityManager().createCity("Harbour", mayor, BlockPos.ZERO);
        city.addMember(admin, Role.ADMIN);
        city.addMember(member);
        check(MayorOffice.role(city, mayor) == null, "mayor uses the separate owner desk");
        check(MayorOffice.role(city, admin) == Role.ADMIN, "administrator office");
        check(MayorOffice.role(city, member) == null, "resident has no office");
        check(MayorOffice.role(city, UUID.randomUUID()) == null, "outsider has no office");
        check(MayorOffice.role(null, member) == null && MayorOffice.role(city, null) == null, "unknown office");
        UUID official = UUID.randomUUID();
        city.addMember(official, Role.TREASURER);
        check(MayorOffice.role(city, official) == Role.TREASURER, "treasurer office");
        city.setMemberRole(official, Role.ENGINEER);
        check(MayorOffice.role(city, official) == Role.ENGINEER, "engineer office");
        city.setMemberRole(official, Role.BUILDER);
        check(MayorOffice.role(city, official) == null, "builder has no office");
        city.getMember(official).setRole(Role.OPERATOR_MANAGER);
        check(MayorOffice.role(city, official) == null, "operator is never an office role");
        city.removeMember(official);
        check(MayorOffice.role(city, official) == null, "former resident has no office");
        check(MayorDesk.owns(city, mayor), "owner access");
        check(!MayorDesk.owns(city, admin) && !MayorDesk.owns(city, member), "mayor only");
        check(!MayorDesk.owns(city, null) && !MayorDesk.owns(null, mayor), "unknown principal or city");
        check("permission".equals(MayorDesk.setRole(city, admin, member, Role.RESIDENT, Role.BUILDER)), "admin is not mayor");
        check("permission".equals(MayorDesk.setRole(city, mayor, mayor, Role.OWNER, Role.ADMIN)), "self change");
        check("permission".equals(MayorDesk.setRole(city, mayor, member, Role.RESIDENT, Role.OPERATOR_MANAGER)), "virtual manager");
        check("permission".equals(MayorDesk.setRole(city, mayor, member, Role.RESIDENT, Role.OWNER)), "owner cannot be granted by role");
        check("ok".equals(MayorDesk.setRole(city, mayor, member, Role.RESIDENT, Role.ENGINEER)), "role granted");
        check("stale".equals(MayorDesk.setRole(city, mayor, member, Role.RESIDENT, Role.ADMIN)), "late role change");
        check(city.getMember(member).getRole() == Role.ENGINEER, "late command did not overwrite role");
        check(city.transferOwnership(mayor, admin) && !MayorDesk.owns(city, mayor) && MayorDesk.owns(city, admin),
                "ownership transfer invalidates access");
        check(MayorOffice.role(city, mayor) == Role.ADMIN && MayorOffice.role(city, admin) == null,
                "transferred ownership immediately changes available projections");
        check("permission".equals(MayorDesk.setRole(city, mayor, member, Role.ENGINEER, Role.ADMIN)), "former owner denied");

        var command = new JsonObject();
        command.addProperty("target", member.toString());
        check(MayorDesk.valid("INVITE", command), "invite by id");
        check(!MayorDesk.valid("KICK", command) && !MayorDesk.valid("TRANSFER", command), "pylon actions denied");
        command.addProperty("target", "1-1-1-1-1");
        check(!MayorDesk.valid("INVITE", command), "short id not accepted");
        command.addProperty("target", member.toString());
        command.addProperty("role", "ADMIN");
        command.addProperty("previousRole", "ENGINEER");
        check(MayorDesk.valid("ROLE", command), "explicit role expectation");
        command.addProperty("role", "OPERATOR_MANAGER");
        check(!MayorDesk.valid("ROLE", command), "operator bypass");
        command = new JsonObject();
        command.addProperty("project", UUID.randomUUID().toString());
        command.addProperty("note", "Check the last stage");
        check(!MayorDesk.valid("RETURN", command), "missing version");
        command.addProperty("revision", 2);
        check(MayorDesk.valid("RETURN", command), "valid request");
        command.addProperty("revision", 2.5);
        check(!MayorDesk.valid("RETURN", command), "fractional version");
        command.addProperty("revision", "2");
        check(!MayorDesk.valid("RETURN", command), "non-numeric version");
        command.addProperty("revision", -1);
        check(!MayorDesk.valid("RETURN", command), "negative version");
        command = new JsonObject();
        command.addProperty("text", "П".repeat(128));
        check(MayorDesk.valid("ANNOUNCE", command), "announcement length boundary");
        for (String invalid : new String[]{" ", "x".repeat(129), "§l", "a\nb", "a\u200bb"}) {
            command.addProperty("text", invalid);
            check(!MayorDesk.valid("ANNOUNCE", command), "invalid notice");
        }

        UUID request = UUID.randomUUID(), cityId = city.getId();
        var before = new MayorDeskReceipts();
        var calls = new AtomicInteger();
        var role = new JsonObject();
        role.addProperty("target", member.toString());
        role.addProperty("role", "ENGINEER");
        role.addProperty("previousRole", "RESIDENT");
        var result = before.once(request, mayor, cityId, "ROLE", role, () -> { calls.incrementAndGet(); return "ok"; });
        check("ok".equals(result), "committed command");
        var after = MayorDeskReceipts.load(before.save(new CompoundTag(), null), null);
        var retry = new JsonObject();
        retry.addProperty("role", "ENGINEER");
        retry.addProperty("previousRole", "RESIDENT");
        retry.addProperty("target", member.toString());
        result = after.once(request, mayor, cityId, "ROLE", retry, () -> { calls.incrementAndGet(); return "late"; });
        check("ok".equals(result) && calls.get() == 1, "same request after restart with changed field order");
        check("stale".equals(after.once(request, admin, cityId, "ROLE", retry, () -> "ok")), "actor mismatch");
        check("stale".equals(after.once(request, mayor, UUID.randomUUID(), "ROLE", retry, () -> "ok")), "city mismatch");
        retry.addProperty("role", "ADMIN");
        check("stale".equals(after.once(request, mayor, cityId, "ROLE", retry, () -> "ok")), "argument mismatch");

        var registry = new CityManager();
        var town = registry.createCity("North", mayor, BlockPos.ZERO);
        town.addMember(admin, Role.ADMIN);
        UUID builder = UUID.randomUUID(), newResident = UUID.randomUUID();
        town.addMember(builder, Role.BUILDER);
        var recruitment = new CityRecruitment();
        long start = 1_800_000_000_000L;
        check(CityRecruitment.allowed(town, mayor) && CityRecruitment.allowed(town, admin)
                && CityRecruitment.allowed(town, builder), "three recruitment roles");
        check(!CityRecruitment.allowed(null, mayor) && !CityRecruitment.allowed(town, null)
                && !CityRecruitment.allowed(town, newResident), "no access by default");
        check(!town.isAdmin(builder) && !CityAuthority.assign(town, builder, admin, Role.RESIDENT)
                && !CityAuthority.finance(town, builder) && !CityAuthority.review(town, builder),
                "recruitment grants no extra trust");
        check(recruitment.active(town, start) == null, "opt-in only");
        check("permission".equals(recruitment.change(town, newResident, "build", start)), "outsider refused");
        check("invalid".equals(recruitment.change(town, admin, "other", start)), "reject invalid activity");
        var recruit = new JsonObject();
        for (String theme : new String[]{"build", "rail", "industry", "community", "closed"}) {
            recruit.addProperty("specialty", theme);
            check(MayorDesk.valid("RECRUIT", recruit), "allowed activity " + theme);
        }
        recruit.addProperty("specialty", "invalid");
        check(!MayorDesk.valid("RECRUIT", recruit), "invalid activity");
        recruit.addProperty("specialty", "rail");
        recruit.addProperty("role", "OWNER");
        check(!MayorDesk.valid("RECRUIT", recruit), "unexpected fields refused");
        recruit.remove("role");
        var token = UUID.randomUUID();
        check("ok".equals(after.once(token, builder, town.getId(), "RECRUIT", recruit, () ->
                recruitment.change(town, builder, "rail", start))), "verified publication");
        check("ok".equals(after.once(token, builder, town.getId(), "RECRUIT", recruit, () ->
                recruitment.change(town, builder, "rail", start + 5000))), "idempotent retry");
        var restored = CityRecruitment.load(recruitment.save(new CompoundTag(), null), null);
        long expiry = start + 7 * 24 * 60 * 60 * 1000L;
        check(restored.active(town, expiry - 1).equals(new CityRecruitment.Listing("rail", expiry, builder)),
                "seven-day listing survives restart without retry extension");
        check(restored.active(town, expiry) == null, "removed exactly at expiry");
        check("ok".equals(recruitment.change(town, admin, "industry", start + 200))
                && recruitment.active(town, start + 300).actor().equals(admin), "replace and renew");
        check("ok".equals(recruitment.change(town, mayor, "closed", start + 400))
                && recruitment.active(town, start + 401) == null, "explicit close");
        town.addInvite(newResident, builder);
        var personal = town.getInvite(newResident);
        check(CityRecruitment.canRevoke(town, builder, personal) && CityRecruitment.canRevoke(town, mayor, personal),
                "builder may revoke their own invitation");
        town.addMember(official, Role.BUILDER);
        check(!CityRecruitment.canRevoke(town, official, personal), "builder cannot revoke another invitation");
        town.acceptInvite(newResident);
        check(town.getMember(newResident).getRole() == Role.RESIDENT, "membership never grants recruiting rights");
        recruitment.change(town, builder, "community", start);
        for (Role denied : new Role[]{Role.RESIDENT, Role.TREASURER, Role.ENGINEER, Role.OPERATOR_MANAGER, Role.OWNER}) {
            town.getMember(builder).setRole(denied);
            check(!CityRecruitment.allowed(town, builder), "not a recruiter " + denied);
            check(!CityRecruitment.canRevoke(town, builder, personal), "role loss stops revocation " + denied);
        }
        recruitment.prune(registry, start + 1);
        town.getMember(builder).setRole(Role.BUILDER);
        check(recruitment.active(town, start + 2) == null, "stale listing cannot reappear");
        recruitment.change(town, builder, "build", start);
        town.removeMember(builder);
        check(recruitment.active(town, start + 3) == null, "leaving invalidates public listing immediately");
        check(CityRecruitmentCommands.url(cityId, false).equals("https://recreated.ru/?city=" + cityId + "#cities"),
                "public invitation link");
        check(CityRecruitmentCommands.url(cityId, true).equals("https://recreated.ru/?city=" + cityId + "&card=welcome#cities"),
                "welcome postcard link");
        System.out.println("MayorDeskCheck passed " + checks + " assertions");
    }
}
