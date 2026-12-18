package dev.createserver.blockledger;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blockledger")
@PrefixGameTestTemplate(false)
public class LedgerBucketGameTest {
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void bucketPlacementAndPickup(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos pos = new BlockPos(2, 2, 3);
        BlockPos source = test.absolutePos(pos);
        test.setBlock(pos.below(), Blocks.STONE);
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "TestBucket"));
        player.setPos(Vec3.atBottomCenterOf(source.above()));
        player.setXRot(90);
        var hand = InteractionHand.MAIN_HAND;
        long start = System.currentTimeMillis();
        for (var bucket : new net.minecraft.world.item.Item[]{Items.WATER_BUCKET, Items.LAVA_BUCKET}) {
            player.setItemInHand(hand, new ItemStack(bucket));
            bucket.use(level, player, hand);
            test.assertBlockPresent(bucket == Items.WATER_BUCKET ? Blocks.WATER : Blocks.LAVA, pos);
            player.setItemInHand(hand, new ItemStack(Items.BUCKET));
            Items.BUCKET.use(level, player, hand);
            test.assertBlockPresent(Blocks.AIR, pos);
            Items.BUCKET.use(level, player, hand); // Nothing to collect. Must not add a row.
        }
        var query = new Query(level.dimension().location().toString(), source.getX(), source.getY(), source.getZ(),
                0, start, player.getStringUUID(), null, "", 1);
        var lookup = BlockLedger.session(level.getServer()).store.lookup(query, 10);
        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue(lookup.isDone(), "Bucket query timed out"))
                .thenExecute(() -> {
                    var entries = lookup.join();
                    test.assertTrue(entries.size() == 4, "Expected four successful bucket actions");
                    for (String id : new String[]{"minecraft:water", "minecraft:lava"}) {
                        test.assertTrue(entries.stream().anyMatch(e -> e.action() == Action.PLACE
                                && Entry.blockId(e.after()).equals(id)), "Missing placement of " + id);
                        test.assertTrue(entries.stream().anyMatch(e -> e.action() == Action.BREAK
                                && Entry.blockId(e.before()).equals(id)), "Missing pickup of " + id);
                    }
                })
                .thenSucceed();
    }
}
