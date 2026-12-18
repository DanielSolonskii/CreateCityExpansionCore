package dev.createserver.blockledger;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Attached to one verified server menu for exactly its lifetime. */
public final class LedgerContainers {
    public interface Tracked {
        void blockledger$track(LedgerContainers tracker);
    }

    private final ServerPlayer player;
    private final ServerLevel level;
    private final BlockEntity block;
    private final Container container;
    private final int[] slots;
    private final Consumer<Entry> sink;
    private Map<String, Long> before;

    private LedgerContainers(ServerPlayer player, BlockEntity block, Container container, Consumer<Entry> sink) {
        this.player = player;
        this.level = player.serverLevel();
        this.block = block;
        this.container = container;
        this.sink = sink;
        slots = player.containerMenu.slots.stream().filter(slot -> slot.container == container)
                .mapToInt(Slot::getContainerSlot).distinct().toArray();
    }

    static void open(ServerPlayer player, AbstractContainerMenu menu, BlockEntity clicked, Consumer<Entry> sink) {
        if (menu != player.containerMenu || menu == player.inventoryMenu) return;
        for (Slot slot : menu.slots) {
            BlockEntity block = owner(slot.container, clicked);
            if (block == null) continue;
            var tracker = new LedgerContainers(player, block, slot.container, sink);
            if (!tracker.active(player)) continue;
            tracker.record("открытие");
            if (menu instanceof Tracked tracked && tracker.slots.length <= 256) {
                tracked.blockledger$track(tracker);
            }
            return;
        }
    }

    private static BlockEntity owner(Container container, BlockEntity clicked) {
        if (container instanceof BlockEntity block) return block;
        if (container instanceof CompoundContainer pair && clicked instanceof Container half && pair.contains(half)) {
            return clicked;
        }
        if (container instanceof PlayerEnderChestContainer ender && clicked instanceof EnderChestBlockEntity chest
                && ender.isActiveChest(chest)) return clicked;
        return null;
    }

    private boolean active(Player actor) {
        return actor == player && level.getServer().isSameThread() && player.serverLevel() == level
                && block.getLevel() == level && !block.isRemoved() && level.isLoaded(block.getBlockPos())
                && level.getBlockEntity(block.getBlockPos()) == block;
    }

    // Count only across the synchronous click. A hopper, furnace tick or another
    // viewer changing slots between two clicks cannot be charged to this player.
    public void beforeClick(Player actor) {
        before = active(actor) ? contents() : null;
    }

    public void afterClick(Player actor) {
        Map<String, Long> old = before;
        before = null;
        if (old == null || !active(actor)) return;
        Map<String, Long> current = contents();
        if (current != null) changes(old, current, this::record);
    }

    private Map<String, Long> contents() {
        Map<String, Long> totals = new LinkedHashMap<>();
        for (int slot : slots) {
            if (slot < 0 || slot >= container.getContainerSize()) return null;
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty()) {
                totals.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), (long) stack.getCount(), Long::sum);
            }
        }
        return totals;
    }

    static void changes(Map<String, Long> before, Map<String, Long> after, Consumer<String> record) {
        Map<String, Long> delta = new LinkedHashMap<>(after);
        before.forEach((item, count) -> delta.merge(item, -count, Long::sum));
        delta.forEach((item, count) -> {
            if (count != 0) record.accept((count > 0 ? "добавлено " : "взято ") + Math.abs(count) + " × " + item);
        });
    }

    private void record(String detail) {
        BlockPos pos = block.getBlockPos();
        BlockState state = level.getBlockState(pos);
        sink.accept(Entry.at(level, pos, player.getGameProfile().getName(), player.getStringUUID(),
                Action.CONTAINER, state, state, detail, ""));
    }
}
