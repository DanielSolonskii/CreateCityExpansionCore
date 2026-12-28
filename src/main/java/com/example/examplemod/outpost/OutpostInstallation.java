package com.example.examplemod.outpost;

import com.example.examplemod.city.CityManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** Manual, additive installation in an existing overworld. No terrain cutting or chunk generation. */
final class OutpostInstallation {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    static String run(ServerPlayer player, OutpostData data, boolean spider, boolean alternate, boolean install) {
        ServerLevel level = player.serverLevel();
        var plot = OutpostData.plot(player.blockPosition());
        if (!CityManager.get(level).isPlotFree(plot)) return "Клетка занята, зарезервирована или недоступна.";
        BlockPos origin = new BlockPos(plot.centerX(), player.getBlockY() + 6, plot.centerZ());
        var site = new OutpostSite(origin, spider, alternate);
        var min = origin.offset(-21,-6,-21);
        var max = origin.offset(21,21,21);
        if (!level.getWorldBorder().isWithinBounds(min) || !level.getWorldBorder().isWithinBounds(max)
                || level.isOutsideBuildHeight(min) || level.isOutsideBuildHeight(max))
            return "Площадка выходит за границы мира.";
        if (!loaded(level, site)) return "Сначала загрузите все чанки площадки, подойдя к центру клетки.";
        var plan = OutpostArena.plan(origin, spider, alternate);
        if (plan.isEmpty() || plan.keySet().stream().anyMatch(pos -> !site.contains(pos)))
            return "План выходит за пределы арены.";
        for (BlockPos pos : BlockPos.betweenClosed(min,max)) {
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                return "Нужно свободное место 43 × 28 × 43. Занято у " + pos.toShortString() + ". Поднимитесь выше.";
        }
        String info = site.variant() + " • " + plan.size() + " блоков • ядро " + site.core().toShortString()
                + " • вход с юга " + origin.offset(0,-5,21).toShortString();
        if (!install) return "Проверка пройдена. " + info;
        if (!level.getEntities(player, site.bounds(), e -> !e.isSpectator()).isEmpty())
            return "Уберите игроков и сущности из области строительства.";
        BlockPos exit = origin.offset(0,1,9);
        if (!plan.get(site.core()).is(Blocks.LODESTONE) || plan.containsKey(exit) || plan.containsKey(exit.above()))
            return "Площадка у ядра недоступна.";
        List<BlockPos> placed = new ArrayList<>();
        try {
            for (Map.Entry<BlockPos,BlockState> e : plan.entrySet()) {
                if (!level.getBlockState(e.getKey()).isAir() || !level.setBlock(e.getKey(),e.getValue(),FLAGS))
                    throw new IllegalStateException("Cannot place block at " + e.getKey());
                placed.add(e.getKey());
            }
        } catch (RuntimeException failure) {
            for (var pos : placed) level.setBlock(pos, Blocks.AIR.defaultBlockState(),FLAGS);
            com.mojang.logging.LogUtils.getLogger().warn("Outpost placement rolled back",failure);
            return "Не удалось построить аванпост. Установленные блоки убраны.";
        }
        data.sites.put(plot,site);
        data.reserve(level);
        data.setDirty();
        player.teleportTo(exit.getX()+.5, exit.getY(), exit.getZ()+.5);
        return "Построено. " + info;
    }

    static boolean loaded(ServerLevel level, OutpostSite site) {
        int x = site.origin.getX(), z = site.origin.getZ();
        for (int i = (x-21)>>4; i <= (x+21)>>4; i++)
            for (int j = (z-21)>>4; j <= (z+21)>>4; j++)
                if (!level.getChunkSource().hasChunk(i,j)) return false;
        return true;
    }

    static String remove(ServerLevel level, OutpostData data, OutpostSite site) {
        if (site.occupied() || data.battles.containsKey(site) || !loaded(level,site))
            return "Разбор доступен только для загруженной нейтральной арены вне боя.";
        if (!level.getEntitiesOfClass(Player.class,site.bounds(),p -> !p.isSpectator() && !p.getAbilities().flying).isEmpty())
            return "Перед разборкой покиньте арену или включите полёт.";
        var plan = OutpostArena.plan(site.origin, site.spider, site.alternate);
        for (var e : plan.entrySet()) {
            if (level.getBlockState(e.getKey()).is(e.getValue().getBlock()) && level.getBlockEntity(e.getKey()) == null)
                level.setBlock(e.getKey(),Blocks.AIR.defaultBlockState(),FLAGS);
        }
        OutpostDirector.clear(data,site);
        data.sites.remove(OutpostData.plot(site.origin));
        data.reserve(level);
        data.setDirty();
        return "Нейтральная арена разобрана.";
    }
}
