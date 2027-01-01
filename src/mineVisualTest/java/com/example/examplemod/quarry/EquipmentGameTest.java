package com.example.examplemod.quarry;

import com.example.examplemod.belt.ShelfConnector;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.event.JetpackThrust;
import com.example.examplemod.event.StoredExperience;
import com.example.examplemod.event.WardenBackpackHealth;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.cannon_control.ControlPitchContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;
import rbasamoyai.createbigcannons.cannons.big_cannons.IBigCannonBlockEntity;

import java.util.UUID;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class EquipmentGameTest {
    private static ServerPlayer player(ServerLevel level) {
        var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "Equipment"), false);
        var player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
        };
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return player;
    }

    @GameTest(template="auger_empty")
    public static void quarryPulley(GameTestHelper h) {
        var level = h.getLevel();
        var player = player(level);
        var layout = QuarryPlan.current();
        int y = 30;
        for (var facing : Direction.Plane.HORIZONTAL) {
            var origin = h.absolutePos(new BlockPos(2, y, 2));
            y += 14;
            var controller = Quarry.CONTROLLER.get().defaultBlockState().setValue(QuarryController.FACING, facing);
            level.setBlockAndUpdate(origin, controller);
            var bottom = layout.plan.worldPosition(layout.lift, origin, facing);
            var connector = new ItemStack(BuiltInRegistries.ITEM.get(ShelfConnector.ID));
            player.setItemInHand(InteractionHand.MAIN_HAND, connector);
            var shaft = QuarryPlan.createBlock("shaft").asItem();
            player.getInventory().add(new ItemStack(shaft, 2));
            var hit = new BlockHitResult(origin.getCenter(), facing, origin, false);
            level.setBlockAndUpdate(bottom.above(), Blocks.STONE.defaultBlockState());
            controller.useItemOn(connector, level, player, InteractionHand.MAIN_HAND, hit);
            h.assertTrue(player.getInventory().countItem(shaft) == 2 && !connector.isEmpty()
                    && level.getBlockState(bottom.above()).is(Blocks.STONE), "Blocked shaft consumed materials");
            level.removeBlock(bottom.above(), false);
            controller.useItemOn(connector, level, player, InteractionHand.MAIN_HAND, hit);
            h.assertTrue(connector.isEmpty() && player.getInventory().countItem(shaft) == 0, "Lift cost " + facing);
            for (int i = 0; i < layout.liftLength; i++)
                h.assertTrue(QuarryBelt.matches(level, bottom.above(i), layout, layout.lift.above(i), facing), "Lift " + facing + " " + i);
        }
        h.succeed();
    }

    private static BlockState cannon(String path) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("createbigcannons:" + path)).orElseThrow().defaultBlockState();
    }

    @GameTest(template="auger_empty")
    public static void nethersteelDrops(GameTestHelper h) {
        var level = h.getLevel();
        var player = player(level);
        var pos = h.absolutePos(new BlockPos(2, 12, 2));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
        for (String id : new String[]{"nethersteel_cannon_barrel","built_up_nethersteel_cannon_barrel",
                "nethersteel_cannon_chamber","built_up_nethersteel_cannon_chamber",
                "thick_nethersteel_cannon_chamber","nethersteel_screw_breech"}) {
            var state = cannon(id);
            level.setBlockAndUpdate(pos, state);
            h.assertTrue(player.gameMode.destroyBlock(pos), "Break " + id);
            var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1));
            h.assertTrue(drops.size() == 1 && drops.getFirst().getItem().is(state.getBlock().asItem())
                    && drops.getFirst().getItem().getCount() == 1, id + " dropped " + drops);
            drops.forEach(ItemEntity::discard);
        }
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void steelAutocannonSilencerDrops(GameTestHelper h) {
        if (!ModList.get().isLoaded("cbc_at")) {
            h.succeed();
            return;
        }
        var level = h.getLevel();
        var player = player(level);
        var pos = h.absolutePos(new BlockPos(2, 12, 2));
        var id = ResourceLocation.parse("cbc_at:steel_autocannon_silencer");
        var block = BuiltInRegistries.BLOCK.getOptional(id).orElseThrow();
        for (var tool : new net.minecraft.world.item.Item[]{Items.IRON_PICKAXE, Items.NETHERITE_PICKAXE,
                Items.STONE_PICKAXE, Items.IRON_AXE}) {
            level.setBlockAndUpdate(pos, block.defaultBlockState());
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(tool));
            h.assertTrue(player.gameMode.destroyBlock(pos), "Cannot break " + id + " with " + tool);
            var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1));
            boolean correct = tool == Items.IRON_PICKAXE || tool == Items.NETHERITE_PICKAXE;
            h.assertTrue(correct ? drops.size() == 1 && drops.getFirst().getItem().is(block.asItem())
                    && drops.getFirst().getItem().getCount() == 1 : drops.isEmpty(), id + " with " + tool + " dropped " + drops);
            drops.forEach(ItemEntity::discard);
        }
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void brokenMount(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = new BlockPos(734008, 96, 734008);
        var mount = pos.below(2);
        level.setBlockAndUpdate(mount, cannon("cannon_mount"));
        var barrel = cannon("nethersteel_cannon_barrel").setValue(BlockStateProperties.FACING, Direction.EAST);
        var breech = cannon("nethersteel_screw_breech").setValue(BlockStateProperties.FACING, Direction.WEST);
        level.setBlockAndUpdate(pos, barrel);
        level.setBlockAndUpdate(pos.west(), breech);
        ((IBigCannonBlockEntity) level.getBlockEntity(pos)).cannonBehavior().setConnectedFace(Direction.WEST, true);
        ((IBigCannonBlockEntity) level.getBlockEntity(pos.west())).cannonBehavior().setConnectedFace(Direction.EAST, true);
        var body = new MountedBigCannonContraption();
        h.assertTrue(body.assemble(level, pos), "Assemble");
        body.removeBlocksFromWorld(level, BlockPos.ZERO);
        var entity = PitchOrientedContraptionEntity.create(level, body, body.initialOrientation(),
                (ControlPitchContraption.Block) level.getBlockEntity(mount));
        entity.setPos(Vec3.atBottomCenterOf(pos));
        level.addFreshEntity(entity);
        CityManager.get(level.getServer().overworld()).createCity("Mount", UUID.randomUUID(), pos.east());
        entity.yaw += 90;
        level.removeBlock(mount, false);
        level.setBlockAndUpdate(pos.west(), Blocks.STONE.defaultBlockState());
        entity.disassemble();
        h.assertTrue(entity.isAlive() && level.getBlockState(pos.west()).is(Blocks.STONE), "Overwrote obstruction");
        level.removeBlock(pos.west(), false);
        entity.disassemble();
        h.assertTrue(!entity.isAlive() && level.getBlockState(pos).is(barrel.getBlock())
                && level.getBlockState(pos.west()).is(breech.getBlock()), "Cannon stuck or rotated");
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void backpackAndExperience(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = player(level);
        if (!ModList.get().isLoaded("travelersbackpack") || !ModList.get().isLoaded("curios")
                || !ModList.get().isLoaded("create_enchantment_industry")) {
            h.succeed();
            return;
        }
        var curios = Class.forName("top.theillusivec4.curios.api.CuriosApi");
        var equipment = ((java.util.Optional<?>) curios.getMethod("getCuriosInventory", LivingEntity.class)
                .invoke(null, player)).orElseThrow();
        var equip = Class.forName("top.theillusivec4.curios.api.type.capability.ICuriosItemHandler")
                .getMethod("setEquippedCurio", String.class, int.class, ItemStack.class);
        var warden = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("travelersbackpack:warden")).orElseThrow();
        var lapis = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("travelersbackpack:lapis")).orElseThrow();
        equip.invoke(equipment, "back", 0, new ItemStack(warden));
        var health = player.getAttribute(Attributes.MAX_HEALTH);
        var id = ResourceLocation.parse("travelersbackpack:warden_backpack_max_health");
        float base = player.getMaxHealth();
        health.addPermanentModifier(new AttributeModifier(id, 4, AttributeModifier.Operation.ADD_VALUE));
        player.setHealth(base + 4);
        WardenBackpackHealth.afterEquipment(new PlayerTickEvent.Post(player));
        h.assertTrue(health.hasModifier(id), "Equipped warden lost hearts");
        equip.invoke(equipment, "back", 0, new ItemStack(lapis));
        WardenBackpackHealth.afterEquipment(new PlayerTickEvent.Post(player));
        h.assertTrue(!health.hasModifier(id) && player.getMaxHealth() == base && player.getHealth() == base, "Orphan hearts");
        var pos = h.absolutePos(new BlockPos(2, 22, 2));
        var xp = BuiltInRegistries.FLUID.getOptional(ResourceLocation.parse("create_enchantment_industry:experience")).orElseThrow();
        var tankPos = pos.below();
        level.setBlockAndUpdate(tankPos, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:fluid_tank")).defaultBlockState());
        var tank = level.getCapability(Capabilities.FluidHandler.BLOCK, tankPos, Direction.UP);
        h.assertTrue(tank != null && tank.fill(new FluidStack(xp, 47), FluidAction.EXECUTE) == 47, "Fill XP tank");
        xp.getFluidType().onVaporize(null, level, pos, tank.drain(47, FluidAction.EXECUTE));
        var orbs = level.getEntitiesOfClass(ExperienceOrb.class, new AABB(pos));
        h.assertTrue(orbs.stream().mapToInt(ExperienceOrb::getValue).sum() == 47 && orbs.stream().allMatch(StoredExperience::stored),
                "Fluid XP changed or unmarked");
        var orb = orbs.getFirst();
        var restored = new ExperienceOrb(level, 0, 0, 0, 1);
        restored.load(orb.saveWithoutId(new net.minecraft.nbt.CompoundTag()));
        h.assertTrue(StoredExperience.stored(restored), "Lost provenance on save");
        var abilities = Class.forName("com.tiviacz.travelersbackpack.common.BackpackAbilities");
        var instance = abilities.getField("ABILITIES").get(null);
        var bonus = abilities.getMethod("lapisAbility", Player.class, ExperienceOrb.class);
        var natural = new ExperienceOrb(level, 0, 0, 0, 1);
        player.getRandom().setSeed(123);
        for (int i = 0; i < 100; i++) {
            bonus.invoke(instance, player, restored);
            if (natural.getValue() == 1) bonus.invoke(instance, player, natural);
        }
        h.assertTrue(restored.getValue() == orb.getValue() && natural.getValue() == 2, "Lapis bonus applied to wrong XP");
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void jetpackWhisk(GameTestHelper h) throws Exception {
        if (!ModList.get().isLoaded("create_sa")) {
            h.succeed();
            return;
        }
        var player = player(h.getLevel());
        var stack = new ItemStack(Items.STICK);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean("tagHooked", true));
        var hook = Class.forName("net.furtitwo.createstuffadditions.item.GrapplinHook");
        var toggle = hook.getMethod("toggle", Level.class, Player.class, ItemStack.class);
        var pack = new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("create_sa:brass_jetpack_chestplate")).orElseThrow());
        var tank = pack.getCapability(Capabilities.FluidHandler.ITEM);
        tank.fill(new FluidStack(net.minecraft.world.level.material.Fluids.WATER, 1000), FluidAction.EXECUTE);
        tank.fill(new FluidStack(net.minecraft.world.level.material.Fluids.LAVA, 1000), FluidAction.EXECUTE);
        var tick = Class.forName("net.furtitwo.createstuffadditions.item.armor.JetpackItem")
                .getDeclaredMethod("tickWorn", ItemStack.class, Level.class, Player.class);
        tick.setAccessible(true);
        tick.invoke(pack.getItem(), pack, h.getLevel(), player);
        h.assertTrue(!JetpackThrust.recent(player), "Idle jetpack blocked whisk");
        player.getPersistentData().putBoolean("CsaFlying", true);
        tick.invoke(pack.getItem(), pack, h.getLevel(), player);
        h.assertTrue(JetpackThrust.recent(player), "Powered jetpack did not block whisk");
        h.assertTrue(Boolean.FALSE.equals(toggle.invoke(null, h.getLevel(), player, stack))
                && !stack.get(DataComponents.CUSTOM_DATA).copyTag().getBoolean("tagHooked"), "Whisk remained attached");
        player.tickCount += 10;
        h.assertTrue(!JetpackThrust.recent(player), "Whisk still blocked");
        h.succeed();
    }
}
