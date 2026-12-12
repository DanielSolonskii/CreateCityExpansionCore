package com.example.examplemod.personnel;

import com.example.examplemod.cargo.center.OwnerRef;
import com.example.examplemod.economy.EconomyManager;
import com.simibubi.create.content.logistics.box.PackageItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.*;
import java.util.UUID;

final class Merchant {
    static final String JOB = "Торговец";
    static final int SLOTS = 3;
    private static final String LINK = "trade_counter";

    record Offer(ItemStack item, int count, long price, Direction displayFront, int quarterTurns) {
        Offer {
            quarterTurns = Math.floorMod(quarterTurns, 4);
        }

        Offer(ItemStack item, int count, long price) {
            this(item, count, price, null, 0);
        }

        static Offer load(CompoundTag tag, HolderLookup.Provider registries) {
            if (!(tag.get("item") instanceof CompoundTag itemTag)) return null;
            ItemStack item = ItemStack.parseOptional(registries, itemTag);
            int count = tag.getInt("count");
            long price = tag.getLong("price");
            if (item.isEmpty() || count < 1 || count > item.getMaxStackSize() || price < 1) return null;
            return new Offer(item.copyWithCount(1), count, price, Direction.byName(tag.getString("displayFront")), tag.getInt("quarterTurns"));
        }

        CompoundTag save(HolderLookup.Provider registries) {
            var tag = new CompoundTag();
            tag.put("item", item.copyWithCount(1).save(registries));
            tag.putInt("count", count);
            tag.putLong("price", price);
            if (displayFront != null) tag.putString("displayFront", displayFront.getSerializedName());
            if (quarterTurns != 0) tag.putInt("quarterTurns", quarterTurns);
            return tag;
        }
    }

    static boolean isMerchant(StaffNpc npc) { return JOB.equals(npc.settings().getString("profession")); }

