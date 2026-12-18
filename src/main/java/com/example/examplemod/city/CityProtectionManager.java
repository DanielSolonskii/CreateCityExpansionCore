package com.example.examplemod.city;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Права игрока на чужой территории.
 *
 * <p>Городские участки и владения используют общую политику города.
 * Запрос владельца не загружает чанки и не зависит от положения пилона.
 */
public class CityProtectionManager {

    /**
     * Проверяет доступ к блоку без права его изменять.
     */
    public static boolean canInteract(
            ServerLevel level,
            ServerPlayer player,
            BlockPos pos
    ) {

        CityManager cityManager = CityManager.get(level.getServer().overworld());

        var land = cityManager.territoryAt(level.dimension().location(), pos);
        if (land.allows(cityManager, player.getUUID(), false)) return true;
        if (land.quarantined() || !cityManager.hasBlockAccessGrants() || !level.hasChunkAt(pos)) return false;

        /*
         * Дополнительно проверяются разрешения пульта доступа: открытый
         * блок принимает ПКМ любого игрока, включая не-члена города.
         * Право ломать и ставить это разрешение не меняет.
         */
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(pos).getBlock());
        return cityManager.allowsInteraction(land.city(), level.dimension().location(), pos, blockId);
    }

    public static boolean canModify(
            ServerLevel level,
            ServerPlayer player,
            BlockPos pos
    ) {

        CityManager cityManager = CityManager.get(level.getServer().overworld());

        return cityManager.territoryAt(level.dimension().location(), pos).allows(cityManager, player.getUUID(), true);
    }
}
