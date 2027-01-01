package com.example.examplemod.mine;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

import java.util.Map;
import java.util.Optional;

/** One item per unit of geological production, shared by the gateway and instruments. */
public final class MineOutputMapping {

    // Resolve items lazily. The geology model can load before mod items are registered.
    private static final Map<ResourceLocation, ResourceLocation> OUTPUTS = Map.of(
            resource("iron"), resource("iron_concentrate"),
            resource("copper"), resource("copper_concentrate"),
            resource("gold"), resource("gold_concentrate"),
            resource("zinc"), resource("zinc_concentrate"),
            resource("coal"), ResourceLocation.withDefaultNamespace("coal"),
            resource("limestone"), ResourceLocation.withDefaultNamespace("calcite")
    );

    private MineOutputMapping() {
    }

    public static Optional<Item> outputItem(ResourceLocation geologicalResource) {
        var id = OUTPUTS.get(geologicalResource);
        return id == null ? Optional.empty() : BuiltInRegistries.ITEM.getOptional(id);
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
