package com.example.examplemod.mine;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.devtools.BlueprintEditorWorld;
import com.example.examplemod.machine.MachinePanels;
import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import com.example.examplemod.multiblock.MineBlueprints;
import com.example.examplemod.multiblock.MineMultiblock;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllDataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import com.simibubi.create.content.equipment.armor.BacktankUtil;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;
import java.util.UUID;

@GameTestHolder(CreateCityExpansionCore.MODID)
@PrefixGameTestTemplate(false)
public final class PanelPaintGameTest {
    @GameTest(template = "auger_empty")
    public static void paintedMachineKeepsItsAssemblyAndBlockEntities(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(1, 2, 1));
        var plan = MineBlueprints.current().plan(Tier.I);
        var target = origin.offset(plan.anchor());
        var controller = plan.worldPosition(MineBlueprints.CONTROLLER, target, Direction.NORTH);
        BlueprintEditorWorld.place(level, plan, target, Direction.NORTH);
        var player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "PaintTest"), ClientInformation.createDefault());
        var tool = new ItemStack(CreateCityExpansionCore.PANEL_PAINTER.get());
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> tag.putString("PanelColor", "blue"));

        var paintedBlocks = new HashSet<>();
        for (var part : plan.parts()) {
            BlockPos pos = plan.worldPosition(part.position(), target, Direction.NORTH);
            var state = level.getBlockState(pos);
            if (!state.hasProperty(MachinePanels.COLOR) || !paintedBlocks.add(state.getBlock())) continue;
            var blockEntity = level.getBlockEntity(pos);
            int damage = tool.getDamageValue();
            player.setPos(Vec3.atCenterOf(pos.north()));
            var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
            var context = new UseOnContext(player, InteractionHand.MAIN_HAND, hit);
            helper.assertTrue(tool.getItem().onItemUseFirst(tool, context).consumesAction(), "Paint applied to " + state);
            helper.assertTrue(level.getBlockState(pos) == state.setValue(MachinePanels.COLOR, DyeColor.BLUE),
                    "Paint changes only the color property");
            helper.assertTrue(tool.getDamageValue() == damage + (state.getValue(MachinePanels.COLOR) == DyeColor.BLUE ? 0 : 1),
                    "An actual repaint costs one durability without a tank");
            if (paintedBlocks.size() == 1) {
                var tank = BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:copper_backtank")).getDefaultInstance();
                int fullAir = BacktankUtil.maxAir(tank);
                tank.set(AllDataComponents.BACKTANK_AIR, fullAir);
                player.setItemSlot(EquipmentSlot.CHEST, tank);
                int beforeTank = tool.getDamageValue();
                CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> tag.putString("PanelColor", "red"));
                tool.getItem().onItemUseFirst(tool, context);
                int remainingAir = BacktankUtil.getAir(tank);
                helper.assertTrue(level.getBlockState(pos).getValue(MachinePanels.COLOR) == DyeColor.RED
                        && remainingAir < fullAir && tool.getDamageValue() == beforeTank,
                        "A charged Create backtank supplies a repaint and preserves durability");
                tool.getItem().onItemUseFirst(tool, context);
                helper.assertTrue(BacktankUtil.getAir(tank) == remainingAir && tool.getDamageValue() == beforeTank,
                        "Reapplying the same color spends neither air nor durability");
                tank.set(AllDataComponents.BACKTANK_AIR, 0);
                CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> tag.putString("PanelColor", "blue"));
                tool.getItem().onItemUseFirst(tool, context);
                helper.assertTrue(level.getBlockState(pos).getValue(MachinePanels.COLOR) == DyeColor.BLUE
                        && tool.getDamageValue() == beforeTank + 1 && BacktankUtil.getAir(tank) == 0,
                        "An empty backtank falls back to tool durability");
                player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            }
            helper.assertTrue(level.getBlockEntity(pos) == blockEntity, "Existing block entity is retained");
        }
        helper.assertTrue(paintedBlocks.size() == 6, "All six equipment blocks accept paint");
        helper.assertTrue(tool.getCount() == 1 && tool.isDamageableItem(), "Painting retains the damageable tool");
        helper.assertTrue(MineMultiblock.validate(level, controller).assembled(), "Paint does not change mine assembly");
        helper.succeed();
    }
}
