package com.example.examplemod.agro;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.MineBlueprints;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

public final class AgroPlan {
    public static final String FILE = "data/createcityexpansioncore/blueprints/agrolab/tier_1.snbt";
    private static volatile AgroPlan custom;
    private static class Legacy {
        static final AgroPlan OLD=BuiltIn.read("data/createcityexpansioncore/agro_legacy/tier_1.snbt");
    }
    static AgroPlan legacy() { return Legacy.OLD; }
    private static class Vertical {
        static final AgroPlan INSTANCE=BuiltIn.read("data/createcityexpansioncore/agro_legacy/vertical.snbt");
    }
    static AgroPlan vertical() { return Vertical.INSTANCE; }
    private static class Tubes {
        static final AgroPlan INSTANCE=BuiltIn.read("data/createcityexpansioncore/agro_legacy/tubes.snbt");
    }
    static AgroPlan tubes() { return Tubes.INSTANCE; }
    boolean builtIn() { return this==BuiltIn.INSTANCE; }
    private static class BuiltIn {
        static final AgroPlan INSTANCE = read(FILE);
        static AgroPlan read(String file) {
            try (var in = AgroPlan.class.getClassLoader().getResourceAsStream(file)) {
                return new AgroPlan(MineBlueprints.decode(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)));
            } catch (Exception e) { throw new IllegalStateException(file,e); }
        }
    }
    public static AgroPlan current() { return custom == null ? BuiltIn.INSTANCE : custom; }
    public static void override(AgroPlan plan) { custom = plan; }
    public final Plan plan;
    final BlockPos water, product, mixer, mill;
    final BlockPos gateway;
    static final BlockPos AISLE_GATE = BlockPos.ZERO.west(2).above();
    static final BlockPos OLD_GATE = BlockPos.ZERO.west();
    static final BlockPos RECESSED_GATE = OLD_GATE.south();
    static final BlockPos HIGH_GATE = RECESSED_GATE.above();
    final List<BlockPos> screens;
    public AgroPlan(Map<BlockPos,BlockState> cells) {
        var tanks = new ArrayList<BlockPos>();
        var mixers = new ArrayList<BlockPos>();
        var mills = new ArrayList<BlockPos>();
        screens = new ArrayList<>();
        cells.forEach((p,s) -> {
            String id=BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
            if (id.equals("create:fluid_tank") && (!cells.containsKey(p.below()) || !cells.get(p.below()).is(s.getBlock()))) tanks.add(p);
            if (id.equals("create:mechanical_mixer")) mixers.add(p);
            if (id.equals("create:millstone")) mills.add(p);
            if (s.is(CreateCityExpansionCore.TECHNICAL_SCREEN.get())) screens.add(p);
        });
        gateway = List.of(AISLE_GATE,HIGH_GATE, RECESSED_GATE, OLD_GATE).stream()
                .filter(p -> cells.containsKey(p) && cells.get(p).is(CreateCityExpansionCore.MINE_GATEWAY.get()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Отсутствует входной шлюз Агролаборатории"));
        // The two single-block header tanks terminate the pump lines. Only the
        // stacked tanks beneath the pumps participate in the production recipe.
        if (tanks.size()==4 && tanks.contains(new BlockPos(-4,4,6)) && tanks.contains(new BlockPos(2,4,6))
                && tanks.contains(new BlockPos(-4,0,2)) && tanks.contains(new BlockPos(2,0,2))) {
            tanks.removeIf(p -> p.getY()==4);
        }
        if (tanks.size()!=2 || mixers.size()!=1 || mills.size()!=1 || screens.isEmpty()
                || !cells.containsKey(BlockPos.ZERO) || !cells.get(BlockPos.ZERO).is(Agro.CONTROLLER.get())
                || !cells.containsKey(gateway) || !cells.get(gateway).is(CreateCityExpansionCore.MINE_GATEWAY.get()))
            throw new IllegalArgumentException("Нужны два бака, жернова, смеситель, экран и шлюз слева по локальной оси X");
        tanks.sort(Comparator.comparingInt(BlockPos::getX));
        if (tanks.getFirst().getX()==tanks.getLast().getX())
            throw new IllegalArgumentException("Разнесите входной и выходной баки по оси X");
        var pump=cells.get(tanks.getLast().above(2));
        boolean leftInput=pump!=null && pump.getBlock() instanceof com.simibubi.create.content.fluids.pump.PumpBlock
                && pump.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING)==net.minecraft.core.Direction.DOWN;
        water=leftInput?tanks.getLast():tanks.getFirst();
        product=leftInput?tanks.getFirst():tanks.getLast();
        mixer=mixers.getFirst();
        mill=mills.getFirst();
        plan=new Plan(Structure.AGROLAB,Tier.I,BlockPos.ZERO,cells.entrySet().stream()
                .map(e -> new Part(e.getKey(),e.getValue(),Tier.I)).toList());
    }
}