package com.example.examplemod.personnel;

import com.example.examplemod.economy.EconomyManager;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.List;
import java.util.UUID;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class MerchantGameTest {
    @GameTest(template = "auger_empty")
    public static void merchantExchange(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(1, 52, 1));
        var block = TradeCounter.MALL.get();
        var state = block.defaultBlockState();
        level.setBlockAndUpdate(pos, state);
        block.setPlacedBy(level, pos, state, null, ItemStack.EMPTY);
        var counter = TradeCounter.find(level, pos.above());
        helper.assertTrue(counter != null && counter.getBlockPos().equals(pos), "Upper part resolves the display");

        var npc = Personnel.NPC.get().create(level);
        var settings = new CompoundTag();
        settings.putString("profession", Merchant.JOB);
        var link = new CompoundTag();
        link.putUUID("counter", counter.identity());
        link.putLong("pos", pos.asLong());
        link.putString("dimension", level.dimension().location().toString());
        settings.put("trade_counter", link);
        npc.configure(settings);
        npc.moveTo(pos.getX() + 1.5, pos.getY(), pos.getZ() + .5, 0, 0);
        helper.assertTrue(level.addFreshEntity(npc), "Merchant spawns next to its display");

        var offer = new Merchant.Offer(new ItemStack(Items.IRON_INGOT), 3, 8);
        var deal = new CompoundTag();
        deal.put("slot0", offer.save(level.registryAccess()));
        counter.configure(npc.getUUID(), deal);

        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "TradeCheck"));
        player.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() - 1.5, 0, 0);
        var bank = EconomyManager.get(level);
        bank.adminSetWallet(player.getUUID(), 7);
        var hit = new BlockHitResult(Vec3.atLowerCornerOf(pos).add(.5, .53, 0), Direction.NORTH, pos, false);
        helper.assertTrue(TradeCounter.handleTradeClick(player, InteractionHand.MAIN_HAND, pos, hit), "The public display handles the click");
        helper.assertTrue(bank.wallet(player.getUUID()) == 7 && player.getInventory().isEmpty(), "Unaffordable trade leaves both sides unchanged");

        bank.adminSetWallet(player.getUUID(), 25);
        for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
            player.getInventory().setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
        }
        TradeCounter.handleTradeClick(player, InteractionHand.MAIN_HAND, pos, hit);
        helper.assertTrue(bank.wallet(player.getUUID()) == 25, "A full inventory prevents a debit");
        player.getInventory().clearContent();
        TradeCounter.handleTradeClick(player, InteractionHand.MAIN_HAND, pos, hit);
        helper.assertTrue(bank.wallet(player.getUUID()) == 17
                        && player.getInventory().countItem(Items.IRON_INGOT) == 3,
                "One click purchases exactly one batch");
        TradeCounter.handleTradeClick(player, InteractionHand.OFF_HAND, pos, hit);
        helper.assertTrue(bank.wallet(player.getUUID()) == 17 && player.getInventory().countItem(Items.IRON_INGOT) == 3,
                "A fallback offhand packet does not buy another batch");

        deal.putBoolean("buying", true);
        counter.configure(npc.getUUID(), deal);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COPPER_INGOT, 4));
        TradeCounter.handleTradeClick(player, InteractionHand.MAIN_HAND, pos, hit);
        helper.assertTrue(bank.wallet(player.getUUID()) == 17 && player.getMainHandItem().getCount() == 4,
                "A different item does not match the trade");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT, 4));
        TradeCounter.handleTradeClick(player, InteractionHand.MAIN_HAND, pos, hit);
        helper.assertTrue(bank.wallet(player.getUUID()) == 25 && player.getMainHandItem().getCount() == 1,
                "One click sells exactly one batch from the hand");

        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.IRON_INGOT, 3));
        TradeCounter.handleTradeClick(player, InteractionHand.MAIN_HAND, pos, hit);
        helper.assertTrue(bank.wallet(player.getUUID()) == 33 && player.getOffhandItem().isEmpty(),
                "A matching batch can be sold from the offhand");

        var shulker = new ItemStack(Items.SHULKER_BOX);
        helper.assertTrue(Merchant.allowed(shulker), "Empty containers are permitted");
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND))));
        helper.assertTrue(!Merchant.allowed(shulker), "Filled containers are rejected");

        npc.discard();
        helper.assertTrue(counter.merchant() == null && counter.offer(0) == null, "Destroying the merchant clears the display");
        level.removeBlock(pos.above(), false);
        helper.assertTrue(level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above()), "Breaking a part removes the whole display");
        helper.succeed();
    }
}

