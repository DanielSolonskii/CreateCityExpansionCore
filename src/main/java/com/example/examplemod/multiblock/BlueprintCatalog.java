package com.example.examplemod.multiblock;

import com.example.examplemod.electrical.DrillUnitBlock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class BlueprintCatalog {
    private BlueprintCatalog() {}

    public enum Structure {
        MINE("mine", Tier.V), VAULT("vault", Tier.III), TANK("tank", Tier.III), SAWMILL("sawmill", Tier.III), CLIMATE("climate", Tier.III), DEFENSE("defense",Tier.IV), QUARRY("quarry",Tier.I), CRYSTALLIZER("crystallizer",Tier.IV), AGROLAB("agrolab",Tier.I), FISHERY("fishery",Tier.I), POULTRY("poultry",Tier.I), BARN("barn",Tier.I);

        private final String key;
        private final Tier maxTier;

        Structure(String key, Tier maxTier) {
            this.key = key;
            this.maxTier = maxTier;
        }

        public String key() {
            return key;
        }

        public Tier maxTier() {
            return maxTier;
        }

        public Tier tierFromLevel(int level) {
            return level > 0 && level <= maxTier.level() ? Tier.values()[level - 1] : Tier.I;
        }
    }

    public enum Tier {
        I(10, 100), II(25, 300), III(50, 650), IV(75, 1050), V(100, 1500);

        private final int outputPercent;
        private final int powerPercent;

        Tier(int outputPercent, int powerPercent) {
            this.outputPercent = outputPercent;
            this.powerPercent = powerPercent;
        }

        public int level() {
            return ordinal() + 1;
        }

        public int outputPercent() {
            return outputPercent;
        }

        public int powerPercent() {
            return powerPercent;
        }
    }

    public record Part(BlockPos position, BlockState state, Tier addedIn) {
        public Part(BlockPos position, Block block, Tier addedIn) {
            this(position, block.defaultBlockState(), addedIn);
        }

        public Block block() {
            return state.getBlock();
        }
    }

    public record Plan(Structure structure, Tier tier, BlockPos anchor, List<Part> parts) {
        public Plan {
            parts = List.copyOf(parts);
        }

        public BlockPos worldPosition(BlockPos local, BlockPos target, Direction facing) {
            BlockPos offset = local.subtract(anchor);
            return MineMultiblock.getWorldPosition(target, facing,
                    offset.getX(), offset.getY(), offset.getZ());
        }

        public Map<Item, Integer> materials(boolean additionsOnly) {
            Map<Item, Integer> counts = new LinkedHashMap<>();
            for (Part part : parts) {
                if (!part.state().isAir() && (!additionsOnly || part.addedIn() == tier)
                        && (!(part.block() instanceof com.example.examplemod.sawmill.CircularSaw) || com.example.examplemod.sawmill.CircularSaw.isFoot(part.state()))
                        && (!(part.block() instanceof net.minecraft.world.level.block.DoorBlock)
                            || part.state().getValue(net.minecraft.world.level.block.DoorBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER)
                        && (!(part.block() instanceof com.example.examplemod.quarry.QuarryController) || !part.state().getValue(com.example.examplemod.quarry.QuarryController.WING))
                        && (!(part.block() instanceof DrillUnitBlock) || DrillUnitBlock.isItemPart(part.state()))) {
                    if ((structure == Structure.CRYSTALLIZER || structure == Structure.FISHERY) && part.state().is(net.minecraft.world.level.block.Blocks.WATER)) {
                        counts.put(net.minecraft.world.item.Items.WATER_BUCKET, 2);
                    } else if ((structure==Structure.AGROLAB || structure==Structure.SAWMILL) && (part.block() instanceof com.simibubi.create.content.fluids.pipes.GlassFluidPipeBlock
                            || part.block() instanceof com.simibubi.create.content.fluids.pipes.EncasedPipeBlock)) {
                        counts.merge(createBlock("fluid_pipe").asItem(),1,Integer::sum);
                    } else if(structure==Structure.QUARRY && part.block() instanceof com.simibubi.create.content.kinetics.belt.BeltBlock){
                        var segment=part.state().getValue(com.simibubi.create.content.kinetics.belt.BeltBlock.PART);
                        if(segment!=com.simibubi.create.content.kinetics.belt.BeltPart.MIDDLE)
                            counts.merge(createBlock("shaft").asItem(),1,Integer::sum);
                        if(segment==com.simibubi.create.content.kinetics.belt.BeltPart.START)
                            counts.merge(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(com.example.examplemod.belt.ShelfConnector.ID),1,Integer::sum);
                    }else counts.merge(part.block().asItem(), 1, Integer::sum);
                }
            }
            return Collections.unmodifiableMap(counts);
        }
    }

    public static Plan plan(Structure structure, Tier tier) {
        if (tier.level() > structure.maxTier().level()) {
            throw new IllegalArgumentException("Unsupported blueprint tier for " + structure);
        }
        return switch (structure) {
            case BARN -> com.example.examplemod.livestock.FishPlan.barn().plan;
            case POULTRY -> com.example.examplemod.livestock.FishPlan.poultry().plan;
            case FISHERY -> com.example.examplemod.livestock.FishPlan.current().plan;
            case AGROLAB -> com.example.examplemod.agro.AgroPlan.current().plan;
            case CRYSTALLIZER -> com.example.examplemod.crystal.CrystalPlan.current(tier).plan;
            case QUARRY -> com.example.examplemod.quarry.QuarryPlan.current().plan;
            case MINE -> minePlan(tier);
            case DEFENSE -> com.example.examplemod.defense.DefenseBattery.plan(tier);
            case CLIMATE -> com.example.examplemod.climate.ClimateStation.plan(tier);
            case SAWMILL -> com.example.examplemod.sawmill.SawmillPlan.current(tier);
            case VAULT -> createPlan(structure, tier, createBlock("item_vault"));
            case TANK -> createPlan(structure, tier, createBlock("fluid_tank"));
        };
    }

    private static Block createBlock(String path) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", path));
    }

    private static Plan minePlan(Tier tier) {
        return MineBlueprints.current().plan(tier);
    }

    /** Only fully built, cumulative roof extensions affect server-side throughput. */
    public static Tier mineTier(Level level, BlockPos controller, Direction facing, Tier unlocked) {
        if (unlocked == Tier.I) {
            return Tier.I;
        }
        BlockPos origin = MineMultiblock.getOrigin(controller, facing);
        MineBlueprints.Layout layout = MineBlueprints.current();
        Tier active = Tier.I;
        for (Tier tier : Tier.values()) {
            if (tier == Tier.I) {
                continue;
            }
            if (tier.level() > unlocked.level()) {
                break;
            }
            if (layout.blocks(tier).isEmpty()) return active;
            for (var entry : layout.blocks(tier).entrySet()) {
                BlockPos offset = entry.getKey();
                BlockPos position = MineMultiblock.getWorldPosition(origin, facing,
                        offset.getX(), offset.getY(), offset.getZ());
                if (!level.hasChunkAt(position) || !BlueprintMaterials.matches(entry.getValue(), level.getBlockState(position))) {
                    return active;
                }
            }
            active = tier;
        }
        return active;
    }

    private static Plan createPlan(Structure structure, Tier tier, Block block) {
        List<Part> parts = new ArrayList<>();
        for (Tier extension : Tier.values()) {
            if (extension.ordinal() > tier.ordinal()) {
                break;
            }
            for (int slice = 2 * extension.ordinal(); slice < 2 * (extension.ordinal() + 1); slice++) {
                for (int x = 0; x < 2; x++) {
                    for (int cross = 0; cross < 2; cross++) {
                        BlockPos position = structure == Structure.TANK
                                ? new BlockPos(x, slice, cross) : new BlockPos(x, cross, slice);
                        parts.add(new Part(position, block, extension));
                    }
                }
            }
        }
        BlockPos anchor = structure == Structure.VAULT ? new BlockPos(0, 0, tier.ordinal()) : BlockPos.ZERO;
        return new Plan(structure, tier, anchor, parts);
    }
}
