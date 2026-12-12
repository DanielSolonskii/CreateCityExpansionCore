package com.example.examplemod.multiblock;

import com.example.examplemod.machine.MachinePanels;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A blueprint keeps its authored appearance; blueprint_materials block tags supply build alternatives. */
public final class BlueprintMaterials {
    private BlueprintMaterials() {}

    private static Optional<TagKey<Block>> family(Block block) {
        return block.builtInRegistryHolder().tags()
                .filter(tag -> tag.location().getNamespace().equals("createcityexpansioncore")
                        && tag.location().getPath().startsWith("blueprint_materials/"))
                .min(java.util.Comparator.comparing(TagKey::location));
    }

    public static boolean matches(BlockState expected, BlockState actual) {
        return actual.is(expected.getBlock()) || family(expected.getBlock()).filter(actual::is).isPresent();
    }

    public static boolean matchesState(BlockState expected, BlockState actual) {
        if (!matches(expected, actual)) return false;
        return MachinePanels.withoutColor(actual) == MachinePanels.withoutColor(actual.getBlock().withPropertiesOf(expected));
    }

    public static Map<List<Item>, Integer> alternatives(Map<Item, Integer> counts) {
        Map<List<Item>, Integer> result = new LinkedHashMap<>();
        counts.forEach((item, count) -> {
            List<Item> choices = List.of(item);
            if (item instanceof BlockItem blockItem) {
                var tag = family(blockItem.getBlock());
                if (tag.isPresent()) {
                    choices = BuiltInRegistries.BLOCK.getTag(tag.get()).orElseThrow().stream()
                            .map(holder -> holder.value().asItem()).filter(member -> member != Items.AIR).distinct().toList();
                }
            }
            result.merge(choices, count, Integer::sum);
        });
        return result;
    }
}