    static void notify(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    static void selectCounter(ServerPlayer player, ItemStack terminal, TradeCounterData counter) {
        if (!player.hasPermissions(2)) return;
        if (counter.merchant() != null) {
            notify(player, "Прилавок уже связан с торговцем");
            return;
        }
        CustomData.update(DataComponents.CUSTOM_DATA, terminal, tag -> {
            var link = new CompoundTag();
            link.putUUID("counter", counter.identity());
            link.putLong("pos", counter.getBlockPos().asLong());
            link.putString("dimension", player.serverLevel().dimension().location().toString());
            tag.put(LINK, link);
        });
        notify(player, "Прилавок выбран. Поставьте торговца на соседний блок.");
    }

    private static TradeCounterData counter(ServerLevel level, CompoundTag settings) {
        var link = settings.getCompound(LINK);
        if (!link.hasUUID("counter") || !link.getString("dimension").equals(level.dimension().location().toString())) return null;
        var counter = TradeCounter.find(level, BlockPos.of(link.getLong("pos")));
        return counter != null && counter.identity().equals(link.getUUID("counter")) ? counter : null;
    }

    static TradeCounterData placement(ServerPlayer player, ItemStack terminal, BlockPos npc, CompoundTag settings) {
        var selection = terminal.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        var counter = counter(player.serverLevel(), selection);
        if (counter == null || counter.merchant() != null
                || !((TradeCounter)counter.getBlockState().getBlock()).adjacent(counter.getBlockState(), counter.getBlockPos(), npc)) {
            notify(player, "Выберите свободный прилавок терминалом и поставьте торговца рядом на том же уровне");
            return null;
        }
        settings.put(LINK, selection.getCompound(LINK).copy());
        return counter;
    }

    static void release(ServerLevel level, StaffNpc npc) {
        var link = npc.settings().getCompound(LINK);
        if (!link.hasUUID("counter") || !link.getString("dimension").equals(level.dimension().location().toString())) return;
        var counter = TradeCounter.loadForRelease(level, BlockPos.of(link.getLong("pos")));
        if (counter != null && counter.identity().equals(link.getUUID("counter")) && npc.getUUID().equals(counter.merchant()))
            counter.configure(null, new CompoundTag());
    }

    static boolean setOffers(ServerPlayer player, StaffNpc npc, CompoundTag settings, CompoundTag input) {
        var counter = counter(player.serverLevel(), settings);
        if (counter == null || !npc.getUUID().equals(counter.merchant())) {
            notify(player, "Связанный прилавок недоступен");
            return false;
        }
        var normalized = new CompoundTag();
        normalized.putBoolean("buying", input.getBoolean("buying"));
        var registries = player.registryAccess();
        long maximum = EconomyManager.get(player.serverLevel()).accounts().maximum();
        for (int i = 0; i < SLOTS; i++) {
            String key = "slot" + i;
            if (!input.contains(key)) continue;
            var offer = Offer.load(input.getCompound(key), registries);
            if (offer == null || offer.price > maximum || !allowed(offer.item)) {
                notify(player, "Проверьте количество, цену и предмет в предложении " + (i + 1)
                        + ". Заполненные контейнеры запрещены.");
                return false;
            }
            normalized.put(key, offer.save(registries));
        }
        settings.put("trade", normalized);
        counter.configure(npc.getUUID(), normalized);
        return true;
    }

    static boolean allowed(ItemStack item) {
        var container = item.get(DataComponents.CONTAINER);
        var bundle = item.get(DataComponents.BUNDLE_CONTENTS);
        var legacy = item.get(DataComponents.BLOCK_ENTITY_DATA);
        if (container != null && container.nonEmptyItems().iterator().hasNext()
                || bundle != null && !bundle.isEmpty()
                || legacy != null && containsItems(legacy.copyTag())) return false;
        if (PackageItem.isPackage(item)) {
            var contents = PackageItem.getContents(item);
            for (int slot = 0; slot < contents.getSlots(); slot++) {
                if (!contents.getStackInSlot(slot).isEmpty()) return false;
            }
        }
        return true;
    }

    private static boolean containsItems(CompoundTag tag) {
        for (String key : tag.getAllKeys()) {
            Tag child = tag.get(key);
            if ((key.equalsIgnoreCase("items") || key.equalsIgnoreCase("inventory"))
                    && child instanceof CollectionTag<?> items && !items.isEmpty()) return true;
            if (child instanceof CompoundTag nested && containsItems(nested)) return true;
        }
        return false;
    }

    static boolean matches(ItemStack stack, Offer offer) {
        return stack.getCount() >= offer.count && ItemStack.isSameItemSameComponents(stack, offer.item);
    }

    static void trade(ServerPlayer player, InteractionHand hand, TradeCounterData counter, int slot) {
        ServerLevel level = player.serverLevel();
        UUID owner = counter.merchant();
        if (owner == null || !(level.getEntity(owner) instanceof StaffNpc npc)
                || !npc.isAlive() || !isMerchant(npc) || counter(level, npc.settings()) != counter) {
            notify(player, "Торговец сейчас недоступен");
            return;
        }
        var offer = counter.offer(slot);
        if (offer == null || !allowed(offer.item)) return;
        var accounts = EconomyManager.get(level).accounts();
        if (offer.price > accounts.maximum()) {
            notify(player, "Цена превышает серверный лимит сделки");
            return;
        }
        var wallet = new OwnerRef(OwnerRef.Kind.PLAYER, player.getUUID());

        if (counter.buying()) {
            ItemStack offered = player.getItemInHand(hand);
            if (!matches(offered, offer)) {
                notify(player, "Возьмите подходящий предмет в руку. Нужно: " + offer.count);
                return;
            }
            if (!accounts.canCredit(wallet, offer.price)) {
                notify(player, "На счёт нельзя зачислить эту сумму");
                return;
            }
            accounts.credit(wallet, offer.price);
            offered.shrink(offer.count);
        } else {
            if (accounts.balance(wallet) < offer.price) {
                notify(player, "На счёте недостаточно средств");
                return;
            }
            if (!fits(player.getInventory(), offer)) {
                notify(player, "В инвентаре нет места для партии");
                return;
            }
            if (!accounts.debit(wallet, offer.price)) return;
            player.getInventory().add(offer.item.copyWithCount(offer.count));
            accounts.dirty();
        }
        player.containerMenu.broadcastChanges();
        notify(player, (counter.buying() ? "Продано " : "Куплено ") + offer.count + " шт. за " + offer.price);
    }

    private static boolean fits(Inventory inventory, Offer offer) {
        int remaining = offer.count;
        for (ItemStack stack : inventory.items) {
            if (stack.isEmpty()) return true;
            if (ItemStack.isSameItemSameComponents(stack, offer.item))
                remaining -= Math.max(0, stack.getMaxStackSize() - stack.getCount());
            if (remaining <= 0) return true;
        }
        return false;
    }
}

