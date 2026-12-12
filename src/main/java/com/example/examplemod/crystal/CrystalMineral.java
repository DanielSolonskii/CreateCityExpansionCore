package com.example.examplemod.crystal;

import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.*;
import java.util.function.Supplier;

public enum CrystalMineral {
    AMETHYST("amethyst", 0xba33ff, 4),
    LAPIS("lapis", 0x357aff, 3),
    REDSTONE("redstone", 0xff233b, 3),
    QUARTZ("quartz", 0xffe8c8, 2);

    static final List<CrystalMineral> ALL = List.of(values());
    private static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> PARTICLES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.PARTICLE_TYPE, Crystallizer.ID);
    Supplier<net.minecraft.core.particles.SimpleParticleType> spark;
    final String key;
    final int color;
    private final int speed;
    private final List<Supplier<Block>> buds = new ArrayList<>();
    private Supplier<Block> base = () -> Blocks.BUDDING_AMETHYST;

    CrystalMineral(String key, int color, int speed) {
        this.key = key;
        this.color = color;
        this.speed = speed;
    }

    Item clusterItem() { return this == AMETHYST ? Items.AMETHYST_CLUSTER : buds.get(3).get().asItem(); }
    Item product() { return base.get().asItem(); }
    ResourceLocation id() { return BuiltInRegistries.ITEM.getKey(product()); }
    public static boolean isProduct(ResourceLocation id) {
        for (var mineral : ALL) if (mineral.id().equals(id)) return true;
        return false;
    }
    static CrystalMineral from(ResourceLocation id) {
        for (var mineral : ALL) if (mineral.id().equals(id)) return mineral;
        return AMETHYST;
    }

    static void register(DeferredRegister.Blocks blocks, DeferredRegister.Items items, net.neoforged.bus.api.IEventBus bus) {
        PARTICLES.register(bus);
        for (var m : ALL) {
            m.spark = PARTICLES.register(m.key + "_glint", () -> new net.minecraft.core.particles.SimpleParticleType(false));
            if (m == AMETHYST) continue;
            String name = "budding_" + m.key;
            m.base = blocks.register(name, () -> new Budding(m));
            items.registerSimpleBlockItem(name,m.base);
            for (int i = 0; i < 4; i++) {
                int stage = i;
                String bud = i == 3 ? m.key + "_cluster" : List.of("small_", "medium_", "large_").get(i) + m.key + "_bud";
                Supplier<Block> block = blocks.register(bud, () -> stage == 3 ? new Cluster(m) : new AmethystClusterBlock(
                        3 + stage * 2, 5 - stage, BlockBehaviour.Properties.ofFullCopy(Blocks.AMETHYST_CLUSTER)
                        .lightLevel(s -> (m == REDSTONE ? 3 : 1) + stage * 2)));
                m.buds.add(block);
                items.registerSimpleBlockItem(bud,block);
            }
        }
    }

    static void creative(net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) {
        for (var m : ALL) if (m != AMETHYST) {
            event.accept(m.base.get());
            for (var bud : m.buds) event.accept(bud.get());
        }
    }

    private static final class Cluster extends AmethystClusterBlock {
        private final CrystalMineral mineral;

        Cluster(CrystalMineral mineral) {
            super(9, 2, BlockBehaviour.Properties.ofFullCopy(Blocks.AMETHYST_CLUSTER)
                    .lightLevel(state -> mineral == REDSTONE ? 9 : 7));
            this.mineral = mineral;
        }

        @Override
        public void animateTick(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, RandomSource random) {
            if (random.nextInt(12) != 0) return;
            Direction face = state.getValue(FACING);
            double angle = random.nextDouble() * Math.PI * 2;
            double radius = .28 + random.nextDouble() * .21;
            double u = Math.cos(angle) * radius, v = Math.sin(angle) * radius;
            double along = random.nextDouble() * .34 + .03;
            var axis = face.getAxis();
            level.addParticle(mineral.spark.get(),
                    pos.getX() + .5 + (axis == Direction.Axis.X ? face.getStepX() * along : u),
                    pos.getY() + .5 + (axis == Direction.Axis.Y ? face.getStepY() * along : v),
                    pos.getZ() + .5 + (axis == Direction.Axis.Z ? face.getStepZ() * along : axis == Direction.Axis.X ? u : v),
                    face.getStepX() * .006, .005 + face.getStepY() * .006, face.getStepZ() * .006);
        }
    }

    private static final class Budding extends AmethystBlock {
        private final CrystalMineral mineral;
        Budding(CrystalMineral mineral) {
            super(BlockBehaviour.Properties.ofFullCopy(Blocks.BUDDING_AMETHYST).randomTicks()
                    .pushReaction(PushReaction.BLOCK).noLootTable());
            this.mineral = mineral;
        }
        @Override
        protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            if (random.nextInt(20) >= mineral.speed) return;
            Direction face = Direction.getRandom(random);
            BlockPos to = pos.relative(face);
            if (!level.hasChunkAt(to)) return;
            BlockState current = level.getBlockState(to);
            int next = 0;
            if (!BuddingAmethystBlock.canClusterGrowAtState(current)) {
                if (!(current.getBlock() instanceof AmethystClusterBlock)
                        || current.getValue(AmethystClusterBlock.FACING) != face) return;
                while (next < 3 && !current.is(mineral.buds.get(next).get())) next++;
                if (next == 3) return;
                next++;
            }
            level.setBlockAndUpdate(to,mineral.buds.get(next).get().defaultBlockState()
                    .setValue(AmethystClusterBlock.FACING,face)
                    .setValue(AmethystClusterBlock.WATERLOGGED,!current.getFluidState().isEmpty()));
        }
    }
}
