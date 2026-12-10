package com.example.examplemod.crystal;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.devtools.BlueprintEditorWorld;
import com.example.examplemod.electrical.MinePowerPortDevice;
import com.example.examplemod.mine.MineGatewayBlockEntity;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import java.util.UUID;

@net.neoforged.neoforge.gametest.GameTestHolder(Crystallizer.ID)
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class CrystalGameTest {
    @GameTest(template="auger_empty")
    public static void growAmethyst(GameTestHelper h) throws Exception {
        for (var mineral : CrystalMineral.ALL) exercise(h,mineral);
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void harvestCrystals(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(1,4,1));
        var random = net.minecraft.util.RandomSource.create(1475);
        var silk = new ItemStack(Items.DIAMOND_PICKAXE);
        silk.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH),1);
        var fortune = new ItemStack(Items.DIAMOND_PICKAXE);
        fortune.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.FORTUNE),3);
        for (var mineral : CrystalMineral.ALL.subList(1,4)) {
            var block = net.minecraft.world.level.block.Block.byItem(mineral.product());
            level.setBlockAndUpdate(pos,block.defaultBlockState());
            for (var side : Direction.values()) level.setBlockAndUpdate(pos.relative(side),
                    (side == Direction.UP ? Blocks.WATER : Blocks.AIR).defaultBlockState());
            for (int i = 0; i < 3000; i++) level.getBlockState(pos).randomTick(level,pos,random);
            h.assertTrue(net.minecraft.world.level.block.Block.getDrops(level.getBlockState(pos),level,pos,null,null,silk).isEmpty(),"Base silk");
            for (var side : Direction.values()) {
                var target = pos.relative(side);
                var state = level.getBlockState(target);
                h.assertTrue(state.getBlock() instanceof net.minecraft.world.level.block.AmethystClusterBlock
                        && state.getValue(net.minecraft.world.level.block.AmethystClusterBlock.FACING)==side,"Growth "+side+" "+state);
                h.assertTrue(state.getFluidState().isEmpty() == (side!=Direction.UP),"Waterlogging");
                var drops = net.minecraft.world.level.block.Block.getDrops(state,level,target,null,null,ItemStack.EMPTY);
                int index = mineral.ordinal()-1;
                h.assertTrue(drops.size()==1 && drops.getFirst().is(new net.minecraft.world.item.Item[]{Items.LAPIS_LAZULI,Items.REDSTONE,Items.QUARTZ}[index])
                        && drops.getFirst().getCount()==new int[]{3,4,2}[index],"Harvest "+drops);
                if (side == Direction.UP) {
                    boolean bonus = false;
                    for (int attempt = 0; attempt < 64 && !bonus; attempt++) {
                        var lucky = net.minecraft.world.level.block.Block.getDrops(state,level,target,null,null,fortune);
                        bonus = lucky.getFirst().getCount() > drops.getFirst().getCount();
                    }
                    h.assertTrue(bonus,"Fortune "+mineral);
                }
                var intact = net.minecraft.world.level.block.Block.getDrops(state,level,target,null,null,silk);
                h.assertTrue(intact.size()==1 && intact.getFirst().is(state.getBlock().asItem()),"Silk "+intact);
                level.setBlockAndUpdate(target,Blocks.AIR.defaultBlockState());
            }
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        }
        h.succeed();
    }

    private static void exercise(GameTestHelper h, CrystalMineral mineral) throws Exception {
        var tier = Tier.values()[mineral.ordinal()];
        var recipe = CrystalRecipe.recipes.get(mineral);
        var level = h.getLevel();
        var layout = CrystalPlan.current(tier);
        var plan = layout.plan;
        var origin = new BlockPos(1725 + mineral.ordinal()*48,130,1725);
        var facing = Direction.EAST;
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level,new GameProfile(owner,"CrystalTest"));
        var manager = CityManager.get(level);
        var city = manager.createCity("Crystal test",owner,origin);
        int oldLimit = Crystallizer.Limit.get(level).seconds;
        try {
            for (String name : new String[]{"crystallizer_controller","crystal_matrix","crystal_holder"})
                h.assertTrue(level.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath(Crystallizer.ID,name)).isPresent(),"Missing recipe "+name);
            for (var part : plan.parts()) level.getChunkAt(plan.worldPosition(part.position(),origin,facing));
            BlueprintEditorWorld.place(level,plan,origin,facing);
            var machine = (CrystalMachine)level.getBlockEntity(origin);
            machine.bind(player);
            machine.work(level);
            h.assertTrue(machine.telemetry().state().equals("RESEARCH_REQUIRED"),"Locked " + machine.telemetry());
            for (int i=0;i<tier.level();i++) manager.unlockBlueprintTier(city.getId(),Structure.CRYSTALLIZER,Tier.values()[i]);
            if (tier != Tier.I) machine.control(player,3);
            h.assertTrue(machine.telemetry().tier()==tier.level(),"Structure tier "+machine.telemetry());
            Crystallizer.Limit.get(level).seconds = 2;
            var in = (MineGatewayBlockEntity)level.getBlockEntity(plan.worldPosition(BlockPos.ZERO.west(),origin,facing));
            var out = (MineGatewayBlockEntity)level.getBlockEntity(plan.worldPosition(layout.output,origin,facing));
            h.assertTrue(!in.itemHandler().isItemValid(0,new ItemStack(Items.DIRT)),"Filter");
            recipe.materials().forEach((item,n) ->
                    h.assertTrue(ItemHandlerHelper.insertItemStacked(in.itemHandler(),new ItemStack(item,n),false).isEmpty(),"Input "+item));
            machine.control(player,1);
            machine.work(level);
            h.assertTrue(machine.telemetry().state().equals("NO_POWER"),"Power gate "+machine.telemetry());
            var device = DevicesSavedData.load(level).getDevice(plan.worldPosition(layout.port,origin,facing),MinePowerPortDevice.class);
            for (var name : new String[]{"voltage","current"}) {
                var field = MinePowerPortDevice.class.getDeclaredField(name);
                field.setAccessible(true);
                field.setDouble(device,name.equals("voltage") ? 550 : recipe.amps());
            }
            machine.work(level);
            h.assertTrue(machine.telemetry().state().equals("NO_WATER"),"Water gate "+machine.telemetry());
            int portion = recipe.water()/layout.tanks.size();
            for (var tank : layout.tanks) {
                var fluid = level.getCapability(Capabilities.FluidHandler.BLOCK,plan.worldPosition(tank,origin,facing),Direction.DOWN);
                h.assertTrue(fluid != null && fluid.fill(new FluidStack(Fluids.WATER,portion),IFluidHandler.FluidAction.EXECUTE)==portion,"Fill tanks");
            }
            for (int i=0;i<20;i++) machine.work(level);
            var save = machine.saveWithoutMetadata(level.registryAccess());
            h.assertTrue(save.getInt("Elapsed")==20,"Half cycle "+machine.telemetry());
            machine.control(player,4);
            machine.control(player,1);
            machine.work(level);
            h.assertTrue(machine.telemetry().product().equals(mineral.id()),"Locked mineral");
            h.assertTrue(machine.telemetry().state().equals("PAUSED"),"Paused");
            machine.loadWithComponents(save,level.registryAccess());
            if (tier != Tier.I) {
                var added = plan.parts().stream().filter(part -> part.addedIn()==tier && part.state().is(Blocks.CUT_COPPER)).findFirst().orElseThrow();
                var pos = plan.worldPosition(added.position(),origin,facing);
                level.setBlock(pos,Blocks.AIR.defaultBlockState(),18);
                machine.work(level);
                h.assertTrue(machine.telemetry().state().equals("TIER_REQUIRED"),"Damaged upgrade "+machine.telemetry());
                h.assertTrue(machine.saveWithoutMetadata(level.registryAccess()).getInt("Elapsed")==20,"Damage pauses progress");
                level.setBlock(pos,added.state(),18);
                machine.control(player,0);
            }
            for (int i=0;i<20;i++) machine.work(level);
            h.assertTrue(out.itemHandler().extractItem(0,64,false).is(mineral.product()),"Output "+machine.telemetry());
            h.assertTrue(out.output().itemCount()==0 && machine.input.getStackInSlot(0).isEmpty(),"Single output");
            machine.work(level);
            h.assertTrue(machine.telemetry().state().equals("PAUSED"),"Single cycle stops");
            if (tier != Tier.I) {
                machine.control(player,4);
                machine.work(level);
                h.assertTrue(machine.telemetry().product().equals(CrystalMineral.AMETHYST.id()),"Inherited recipe");
            }
            var capture=BlueprintEditorWorld.capture(level,origin.offset(-15,-1,-10),origin.offset(0,19,10));
            h.assertTrue(capture.structure()==Structure.CRYSTALLIZER,"Editor");
            new CrystalPlan(capture.blocks());
        } finally {
            Crystallizer.Limit.get(level).seconds=oldLimit;
            for (var part : plan.parts()) level.setBlock(plan.worldPosition(part.position(),origin,facing),Blocks.AIR.defaultBlockState(),18);
            manager.removeCityByOwner(owner);
        }

    }
}
