package com.example.examplemod.command;

import com.example.examplemod.auth.LauncherBanRelay;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.UserBanListEntry;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Run in an isolated world with -I tools/map-foundation-gametest.init.gradle -PmoderationChecks. */
@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class ModerationGameTest {
    @GameTest(template = "auger_empty")
    public static void moderation(GameTestHelper test) throws Exception {
        var level = test.getLevel();
        var server = level.getServer();
        var players = server.getPlayerList();
        var bans = players.getBans();
        var profile = new GameProfile(UUID.randomUUID(), "TestPlayer");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var messages = new ArrayList<String>();
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation()) {
            @Override public void sendSystemMessage(Component text) { messages.add(text.getString()); }
        };
        var kicks = new ArrayList<String>();
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override public void disconnect(Component text) { kicks.add(text.getString()); }
        };
        var dispatcher = server.getCommands().getDispatcher();
        var admin = server.createCommandSourceStack().withEntity(player).withPermission(3);
        for (String command : List.of("warn", "tempban")) {
            var root = dispatcher.getRoot().getChild(command);
            test.assertTrue(root != null && root.canUse(admin) && !root.canUse(admin.withPermission(2)),
                    "Wrong permission for " + command);
        }

        dispatcher.execute("warn @s Флуд в чате", admin);
        dispatcher.execute("warn @s Повторный флуд", admin);
        test.assertTrue(messages.size() == 2 && messages.getFirst().contains("Флуд в чате")
                && messages.getLast().contains("№2") && kicks.isEmpty(), "Warning delivery and count");

        for (String bad : List.of("0s", "-5m", "20", "2x", "1h-2m", "1d30", "1.5h", "99999999999w", "2147483647s1s")) {
            try {
                dispatcher.execute("tempban @s " + bad, admin);
                test.fail("Accepted duration " + bad);
            } catch (CommandSyntaxException expected) {
                test.assertTrue(!bans.isBanned(profile) && kicks.isEmpty(), "Invalid duration changed state");
            }
        }

        test.assertTrue(dispatcher.execute("tempban @s 1h30m Спам в чате", admin) == 1, "Ban failed");
        bans.load();
        var entry = bans.get(profile);
        test.assertTrue(entry != null && entry.getExpires().getTime() - entry.getCreated().getTime() == 5_400_000L
                && entry.getReason().equals("Спам в чате"), "Ban didn't survive reload");
        test.assertTrue(LauncherBanRelay.timedBans(bans).equals(java.util.Map.of(profile.getId(), entry.getExpires().getTime())),
                "Launcher snapshot must match the persisted ban");
        var address = new InetSocketAddress("127.0.0.1", 12345);
        var denial = players.canPlayerLogin(address, new GameProfile(profile.getId(), "ChangedName"));
        test.assertTrue(denial != null && denial.getString().contains(entry.getReason())
                && kicks.equals(List.of(denial.getString())), "Kick and UUID-based login denial must agree");
        test.assertTrue(dispatcher.execute("pardon @s[type=player]", admin) == 1 && players.canPlayerLogin(address, profile) == null,
                "Early pardon failed");
        test.assertTrue(LauncherBanRelay.timedBans(bans).isEmpty(), "Pardon missing from launcher snapshot");

        test.assertTrue(dispatcher.execute("tempban @s 1w2d3H4m5s", admin) == 1, "Ban without reason failed");
        entry = bans.get(profile);
        test.assertTrue(entry.getExpires().getTime() - entry.getCreated().getTime() == 788_645_000L
                && !entry.getReason().isBlank(), "Wrong composite duration or missing default reason");

        var expired = new UserBanListEntry(profile, new Date(0), "Server", new Date(1000), "Expired");
        bans.add(expired);
        bans.load();
        test.assertTrue(players.canPlayerLogin(address, profile) == null && !bans.isBanned(profile),
                "First login after expiry failed");
        bans.add(expired);
        test.assertTrue(players.getBans().isEmpty(), "Expired ban remained in the ban list");
        bans.add(new UserBanListEntry(profile));
        test.assertTrue(LauncherBanRelay.timedBans(bans).isEmpty(), "Permanent ban got a countdown");
        test.assertTrue(dispatcher.execute("tempban @s 1w", admin) == 0 && bans.get(profile).getExpires() == null
                && players.canPlayerLogin(address, profile) != null, "Permanent ban was replaced");
        bans.remove(profile);
        test.succeed();
    }
}
