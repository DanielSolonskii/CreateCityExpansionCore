package dev.createserver.blockledger;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blockledger")
@PrefixGameTestTemplate(false)
public class LedgerGameTest {
    private static final BlockPos BROKEN = new BlockPos(2, 2, 2);
    private static final BlockPos REPLACED = new BlockPos(3, 2, 2);
    private static final BlockPos CONFLICT = new BlockPos(4, 2, 2);
    private static final BlockPos CHEST = new BlockPos(3, 2, 4);

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void inspectWithoutMutation(GameTestHelper test) {
        var level = test.getLevel();
        var messages = new ArrayList<String>();
        var inspector = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "TestInspector")) {
            @Override protected int getPermissionLevel() { return 2; }
            @Override public void sendSystemMessage(Component text) { messages.add(text.getString()); }
        };
        var actor = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "TestMiner"));
        var target = test.absolutePos(BROKEN);
        test.setBlock(BROKEN.below(), Blocks.STONE);
        test.setBlock(BROKEN, Blocks.DIAMOND_BLOCK);
        inspector.setPos(Vec3.atCenterOf(target.south()));
        test.assertTrue(actor.gameMode.destroyBlock(target), "TestMiner could not break block");
        var commands = level.getServer().getCommands();
        commands.performPrefixedCommand(inspector.createCommandSourceStack(), "co i");
        var start = ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
        var click = CommonHooks.onLeftClickBlock(inspector, target.below(), Direction.UP, start);
        test.assertTrue(click.isCanceled(), "Inspector allowed a break");
        inspector.tickCount += 5;
        inspector.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT));
        inspector.gameMode.useItemOn(inspector, level, inspector.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atBottomCenterOf(target), Direction.UP, target.below(), false));
        test.assertBlockPresent(Blocks.AIR, BROKEN);
        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue(messages.stream().anyMatch(line -> line.contains("TestMiner")
                        && line.contains("diamond_block")), "Missing history of adjacent block " + messages))
                .thenExecute(() -> {
                    commands.performPrefixedCommand(inspector.createCommandSourceStack(), "co inspect");
                    test.assertFalse(CommonHooks.onLeftClickBlock(inspector, target.below(), Direction.UP, start)
                            .isCanceled(), "Inspector did not switch off");
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void cancellationAndBlast(GameTestHelper test) {
        ServerLevel level = test.getLevel();
        long start = System.currentTimeMillis();
        FakePlayer visitor = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "TestVisitor"));
        BlockPos target = test.absolutePos(REPLACED);
        test.setBlock(REPLACED, Blocks.STONE);
        Consumer<BlockEvent.BreakEvent> deny = event -> {
            if (event.getPlayer() == visitor) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, BlockEvent.BreakEvent.class, deny);
        try {
            test.assertFalse(visitor.gameMode.destroyBlock(target), "Cancelled break succeeded");
            test.assertBlockPresent(Blocks.STONE, REPLACED);
        } finally {
            NeoForge.EVENT_BUS.unregister(deny);
        }

        // A later change in the same tick must never be attributed to the denied visitor.
        test.setBlock(REPLACED, Blocks.GLASS);
        Vec3 center = Vec3.atCenterOf(target);
        level.explode(null, center.x, center.y, center.z, 1.0F, Level.ExplosionInteraction.BLOCK);
        test.assertBlockPresent(Blocks.AIR, REPLACED);
        test.runAfterDelay(2, () -> {
            var query = new Query(level.dimension().location().toString(), target.getX(), target.getY(), target.getZ(),
                    0, start, "", null, "", 1);
            var history = BlockLedger.session(level.getServer()).store.lookup(query, 10);
            test.startSequence()
                    .thenWaitUntil(() -> test.assertTrue(history.isDone(), "Explosion query timed out"))
                    .thenExecute(() -> {
                        var entries = history.join();
                        test.assertTrue(entries.size() == 1, "Expected only an explosion, got " + entries);
                        var blast = entries.getFirst();
                        test.assertTrue(blast.action() == Action.EXPLOSION && blast.actor().equals("#explosion")
                                && blast.before().equals("minecraft:glass") && blast.after().equals("minecraft:air"),
                                "Incorrect explosion record " + blast);
                    })
                    .thenSucceed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void auditRollbackAndRestore(GameTestHelper test) {
        ServerLevel level = test.getLevel();
        long start = System.currentTimeMillis();
        FakePlayer builder = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "TestBuilder"));
        builder.setPos(Vec3.atCenterOf(test.absolutePos(REPLACED.south())));
        test.setBlock(BROKEN, Blocks.STONE);
        test.setBlock(REPLACED.below(), Blocks.STONE);
        test.setBlock(REPLACED, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        test.setBlock(CONFLICT, Blocks.ANDESITE);
        for (BlockPos pos : new BlockPos[]{BROKEN, CONFLICT, REPLACED}) {
            test.assertTrue(builder.gameMode.destroyBlock(test.absolutePos(pos)), "Break was refused");
            test.assertBlockPresent(Blocks.AIR, pos);
        }

        // The break and the replacement at this position happen in the same tick.
        BlockPos support = test.absolutePos(REPLACED.below());
        builder.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT));
        builder.gameMode.useItemOn(builder, level, builder.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atBottomCenterOf(support.above()), Direction.UP, support, false));
        test.assertBlockPresent(Blocks.DIRT, REPLACED);

        // FakePlayer.openMenu is a no-op, so attach a real chest menu before shift-clicking.
        test.setBlock(CHEST, Blocks.CHEST);
        ChestBlockEntity chest = test.getBlockEntity(CHEST);
        chest.setItem(0, new ItemStack(Items.APPLE, 3));
        ChestMenu menu = ChestMenu.threeRows(1, builder.getInventory(), chest);
        builder.containerMenu = menu;
        NeoForge.EVENT_BUS.post(new PlayerContainerEvent.Open(builder, menu));
        chest.setItem(1, new ItemStack(Items.CARROT)); // Simulate an unrelated hopper insert.
        menu.clicked(0, 0, ClickType.QUICK_MOVE, builder);
        chest.setItem(1, ItemStack.EMPTY);
        test.assertContainerEmpty(CHEST);
        builder.closeContainer();

        test.runAfterDelay(2, () -> verify(test, start));
    }

    private static void verify(GameTestHelper test, long start) {
        ServerLevel level = test.getLevel();
        var server = level.getServer();
        var session = BlockLedger.session(server);
        var center = test.absolutePos(REPLACED);
        var query = new Query(level.dimension().location().toString(), center.getX(), center.getY(), center.getZ(),
                4, start, "TestBuilder", null, "", 1);
        var history = session.store.lookup(query, 20);
        CommandSourceStack admin = server.createCommandSourceStack().withLevel(level)
                .withPosition(Vec3.atCenterOf(center)).withPermission(4);
        CommandSourceStack inspector = admin.withPermission(2);
        var dispatcher = server.getCommands().getDispatcher();
        test.assertTrue(dispatcher.parse("co rollback u:TestBuilder t:5m r:4", inspector).getReader().canRead(),
                "Inspector could preview a rollback");
        test.assertTrue(dispatcher.parse("co restore previous", inspector).getReader().canRead(),
                "Inspector could preview a restore");
        Consumer<String> command = line -> server.getCommands().performPrefixedCommand(admin, "co " + line);
        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue(history.isDone(), "History query timed out"))
                .thenExecute(() -> {
                    var entries = history.join();
                    test.assertTrue(entries.stream().filter(e -> e.action() == Action.BREAK).count() == 3,
                            "Missing or duplicate break event");
                    test.assertTrue(entries.stream().anyMatch(e -> e.action() == Action.PLACE
                            && e.before().equals("minecraft:air") && e.after().equals("minecraft:dirt")),
                            "Replacement was not captured");
                    test.assertTrue(entries.stream().anyMatch(e -> e.action() == Action.CONTAINER
                            && e.detail().contains("minecraft:apple")), "Chest transfer was not recorded");
                    test.assertTrue(entries.stream().noneMatch(e -> e.detail().contains("minecraft:carrot")),
                            "Hopper insert was attributed to player");
                    command.accept("rollback u:TestBuilder t:5m r:4");
                })
                .thenWaitUntil(() -> test.assertTrue(session.pendingToken(admin) != null, "No rollback preview"))
                .thenExecute(() -> {
                    test.assertBlockPresent(Blocks.AIR, BROKEN);
                    test.assertBlockPresent(Blocks.DIRT, REPLACED);
                    test.setBlock(CONFLICT, Blocks.GOLD_BLOCK);
                    String token = session.pendingToken(admin);
                    server.getCommands().performPrefixedCommand(inspector, "co apply " + token);
                    test.assertTrue(token.equals(session.pendingToken(admin)), "Inspector consumed the preview");
                    command.accept("apply invalid");
                    test.assertTrue(token.equals(session.pendingToken(admin)), "Invalid token consumed the preview");
                    command.accept("apply " + token);
                    verifyRestore(test, session, admin, command, token);
                });
    }

    private static void verifyRestore(GameTestHelper test, LedgerSession session, CommandSourceStack admin,
                                      Consumer<String> command, String batch) {
        test.startSequence()
                .thenWaitUntil(() -> {
                    test.assertBlockPresent(Blocks.STONE, BROKEN);
                    test.assertBlockPresent(Blocks.OAK_LOG, REPLACED);
                    test.assertBlockProperty(REPLACED, RotatedPillarBlock.AXIS, Direction.Axis.X);
                })
                .thenExecuteAfter(1, () -> {
                    test.assertBlockPresent(Blocks.GOLD_BLOCK, CONFLICT);
                    command.accept("restore " + batch);
                })
                .thenWaitUntil(() -> test.assertTrue(session.pendingToken(admin) != null, "No restore preview"))
                .thenExecute(() -> {
                    test.assertBlockPresent(Blocks.STONE, BROKEN);
                    String token = session.pendingToken(admin);
                    command.accept("apply " + batch);
                    test.assertTrue(token.equals(session.pendingToken(admin)), "Reused rollback token consumed restore");
                    command.accept("apply " + token);
                })
                .thenWaitUntil(() -> {
                    test.assertBlockPresent(Blocks.AIR, BROKEN);
                    test.assertBlockPresent(Blocks.DIRT, REPLACED);
                })
                .thenExecute(() -> {
                    test.assertBlockPresent(Blocks.GOLD_BLOCK, CONFLICT);
                    test.assertContainerEmpty(CHEST);
                })
                .thenSucceed();
    }
}
