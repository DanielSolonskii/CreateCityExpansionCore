package com.example.examplemod.city;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.core.Direction;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

public final class ReputationLiveScene {
    private ReputationLiveScene() {}

    public static void open(ServerPlayer player,java.util.List<String> log) {
        var world=player.serverLevel();
        var server=world.getServer();
        var manager=CityManager.get(server.overworld());
        var city=manager.getMemberCity(player.getUUID());
        var pylon=CreateCityExpansionCore.CITY_PYLON.get();
        if (city==null) {
            var pos=player.blockPosition().east(3);
            world.setBlockAndUpdate(pos,pylon.defaultBlockState());
            city=manager.createCity("Моржеград",player.getUUID(),world.dimension().location(),pos);
            var score=ReputationData.get(server).score(WarService.book(server),city.getId(),System.currentTimeMillis());
            if (log.isEmpty()) {
                // Force transformation even when there is no deployer in this test world.
                com.simibubi.create.content.kinetics.deployer.BeltDeployerCallbacks.class.getDeclaredMethods();
                com.simibubi.create.content.kinetics.fan.AirCurrent.class.getDeclaredMethods();
                com.simibubi.create.content.kinetics.fan.processing.FanProcessing.class.getDeclaredMethods();
                com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity.class.getDeclaredMethods();
                if (ReputationProduction.classify(item("tfmg:flamethrower"))!=ReputationRules.Cause.HEAVY
                        || ReputationProduction.classify(item("electroenergetics:fuse"))!=null)
                    throw new AssertionError("TFMG / electrical fuse classification");
                if (net.neoforged.fml.ModList.get().isLoaded("cbc_at")
                        && ReputationProduction.classify(item("cbc_at:he_rocket_item"))!=ReputationRules.Cause.SHELL)
                    throw new AssertionError("Rocket classification");
                player.setGameMode(GameType.SURVIVAL);
                for (var click:java.util.List.of(ClickType.PICKUP,ClickType.QUICK_MOVE)) {
                    var bench=new CraftingMenu(85,player.getInventory(),ContainerLevelAccess.create(world,pos));
                    bench.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
                    bench.getSlot(4).set(new ItemStack(Items.IRON_INGOT));
                    bench.getSlot(7).set(new ItemStack(Items.STICK));
                    if (!bench.getSlot(0).getItem().is(Items.IRON_SWORD)) throw new AssertionError("Missing sword recipe");
                    bench.clicked(0,0,click,player);
                    bench.removed(player);
                    System.out.println("RATING BENCH "+click+" "+score.total()+" "+score.history);
                }
                if (!score.history.isEmpty()) throw new AssertionError("Vanilla sword penalty");
                for (var item:java.util.List.of(Items.DIAMOND_CHESTPLATE,Items.IRON_HELMET,Items.GOLDEN_LEGGINGS,
                        Items.LEATHER_BOOTS,Items.TURTLE_HELMET,Items.WOLF_ARMOR,Items.NETHERITE_SWORD))
                    if (ReputationProduction.classify(new ItemStack(item))!=null) throw new AssertionError(item);
                for (var item:java.util.List.of(Items.NETHERITE_HELMET,Items.NETHERITE_CHESTPLATE,
                        Items.NETHERITE_LEGGINGS,Items.NETHERITE_BOOTS))
                    if (ReputationProduction.classify(new ItemStack(item))!=ReputationRules.Cause.ARMOR)
                        throw new AssertionError(item);
                for (var click:java.util.List.of(ClickType.PICKUP,ClickType.QUICK_MOVE)) {
                    var smith=new SmithingMenu(90,player.getInventory(),ContainerLevelAccess.create(world,pos));
                    smith.getSlot(0).set(new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE));
                    smith.getSlot(1).set(new ItemStack(Items.DIAMOND_CHESTPLATE));
                    smith.getSlot(2).set(new ItemStack(Items.NETHERITE_INGOT));
                    if (!smith.getSlot(3).getItem().is(Items.NETHERITE_CHESTPLATE)) throw new AssertionError("Smithing recipe");
                    double before=score.total();
                    smith.clicked(3,0,click,player);
                    smith.removed(player);
                    System.out.println("RATING SMITHING "+click+" "+before+" -> "+score.total());
                    if (Math.abs(before-score.total()-.5)>.01) throw new AssertionError("Smithing penalty "+click);
                }
                var mortar=new CraftingMenu(89,player.getInventory(),ContainerLevelAccess.create(world,pos));
                for(int slot:new int[]{2,4,5,6}) mortar.getSlot(slot).set(new ItemStack(Items.STONE));
                mortar.getSlot(8).set(new ItemStack(Items.OAK_SLAB));
                if (!BuiltInRegistries.ITEM.getKey(mortar.getSlot(0).getItem().getItem()).toString().equals("createbigcannons:mortar_stone"))
                    throw new AssertionError("Mortar recipe "+mortar.getSlot(0).getItem());
                mortar.clicked(0,0,ClickType.PICKUP,player);
                mortar.removed(player);
                if (Math.abs(score.total()-997)>.01) throw new AssertionError("Mortar penalty "+score.total());
                if (net.neoforged.fml.ModList.get().isLoaded("create_radar")) {
                    var radar=new CraftingMenu(91,player.getInventory(),ContainerLevelAccess.create(world,pos));
                    radar.getSlot(2).set(new ItemStack(Items.REDSTONE));
                    radar.getSlot(4).set(new ItemStack(Items.COMPARATOR));
                    radar.getSlot(5).set(item("create:precision_mechanism"));
                    radar.getSlot(6).set(new ItemStack(Items.COMPARATOR));
                    radar.getSlot(8).set(item("create:brass_casing"));
                    if (!radar.getSlot(0).getItem().is(item("create_radar:fire_controller").getItem()))
                        throw new AssertionError("Fire controller recipe");
                    radar.clicked(0,0,ClickType.QUICK_MOVE,player);
                    radar.removed(player);
                    if (Math.abs(score.total()-996)>.01) throw new AssertionError("Radar penalty "+score.total());
                    System.out.println("RATING RADAR "+score.total());
                }
                if (net.neoforged.fml.ModList.get().isLoaded("irons_artifice")) {
                    for (String gun:java.util.List.of("musket","arquebus","clockwork_rifle","flintlock",
                            "blackpowder_revolver","six_shooter","blunderbuss")) {
                        if (ReputationProduction.classify(artifice(gun))==null)
                            throw new AssertionError("Unrecognized firearm "+gun);
                    }
                    var bench=new CraftingMenu(86,player.getInventory(),ContainerLevelAccess.create(world,pos));
                    bench.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
                    bench.getSlot(5).set(new ItemStack(Items.IRON_INGOT));
                    bench.getSlot(6).set(new ItemStack(Items.FLINT_AND_STEEL));
                    bench.getSlot(8).set(new ItemStack(Items.OAK_LOG));
                    bench.getSlot(9).set(artifice("blackpowder"));
                    if (!bench.getSlot(0).getItem().is(artifice("flintlock").getItem()))
                        throw new AssertionError("Flintlock recipe");
                    bench.clicked(0,0,ClickType.PICKUP,player);
                    bench.removed(player);
                    var ammo=new CraftingMenu(87,player.getInventory(),ContainerLevelAccess.create(world,pos));
                    ammo.getSlot(1).set(new ItemStack(Items.IRON_INGOT,2));
                    ammo.getSlot(4).set(artifice("blackpowder").copyWithCount(2));
                    if (ammo.getSlot(0).getItem().getCount()!=16) throw new AssertionError("Bullet recipe");
                    ammo.clicked(0,0,ClickType.QUICK_MOVE,player);
                    ammo.removed(player);
                    for (var click:java.util.List.of(ClickType.PICKUP,ClickType.QUICK_MOVE)) {
                        double before=score.total();
                        var musket=new CraftingMenu(88,player.getInventory(),ContainerLevelAccess.create(world,pos));
                        musket.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
                        musket.getSlot(5).set(artifice("simple_mechanical_components"));
                        musket.getSlot(6).set(new ItemStack(Items.FLINT_AND_STEEL));
                        musket.getSlot(8).set(new ItemStack(Items.OAK_LOG));
                        musket.getSlot(9).set(artifice("blackpowder"));
                        if (!musket.getSlot(0).getItem().is(artifice("musket").getItem()))
                            throw new AssertionError("Musket recipe");
                        musket.clicked(0,0,click,player);
                        musket.removed(player);
                        System.out.println("RATING MUSKET "+click+" "+before+" -> "+score.total());
                        if (Math.abs(before-score.total()-5)>.01) throw new AssertionError("Musket penalty "+click);
                    }
                    System.out.println("RATING ARTIFICE "+score.total()+" "+score.history);
                }
                var station=pos.above(3);
                var furnaceState=net.minecraft.world.level.block.Blocks.FURNACE.defaultBlockState();
                world.setBlockAndUpdate(station,furnaceState);
                var furnace=(net.minecraft.world.level.block.entity.FurnaceBlockEntity)world.getBlockEntity(station);
                furnace.setItem(0,item("createbigcannons:congealed_nitro"));
                furnace.setItem(1,new ItemStack(Items.COAL));
                double start=score.total();
                for (int tick=0;tick<500 && furnace.getItem(2).isEmpty();tick++)
                    net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity.serverTick(
                            world,station,world.getBlockState(station),furnace);
                var hardened=furnace.removeItem(2,1);
                if (!hardened.is(item("createbigcannons:hardened_nitro").getItem())
                        || Math.abs(start-score.total()-.5)>.01)
                    throw new AssertionError("Furnace "+hardened+" "+score.total());
                world.setBlockAndUpdate(station,BuiltInRegistries.BLOCK.getOptional(
                        ResourceLocation.parse("create:millstone")).orElseThrow().defaultBlockState());
                var mill=(com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity)world.getBlockEntity(station);
                mill.inputInv.setStackInSlot(0,hardened);
                for (int tick=0;tick<500 && mill.outputInv.getStackInSlot(0).isEmpty();tick++) {
                    mill.setSpeed(64);
                    mill.tick();
                }
                var powder=mill.outputInv.getStackInSlot(0);
                System.out.println("RATING MACHINES "+start+" -> "+score.total()+" "+powder);
                if (!powder.is(item("createbigcannons:nitropowder").getItem()) || powder.getCount()!=2
                        || Math.abs(start-score.total()-1.5)>.01)
                    throw new AssertionError("Millstone "+powder+" "+score.total());
                mill.outputInv.extractItem(0,2,false);
                world.removeBlock(station,false);
                // Exercise the migration on actual saved chunk/player NBT in the disposable QA world.
                var data=ReputationData.get(server);
                var plot=city.getPylonPlot();
                var inside=new net.minecraft.core.BlockPos(plot.maxX(),pos.getY()+7,plot.maxZ());
                var outside=inside.east();
                var chestState=net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState();
                world.setBlockAndUpdate(inside,chestState);
                var box=(net.minecraft.world.level.block.entity.ChestBlockEntity)world.getBlockEntity(inside);
                box.setItem(0,new ItemStack(Items.TNT,64));
                var shulker=new ItemStack(Items.SHULKER_BOX);
                shulker.set(net.minecraft.core.component.DataComponents.CONTAINER,
                        net.minecraft.world.item.component.ItemContainerContents.fromItems(
                                java.util.List.of(new ItemStack(Items.BOW))));
                box.setItem(1,shulker);
                box.setChanged();
                world.setBlockAndUpdate(inside.above(2),net.minecraft.world.level.block.Blocks.TNT.defaultBlockState());
                world.setBlockAndUpdate(outside.above(2),net.minecraft.world.level.block.Blocks.TNT.defaultBlockState());
                player.getInventory().clearContent();
                player.getInventory().setItem(0,new ItemStack(Items.IRON_SWORD));
                player.getInventory().setItem(1,new ItemStack(Items.CROSSBOW));
                player.getInventory().setItem(38,new ItemStack(Items.NETHERITE_CHESTPLATE));
                player.getEnderChestInventory().clearContent();
                player.getEnderChestInventory().setItem(0,new ItemStack(Items.ARROW,50));
                server.saveEverything(true,true,true);
                data.stock.load(new net.minecraft.nbt.CompoundTag());
                data.stock.initialize(server,data);
                System.out.println("RATING STOCK "+score.total()+" "+score.history.getFirst());
                if (Math.abs(score.total()-956.5)>.02) throw new AssertionError("Initial stock "+score.total());
                var saved=data.save(new net.minecraft.nbt.CompoundTag(),server.registryAccess());
                var copy=ReputationData.load(saved,server.registryAccess());
                int entries=score.history.size();
                copy.stock.initialize(server,copy);
                copy.stock.join(player,copy);
                var replay=copy.score(WarService.book(server),city.getId(),System.currentTimeMillis());
                if (replay.history.size()!=entries || Math.abs(replay.total()-956.5)>.02)
                    throw new AssertionError("Repeated inventory charge");
            } else {
                score.charge(ReputationScore.Axis.PRODUCTION,112.65,false);
                score.charge(ReputationScore.Axis.AGGRESSION,75,true);
                score.charge(ReputationScore.Axis.DIPLOMACY,70,true);
                log.reversed().forEach(score::log);
            }
        }
        var pos=city.getPylonPos();
        pylon.useWithoutItem(world.getBlockState(pos),world,pos,player,
                new BlockHitResult(pos.getCenter(),Direction.UP,pos,false));
    }

    private static ItemStack artifice(String path) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(
                ResourceLocation.fromNamespaceAndPath("irons_artifice",path)).orElseThrow());
    }

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id))
                .orElseThrow(()->new AssertionError("Missing test item "+id)));
    }
}
