package com.example.examplemod.community;

import com.example.examplemod.auth.CityApplicationRelay;
import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityInviteDirectory;
import com.example.examplemod.city.CityManager;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Voluntary city directory. Links to the website and the launcher never imply consent to join. */
@EventBusSubscriber(modid = "createcityexpansioncore")
public final class CityRecruitmentCommands {
    private static final String PREFIX = "gui.createcityexpansioncore.recruit.";
    private static final int PAGE_SIZE = 4;
    private CityRecruitmentCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("cities")
                .requires(s -> s.getEntity() instanceof ServerPlayer && !(s.getEntity() instanceof FakePlayer))
                .executes(c -> publicPage(c.getSource().getPlayerOrException(), 1))
                .then(Commands.literal("page").then(Commands.argument("page", IntegerArgumentType.integer(1))
                        .executes(c -> publicPage(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "page")))))
                .then(Commands.literal("show").then(Commands.argument("city", UuidArgument.uuid())
                        .executes(c -> show(c.getSource().getPlayerOrException(), UuidArgument.getUuid(c, "city")))))
                .then(Commands.literal("apply").then(Commands.argument("city", UuidArgument.uuid())
                        .executes(c -> apply(c.getSource().getPlayerOrException(), UuidArgument.getUuid(c, "city"), 0))
                        .then(Commands.literal("confirm").then(Commands.argument("expiry", LongArgumentType.longArg(1))
                                .executes(c -> apply(c.getSource().getPlayerOrException(), UuidArgument.getUuid(c, "city"),
                                        LongArgumentType.getLong(c, "expiry")))))))
                .then(Commands.literal("manage").executes(c -> manage(c.getSource().getPlayerOrException())))
                .then(Commands.literal("choose").then(Commands.argument("theme", StringArgumentType.word())
                        .executes(c -> choices(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "theme")))))
                .then(Commands.literal("set").then(Commands.argument("city", UuidArgument.uuid())
                        .then(Commands.argument("theme", StringArgumentType.word()).executes(c -> mutate(
                                c.getSource().getPlayerOrException(), UuidArgument.getUuid(c, "city"),
                                StringArgumentType.getString(c, "theme"))))))
                .then(Commands.literal("invite").then(Commands.argument("nickname", StringArgumentType.word())
                        .executes(c -> invite(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "nickname")))))
                .then(Commands.literal("outgoing").then(Commands.argument("page", IntegerArgumentType.integer(1))
                        .executes(c -> list(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "page")))))
                .then(Commands.literal("revoke").then(Commands.argument("token", UuidArgument.uuid())
                        .executes(c -> revoke(c.getSource().getPlayerOrException(), UuidArgument.getUuid(c, "token"))))));
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable(PREFIX + key, args);
    }

    private static MutableComponent action(String label, ClickEvent.Action type, String value) {
        return text(label).withStyle(s -> s.withColor(0x82D7C2).withUnderlined(true)
                .withClickEvent(new ClickEvent(type, value)));
    }

    private static MutableComponent button(String label, String command) {
        return action(label, ClickEvent.Action.RUN_COMMAND, "/cities" + command);
    }

    static String url(UUID city, boolean welcome) {
        return "https://recreated.ru/?city=" + city + (welcome ? "&card=welcome" : "") + "#cities";
    }

    public static void welcome(ServerPlayer player, City city) {
        if (player == null || !city.hasPrimaryMember(player.getUUID())) return;
        player.sendSystemMessage(text("welcome", Component.literal(city.getName()).withColor(0xFFCA78),
                action("postcard", ClickEvent.Action.OPEN_URL, url(city.getId(), true))));
    }

    private static City current(ServerPlayer player) {
        City city = CityManager.get(player.server.overworld()).getMemberCity(player.getUUID());
        return CityRecruitment.allowed(city, player.getUUID()) ? city : null;
    }

    private static int send(ServerPlayer player, String result) {
        player.sendSystemMessage(Component.translatable("gui.createcityexpansioncore.community.result." + result));
        return 0;
    }

    private static void menu(ServerPlayer player, int page, int total, String command) {
        var navigation = Component.empty();
        if (page > 1) navigation.append(button("previous", command + (page - 1))).append("   ");
        if (page * PAGE_SIZE < total) navigation.append(button("next", command + (page + 1))).append("   ");
        if (current(player) != null) navigation.append(button("manage", " manage"));
        if (!navigation.getSiblings().isEmpty()) player.sendSystemMessage(navigation);
    }

    private static int publicPage(ServerPlayer player, int page) {
        var manager = CityManager.get(player.server.overworld());
        var data = CityRecruitment.get(player.server);
        long now = System.currentTimeMillis();
        var cities = manager.getCities().stream().filter(city -> data.active(city, now) != null)
                .sorted(Comparator.comparing(City::getName, String.CASE_INSENSITIVE_ORDER).thenComparing(City::getId))
                .toList();
        page = Math.min(page, Math.max(1, Math.ceilDiv(cities.size(), PAGE_SIZE)));
        player.sendSystemMessage(text("title").withColor(0xFFCA78));
        if (cities.isEmpty()) player.sendSystemMessage(text("empty"));
        for (int i = (page - 1) * PAGE_SIZE; i < Math.min(cities.size(), page * PAGE_SIZE); i++) {
            City city = cities.get(i);
            var listing = data.active(city, now);
            player.sendSystemMessage(Component.literal(city.getName()).withColor(0xFFCA78).append(" · ")
                    .append(text(listing.specialty()).withColor(0xECE2D6)).append("  ")
                    .append(button("open", " show " + city.getId())));
        }
        menu(player, page, cities.size(), " page ");
        return 1;
    }

    private static int show(ServerPlayer player, UUID cityId) {
        var city = CityManager.get(player.server.overworld()).getCity(cityId);
        long now = System.currentTimeMillis();
        var listing = CityRecruitment.get(player.server).active(city, now);
        if (listing == null) {
            player.sendSystemMessage(text("ended").append("  ").append(button("all", "")));
            return 0;
        }
        player.sendSystemMessage(Component.literal(city.getName()).withColor(0xFFCA78).append(" · ")
                .append(text(listing.specialty())));
        long minutes = Math.ceilDiv(listing.expiresAt() - now, 60_000L);
        player.sendSystemMessage(text("details", city.getPrimaryMembers().size(), city.getLevel(),
                minutes / 1440, minutes / 60 % 24, minutes % 60));
        var membership = CityManager.get(player.server.overworld()).getMemberCity(player.getUUID());
        if (membership == null && CityApplicationRelay.available(player)) {
            player.sendSystemMessage(Component.empty().append(button("apply", " apply " + cityId)).append("  ")
                    .append(text("application.optional").withColor(0xECE2D6)));
        } else if (membership == null) player.sendSystemMessage(text("application.launcher"));
        player.sendSystemMessage(action("site", ClickEvent.Action.OPEN_URL, url(cityId, false)).append("   ")
                .append(action("copy", ClickEvent.Action.COPY_TO_CLIPBOARD, url(cityId, false))).append("   ")
                .append(button("all", "")));
        return 1;
    }

    private static int apply(ServerPlayer player, UUID cityId, long expiresAt) {
        if (expiresAt > 0) {
            String result = CityApplicationRelay.submit(player, cityId, expiresAt);
            player.sendSystemMessage(text("application." + result));
            return result.equals("sending") ? 1 : 0;
        }
        var manager = CityManager.get(player.server.overworld());
        City city = manager.getCity(cityId);
        var listing = CityRecruitment.get(player.server).active(city, System.currentTimeMillis());
        if (listing == null) return show(player, cityId);
        if (manager.getMemberCity(player.getUUID()) != null) {
            player.sendSystemMessage(text("application.membership"));
            return 0;
        }
        if (!CityApplicationRelay.available(player)) {
            player.sendSystemMessage(text("application.launcher"));
            return 0;
        }
        player.sendSystemMessage(text("application.confirm", city.getName(), text(listing.specialty())));
        player.sendSystemMessage(button("application.submit", " apply " + cityId + " confirm " + listing.expiresAt())
                .append("   ").append(button("back", " show " + cityId)));
        return 1;
    }

    private static int manage(ServerPlayer player) {
        var city = current(player);
        if (city == null) return send(player, "permission");
        var listing = CityRecruitment.get(player.server).active(city, System.currentTimeMillis());
        player.sendSystemMessage(Component.literal(city.getName()).withColor(0xFFCA78)
                .append(" · ").append(listing == null ? text("not_open") : text(listing.specialty())));
        if (listing != null) {
            player.sendSystemMessage(button("renew", " choose " + listing.specialty()).append("   ")
                    .append(button("closed", " choose closed")).append("   ")
                    .append(action("copy", ClickEvent.Action.COPY_TO_CLIPBOARD, url(city.getId(), false))));
        }
        player.sendSystemMessage(text("choose"));
        for (String id : CityRecruitment.SPECIALTIES) player.sendSystemMessage(button(id, " choose " + id));
        player.sendSystemMessage(action("invite", ClickEvent.Action.SUGGEST_COMMAND, "/cities invite ")
                .append("   ").append(button("outgoing", " outgoing 1")));
        return 1;
    }

    private static int choices(ServerPlayer player, String specialty) {
        var city = current(player);
        if (city == null) return send(player, "permission");
        if (!CityRecruitment.valid(specialty)) return send(player, "invalid");
        boolean close = specialty.equals("closed");
        player.sendSystemMessage(text(close ? "confirm_close" : "confirm", city.getName(), text(specialty)));
        player.sendSystemMessage(button(close ? "closed" : "publish", " set " + city.getId() + " " + specialty)
                .append("   ").append(button("back", " manage")));
        return 1;
    }

    private static int mutate(ServerPlayer player, UUID cityId, String specialty) {
        var city = current(player);
        if (city == null || !cityId.equals(city.getId())) return send(player, "permission");
        String result = CityRecruitment.get(player.server).change(city, player.getUUID(), specialty, System.currentTimeMillis());
        if (!result.equals("ok")) return send(player, result);
        player.sendSystemMessage(text(specialty.equals("closed") ? "removed" : "published", city.getName()));
        if (!specialty.equals("closed")) return show(player, cityId);
        return 1;
    }

    private static int invite(ServerPlayer player, String name) {
        var city = current(player);
        if (city == null) return send(player, "permission");
        if (!PlayerNames.usable(name)) return send(player, "unknown");
        var matches = CityInviteDirectory.knownProfiles(player.server, CityManager.get(player.server.overworld()), player)
                .stream().filter(p -> name.equalsIgnoreCase(p.name())).limit(2).toList();
        if (matches.size() != 1) return send(player, "unknown");
        var target = matches.getFirst();
        String result = CommunityService.invite(player.server, player.getUUID(), target.id(), city.getId());
        if (!result.equals("ok")) return send(player, result);
        player.sendSystemMessage(text("sent", target.name()).append("   ").append(button("outgoing", " outgoing 1")));
        return 1;
    }

    private static int list(ServerPlayer player, int page) {
        City city = current(player);
        if (city == null) return send(player, "permission");
        var invites = city.getInvites().stream().filter(i -> CityRecruitment.canRevoke(city, player.getUUID(), i)).toList();
        page = Math.min(page, Math.max(1, Math.ceilDiv(invites.size(), PAGE_SIZE)));
        player.sendSystemMessage(text(invites.isEmpty() ? "no_invites" : "outgoing").withColor(0xFFCA78));
        for (int i = (page - 1) * PAGE_SIZE; i < Math.min(invites.size(), page * PAGE_SIZE); i++) {
            var invite = invites.get(i);
            player.sendSystemMessage(Component.literal(PlayerNames.name(player.server, invite.getPlayerId()))
                    .append("   ").append(button("revoke", " revoke " + invite.token())));
        }
        menu(player, page, invites.size(), " outgoing ");
        return 1;
    }

    private static int revoke(ServerPlayer player, UUID token) {
        var city = current(player);
        if (city == null) return send(player, "permission");
        var invite = city.getInvites().stream().filter(i -> i.token().equals(token)).findFirst().orElse(null);
        if (invite == null) return send(player, "stale");
        String result = CommunityService.revoke(player.server, city, player.getUUID(), invite.getPlayerId(), token);
        if (!result.equals("ok")) return send(player, result);
        player.sendSystemMessage(text("revoked"));
        return 1;
    }
}
