package com.example.examplemod.estate;

import com.example.examplemod.territory.CreateAction;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.contraptions.ContraptionCollider;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.contraptions.bearing.BearingContraption;
import com.simibubi.create.content.contraptions.gantry.GantryContraption;
import com.simibubi.create.content.contraptions.gantry.GantryContraptionEntity;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.equipment.symmetryWand.SymmetryWandItem;
import com.simibubi.create.content.equipment.symmetryWand.mirror.PlaneMirror;
import com.simibubi.create.content.equipment.symmetryWand.mirror.SymmetryMirror;
import com.simibubi.create.content.equipment.zapper.terrainzapper.TerrainTools;
import com.simibubi.create.content.kinetics.drill.DrillBlock;
import com.simibubi.create.content.schematics.cannon.LaunchedItem;
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity;
import com.simibubi.create.foundation.utility.BlockHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

final class ContraptionGuardCheck {
    static void verify(GameTestHelper h, ServerLevel world, BlockPos inside, BlockPos outside) {
        BlockPos target = inside.above(3);
        BlockPos edge = outside.above(3);
        BlockPos origin = edge.west();
        world.setBlock(target, Blocks.GLASS.defaultBlockState(), 3);
        try {
            var bearing = new BearingContraption(false, Direction.EAST);
            boolean blocked;
            try {
                blocked = !bearing.assemble(world, edge);
            } catch (AssemblyException expected) {
                blocked = true;
            }
            h.assertTrue(blocked && world.getBlockState(target).is(Blocks.GLASS), "Bearing pulled protected glass");
            h.assertTrue(new BearingContraption(false, Direction.WEST).assemble(world, target.east()),
                    "Bearing inside its own parcel must assemble");

            var drill = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", "mechanical_drill"))
                    .defaultBlockState().setValue(DrillBlock.FACING, Direction.EAST);
            world.setBlock(origin, drill, 3);
            var body = new GantryContraption(Direction.UP);
            h.assertTrue(body.assemble(world, origin) && body.getActors().size() == 1, "Missing drill actor");
            body.removeBlocksFromWorld(world, BlockPos.ZERO);
            var entity = GantryContraptionEntity.create(world, body, Direction.EAST);
            entity.setPos(Vec3.atLowerCornerOf(origin));
            entity.tickActors();
            entity.setPos(Vec3.atLowerCornerOf(edge));
            entity.tickActors();
            var actor = body.getActors().getFirst().getRight();
            h.assertTrue(BlockPos.containing(actor.position).equals(target) && !actor.stall
                    && !actor.data.contains("BreakingPos"), "Moving drill acquired a protected block");
            h.assertTrue(ContraptionCollider.isCollidingWithWorld(world, body, target, Direction.EAST),
                    "Gantry ignored parcel boundary");
            body.addBlocksToWorld(world, new StructureTransform(target, 0, 0, 0));
            h.assertTrue(world.getBlockState(target).is(Blocks.GLASS), "Direct placement bypassed the parcel");
            entity.setPos(Vec3.atLowerCornerOf(target));
            entity.disassemble();
            h.assertTrue(entity.isAlive() && world.getBlockState(target).is(Blocks.GLASS), "Disassembly overwrote glass");
            entity.setPos(Vec3.atLowerCornerOf(origin));
            entity.disassemble();
            h.assertTrue(!entity.isAlive() && world.getBlockState(origin).is(drill.getBlock()),
                    "Gantry failed to return intact");

            try (var ignored = CreateAction.machine(world, origin)) {
                BlockHelper.destroyBlock(world, target, 1, stack -> h.assertTrue(false, "Protected block dropped loot"));
            }
            h.assertTrue(!CreateAction.active() && world.getBlockState(target).is(Blocks.GLASS),
                    "Create block destruction leaked through");

            BlockPos cannonPos = edge.above(3);
            world.setBlock(cannonPos, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", "schematicannon"))
                    .defaultBlockState(), 3);
            var cannon = (SchematicannonBlockEntity) world.getBlockEntity(cannonPos);
            var supply = cannonPos.east();
            world.setBlock(supply, Blocks.BARREL.defaultBlockState(), 3);
            var barrel = (BarrelBlockEntity) world.getBlockEntity(supply);
            barrel.setItem(0, new ItemStack(Items.GUNPOWDER));
            cannon.findInventories();
            h.assertTrue(cannon.attachedInventories.isEmpty(), "Cannon attached to a protected barrel");
            // Simulate an inventory handler cached just before the plot was purchased.
            var capability = world.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,
                    supply, Direction.WEST);
            h.assertTrue(capability != null, "Missing barrel capability");
            cannon.attachedInventories.add(capability);
            for (var pos : new BlockPos[]{target, edge}) {
                var shot = new LaunchedItem.ForBlockState(cannonPos, pos, new ItemStack(Blocks.STONE),
                        Blocks.STONE.defaultBlockState(), null);
                shot.ticksRemaining = 0;
                cannon.flyingBlocks.add(shot);
            }
            cannon.tick();
            h.assertTrue(cannon.attachedInventories.isEmpty() && barrel.getItem(0).is(Items.GUNPOWDER),
                    "Cannon extracted fuel using a stale handler");
            h.assertTrue(world.getBlockState(target).is(Blocks.GLASS) && world.getBlockState(edge).is(Blocks.STONE),
                    "Schematicannon must recheck the parcel on landing");
            var guest = new ServerPlayer(world.getServer(), world, new GameProfile(UUID.randomUUID(), "WandGuest"),
                    ClientInformation.createDefault());
            h.assertTrue(!CreateAction.mayGlue(guest, SuperGlueEntity.span(edge, target))
                    && CreateAction.mayGlue(guest, SuperGlueEntity.span(edge, origin)), "Glue permission mismatch");
            TerrainTools.Clear.run(world, List.of(edge, target), Direction.UP, null, null, guest);
            h.assertTrue(world.getBlockState(target).is(Blocks.GLASS) && world.getBlockState(edge).is(Blocks.STONE),
                    "Worldshaper partially applied a cross-border brush");
            var mirror = new PlaneMirror(Vec3.atLowerCornerOf(edge));
            mirror.setOrientation(1); // YZ plane
            // Load an existing wand as the dedicated server would. Constructing a fresh mirror
            // via configureSettings in dev mode reflects over client-only PoseStack methods.
            var components = new CompoundTag();
            components.put(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(AllDataComponents.SYMMETRY_WAND).toString(),
                    SymmetryMirror.CODEC.encodeStart(NbtOps.INSTANCE, mirror).getOrThrow());
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:wand_of_symmetry"));
            var wand = new ItemStack(item.builtInRegistryHolder(), 1,
                    DataComponentPatch.CODEC.parse(NbtOps.INSTANCE, components).getOrThrow());
            wand.set(AllDataComponents.SYMMETRY_WAND_ENABLE, true);
            var glass = Blocks.GLASS.defaultBlockState();
            world.setBlock(origin, glass, 3);
            h.assertTrue(SymmetryWandItem.isEnabled(wand) && SymmetryWandItem.getMirror(wand)
                    .process(origin, glass).containsKey(target), "Wrong mirror geometry");
            SymmetryWandItem.remove(world, wand, guest, origin);
            h.assertTrue(world.getBlockState(target).is(Blocks.GLASS), "Wand removed protected glass");
        } catch (AssemblyException e) {
            throw new AssertionError("Unexpected assembly failure", e);
        } finally {
            for (var pos : new BlockPos[]{target, edge, origin, edge.above(3), target.above(3)}) world.removeBlock(pos, false);
        }
    }
}
