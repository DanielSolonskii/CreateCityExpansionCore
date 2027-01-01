package com.example.examplemod.compat;

import com.example.examplemod.auth.PlayerNames;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** -I tools/map-foundation-gametest.init.gradle -PgraveLedgerMods=<server mods directory> */
@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class GraveLedgerNamesGameTest {
    @GameTest(template = "auger_empty", timeoutTicks = 200)
    public static void playerNames(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var profile = new GameProfile(UUID.randomUUID(), "cs1234567890abcd");
        var actor = new FakePlayer(level, profile);
        var messages = new ArrayList<String>();
        var admin = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Inspector")) {
            @Override protected int getPermissionLevel() { return 3; }
            @Override public void sendSystemMessage(Component text) { messages.add(text.getString()); }
        };
        var old = new BlockPos(2, 2, 2);
        var recent = old.east();
        admin.setPos(Vec3.atCenterOf(test.absolutePos(old.south())));
        Consumer<String> command = line -> server.getCommands().performPrefixedCommand(admin.createCommandSourceStack(), "co " + line);
        // The first row predates the saved nickname. The second must retain the name at the time of the event.
        test.setBlock(old, Blocks.DIAMOND_BLOCK);
        test.assertTrue(actor.gameMode.destroyBlock(test.absolutePos(old)), "First break failed");
        test.startSequence().thenIdle(2).thenExecute(() -> {
            PlayerNames.remember(server, profile.getId(), "Builder");
            checkGrave(test, profile);
            test.setBlock(recent, Blocks.GOLD_BLOCK);
            test.assertTrue(actor.gameMode.destroyBlock(test.absolutePos(recent)), "Second break failed");
            command.accept("i");
            CommonHooks.onLeftClickBlock(admin, test.absolutePos(old), Direction.UP,
                    ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
        }).thenWaitUntil(() -> test.assertTrue(messages.stream().anyMatch(m -> m.contains("Builder") && m.contains("diamond_block")),
                "Missing name in inspect " + messages)).thenExecute(() -> {
            command.accept("i");
            PlayerNames.remember(server, profile.getId(), "NewBuilder");
            messages.clear();
            command.accept("l u:newbuilder r:5");
        }).thenWaitUntil(() -> test.assertTrue(messages.stream().anyMatch(m -> m.contains("NewBuilder") && m.contains("diamond_block"))
                && messages.stream().anyMatch(m -> m.contains(" Builder ") && m.contains("gold_block"))
                && messages.stream().noneMatch(m -> m.contains(profile.getName())), "Wrong lookup " + messages))
                .thenExecute(() -> command.accept("rollback u:NewBuilder t:5m r:5"))
                .thenWaitUntil(() -> test.assertTrue(messages.stream().anyMatch(m -> m.contains("блоков 2")), "Wrong preview " + messages))
                .thenExecute(() -> {
                    PlayerNames.remember(server, UUID.randomUUID(), "newBUILDER");
                    command.accept("rollback u:NewBuilder t:5m r:5");
                    test.assertTrue(messages.getLast().contains("Укажите UUID"), "Ambiguous name allowed");
                }).thenSucceed();
    }

    private static void checkGrave(GameTestHelper test, GameProfile owner) {
        var level = test.getLevel();
        var registries = level.registryAccess();
        var pos = new BlockPos(2, 2, 4);
        test.setBlock(pos, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("yigd:grave")));
        var grave = level.getBlockEntity(test.absolutePos(pos));
        var data = new CompoundTag();
        data.putUUID("graveId", UUID.randomUUID());
        data.put("skull", ResolvableProfile.CODEC.encodeStart(NbtOps.INSTANCE, new ResolvableProfile(owner)).getOrThrow());
        data.putString("text", Component.Serializer.toJson(Component.literal(owner.getName()), registries));
        grave.loadWithComponents(data, registries);
        var update = grave.getUpdateTag(registries);
        test.assertTrue(Component.literal("Builder").equals(Component.Serializer.fromJson(update.getString("text"), registries)),
                "Wrong grave inscription " + update);
        test.assertTrue(data.get("skull").equals(update.get("skull")) && data.getUUID("graveId").equals(update.getUUID("graveId")),
                "Changed grave identity");
        data.putString("text", Component.Serializer.toJson(Component.literal("Custom inscription"), registries));
        grave.loadWithComponents(data, registries);
        test.assertTrue(data.getString("text").equals(grave.getUpdateTag(registries).getString("text")), "Changed custom inscription");
    }
}
