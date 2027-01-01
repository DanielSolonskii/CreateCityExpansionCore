package com.example.examplemod.recipe;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.kinetics.crafter.RecipeGridHandler;
import com.simibubi.create.content.logistics.funnel.FunnelItem;
import net.createmod.catnip.math.Pointing;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class FunnelCrafterGameTest {
    @GameTest(template = "auger_empty")
    public static void brassPipeAndChutePatterns(GameTestHelper test) {
        var level = test.getLevel();
        boolean connected = ModList.get().isLoaded("create_connected");
        var verticalPipe = ResourceLocation.parse("tfmg:crafting/materials/brass_pipe_vertical");
        test.assertTrue(level.getRecipeManager().byKey(verticalPipe).isPresent() == !connected,
                "Only remove the duplicate vertical pipe when Create Connected is installed");
        var sheet = BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:brass_sheet"));
        var ingot = BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:brass_ingot"));
        for (boolean vertical : new boolean[]{true, false}) {
            var grid = new RecipeGridHandler.GroupedItems(new ItemStack(ingot));
            new RecipeGridHandler.GroupedItems(new ItemStack(sheet)).mergeOnto(grid, vertical ? Pointing.UP : Pointing.LEFT);
            new RecipeGridHandler.GroupedItems(new ItemStack(sheet)).mergeOnto(grid, vertical ? Pointing.DOWN : Pointing.RIGHT);
            var output = RecipeGridHandler.tryToApplyRecipe(level, grid);
            var expected = ResourceLocation.parse(vertical && connected ? "create_connected:brass_chute" : "tfmg:brass_pipe");
            test.assertTrue(output != null && output.getCount() == 4 && output.is(BuiltInRegistries.ITEM.get(expected)),
                    "Expected four " + expected + " in mechanical crafter, got " + output);
        }
        test.succeed();
    }

    @GameTest(template = "auger_empty")
    public static void brassFunnelAsIngredient(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 3, 2));
        var crafter = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:mechanical_crafter"));
        var funnel = BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:brass_funnel"));
        level.setBlockAndUpdate(pos, crafter.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "FunnelTest"));
        var hand = InteractionHand.MAIN_HAND;
        player.setItemInHand(hand, new ItemStack(funnel, 2));

        var front = new BlockHitResult(pos.getCenter(), Direction.NORTH, pos, false);
        var side = new BlockHitResult(pos.getCenter(), Direction.EAST, pos, false);
        var denied = new PlayerInteractEvent.RightClickBlock(player, hand, pos, front);
        denied.setUseBlock(TriState.FALSE);
        FunnelItem.funnelItemAlwaysPlacesWhenUsed(denied);
        test.assertTrue(denied.getUseBlock() == TriState.FALSE, "A prior interaction denial must stand");
        var placement = new PlayerInteractEvent.RightClickBlock(player, hand, pos, side);
        FunnelItem.funnelItemAlwaysPlacesWhenUsed(placement);
        test.assertTrue(placement.getUseBlock() == TriState.FALSE, "Side clicks still place funnels");
        player.setShiftKeyDown(true);
        var sneaking = new PlayerInteractEvent.RightClickBlock(player, hand, pos, front);
        FunnelItem.funnelItemAlwaysPlacesWhenUsed(sneaking);
        test.assertTrue(sneaking.getUseBlock() == TriState.FALSE, "Sneaking still places funnels");
        player.setShiftKeyDown(false);

        player.gameMode.useItemOn(player, level, player.getItemInHand(hand), hand, front);
        var input = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        test.assertTrue(input != null && input.getStackInSlot(0).is(funnel)
                && input.getStackInSlot(0).getCount() == 1 && player.getItemInHand(hand).getCount() == 1
                && level.isEmptyBlock(pos.north()), "Front click inserts exactly one brass funnel as an ingredient");
        test.succeed();
    }

    @GameTest(template = "auger_empty")
    public static void optionalMouldRecipe(GameTestHelper test) {
        var level = test.getLevel();
        var id = ResourceLocation.parse("cbc_at:cutting/twin_autocannon_barrel_cast_mould");
        var recipe = level.getRecipeManager().byKey(id);
        test.assertTrue(recipe.isPresent() == ModList.get().isLoaded("cbc_at"), "Mould recipe follows CBC AT");
        recipe.ifPresent(holder -> {
            var result = holder.value().getResultItem(level.registryAccess());
            test.assertTrue(result.is(BuiltInRegistries.ITEM.get(ResourceLocation.parse("cbc_at:twin_autocannon_barrel_mould")))
                    && result.getCount() == 1, "Cutting logs produces one twin barrel mould");
        });
        test.succeed();
    }
}
