package com.example.examplemod.crystal;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.machine.MachineDisplayBlock;
import com.example.examplemod.machine.MachineDisplaySource.Role;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.MineBlueprints;
import com.simibubi.create.content.fluids.tank.FluidTankBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class CrystalPlan {
    public static final String FILE = "data/createcityexpansioncore/blueprints/crystallizer/tier_1.snbt";
    private static volatile Map<Tier,CrystalPlan> overrides = Map.of();
    public final Plan plan;
    final BlockPos port, holder, output;
    final List<BlockPos> tanks, screens;

    public static String file(Tier tier) {
        return FILE.replace("tier_1", "tier_" + tier.level());
    }

    private static class BuiltIn {
        static final Map<Tier,CrystalPlan> ALL = load();
        static Map<Tier,CrystalPlan> load() {
            var sources = new EnumMap<Tier,String>(Tier.class);
            for (Tier tier : List.of(Tier.I, Tier.II, Tier.III, Tier.IV)) {
                try (var in = CrystalPlan.class.getClassLoader().getResourceAsStream(file(tier))) {
                    sources.put(tier, new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8));
                } catch (Exception e) {
                    throw new IllegalStateException(file(tier), e);
                }
            }
            return parse(sources);
        }
    }

    public static Map<Tier,CrystalPlan> parse(Map<Tier,String> sources) {
        var plans = new EnumMap<Tier,CrystalPlan>(Tier.class);
        var previous = new HashMap<BlockPos,Part>();
        for (Tier tier : List.of(Tier.I, Tier.II, Tier.III, Tier.IV)) {
            if (!sources.containsKey(tier)) continue;
            CrystalPlan layout;
            try {
                layout = new CrystalPlan(MineBlueprints.decode(sources.get(tier)), tier, previous);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                throw new IllegalArgumentException(file(tier),e);
            }
            plans.put(tier, layout);
            previous.clear();
            for (var part : layout.plan.parts()) previous.put(part.position(), part);
        }
        return Map.copyOf(plans);
    }

    public static CrystalPlan current() { return current(Tier.I); }
    public static CrystalPlan current(Tier tier) {
        return overrides.getOrDefault(tier, BuiltIn.ALL.get(tier));
    }
    public static void override(Map<Tier,CrystalPlan> plans) { overrides = plans == null ? Map.of() : plans; }

    public CrystalPlan(Map<BlockPos,BlockState> cells) { this(cells,Tier.I,Map.of()); }

    private CrystalPlan(Map<BlockPos,BlockState> cells, Tier tier, Map<BlockPos,Part> previous) {
        if (!unique(cells, Crystallizer.CONTROLLER.get()).equals(BlockPos.ZERO))
            throw new IllegalArgumentException("Контроллер должен быть в начале координат");
        port = unique(cells, CreateCityExpansionCore.MINE_POWER_PORT.get());
        holder = unique(cells, Crystallizer.HOLDER.get());
        var gates = positions(cells, CreateCityExpansionCore.MINE_GATEWAY.get());
        if (gates.size() != 2 || !gates.contains(BlockPos.ZERO.west()))
            throw new IllegalArgumentException("Нужны два шлюза, входной вплотную слева от контроллера");
        output = gates.stream().filter(p -> !p.equals(BlockPos.ZERO.west())).findFirst().orElseThrow();
        screens = positions(cells, CreateCityExpansionCore.TECHNICAL_SCREEN.get());
        for (var role : List.of(Role.ENERGY, Role.OUTPUT)) {
            var target = role == Role.ENERGY ? port : output;
            if (screens.stream().noneMatch(p -> p.distManhattan(target) == 1 && cells.get(p).getValue(MachineDisplayBlock.ROLE) == role))
                throw new IllegalArgumentException("Проверьте экраны энергопорта и выхода");
        }
        tanks = cells.entrySet().stream().filter(e -> e.getValue().getBlock() instanceof FluidTankBlock)
                .map(Map.Entry::getKey).filter(p -> !cells.containsKey(p.below()) || !cells.get(p.below()).is(cells.get(p).getBlock()))
                .sorted().toList();
        if (tanks.isEmpty()) throw new IllegalArgumentException("Нет резервуаров Create");
        var parts = cells.entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).map(e -> previous.containsKey(e.getKey()) && previous.get(e.getKey()).state() == e.getValue()
                        ? previous.get(e.getKey()) : new Part(e.getKey(), e.getValue(), tier))
                .sorted(Comparator.comparing(Part::addedIn).reversed()).toList();
        plan = new Plan(Structure.CRYSTALLIZER, tier, BlockPos.ZERO, parts);
    }

    private static List<BlockPos> positions(Map<BlockPos,BlockState> cells, Block block) {
        return cells.entrySet().stream().filter(e -> e.getValue().is(block)).map(Map.Entry::getKey).toList();
    }
    private static BlockPos unique(Map<BlockPos,BlockState> cells, Block block) {
        var positions = positions(cells, block);
        if (positions.size() != 1) throw new IllegalArgumentException("Нужен один блок " + block);
        return positions.getFirst();
    }
}
