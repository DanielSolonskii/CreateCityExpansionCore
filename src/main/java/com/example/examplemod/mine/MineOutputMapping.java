package com.example.examplemod.mine;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/** One item per unit of geological production, shared by the gateway and instruments. */
public final class MineOutputMapping {

    /**
     * Значения намеренно не eagerly создаются:
     * класс может быть загружен раньше, чем
     * отложенные реестровые владельцы будут разрешены.
     * Предмет читается только в момент реального запроса.
     */
    private static final Map<ResourceLocation, Supplier<Item>> OUTPUTS = Map.of(
            resource("iron"), () -> Items.RAW_IRON,
            resource("copper"), () -> Items.RAW_COPPER,
            resource("gold"), () -> Items.RAW_GOLD,
            resource("coal"), () -> Items.COAL,
            resource("limestone"), () -> Items.CALCITE,
            resource("zinc"), () -> BuiltInRegistries.ITEM.getOptional(
                    ResourceLocation.fromNamespaceAndPath("create", "raw_zinc")
            ).orElse(null)
    );

    private MineOutputMapping() {
    }

    public static Optional<Item> outputItem(ResourceLocation geologicalResource) {
        Supplier<Item> supplier = OUTPUTS.get(geologicalResource);
        return supplier == null ? Optional.empty() : Optional.ofNullable(supplier.get());
    }

    /**
     * Сколько единиц выдаваемого предмета приходится на
     * одну единицу геологического production potential.
     * По умолчанию ресурс выдаётся 1:1.
     */
    public static long outputFactor(ResourceLocation geologicalResource) {
        return 1L;
    }

    /** Converts base output into the item count delivered to the gateway. */
    public static long physicalAmountFor(
            ResourceLocation geologicalResource,
            long baseUnits
    ) {
        if (baseUnits <= 0L) {
            return 0L;
        }
        long factor = outputFactor(geologicalResource);
        return baseUnits * factor;
    }

    private static ResourceLocation resource(String path) {
        return ResourceLocation.fromNamespaceAndPath(
                CreateCityExpansionCore.MODID,
                path
        );
    }
}
