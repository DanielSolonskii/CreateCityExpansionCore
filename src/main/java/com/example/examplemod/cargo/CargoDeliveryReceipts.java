package com.example.examplemod.cargo;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Durable idempotent receipts, not orders or balances. Recorded only by verified native unpack observation. */
public final class CargoDeliveryReceipts extends SavedData {
    public static final String DATA_NAME = "ccec_cargo_delivery_receipts";
    public record Receipt(UUID parcelId, UUID finalPoint, ResourceLocation dimension, BlockPos inventory,
                          BlockPos packager, long gameTime) {
        public Receipt {
            Objects.requireNonNull(parcelId); Objects.requireNonNull(finalPoint); Objects.requireNonNull(dimension);
            inventory = Objects.requireNonNull(inventory).immutable(); packager = Objects.requireNonNull(packager).immutable();
        }
    }
    private final Map<UUID, CompoundTag> pickup = new HashMap<>();
    private final Map<UUID, Receipt> receipts = new HashMap<>();
    private CompoundTag unreadable;
    private boolean unreadableFile;

    public boolean available() { return unreadable == null; }
    public boolean mayTransfer(UUID parcel) { return available() && !receipts.containsKey(parcel); }
    public static CargoDeliveryReceipts get(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Cargo receipts require server thread");
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(() -> afterMissingRead(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                        .resolve("data").resolve(DATA_NAME + ".dat")), CargoDeliveryReceipts::loadForStorage, null), DATA_NAME);
    }
    static CargoDeliveryReceipts afterMissingRead(java.nio.file.Path file) {
        var result = new CargoDeliveryReceipts();
        // Vanilla can invoke the factory after an I/O error, as well as on a new world.
        if (!java.nio.file.Files.notExists(file)) {
            result.unreadableFile = true;
            result.unreadable = new CompoundTag();
            com.mojang.logging.LogUtils.getLogger().error("Cargo receipt file could not be read: {}", file);
        }
        return result;
    }
    static CargoDeliveryReceipts loadForStorage(CompoundTag root, HolderLookup.Provider lookup) {
        try {
            return load(root, lookup);
        } catch (RuntimeException invalid) {
            var retained = new CargoDeliveryReceipts();
            retained.unreadable = root.copy();
            com.mojang.logging.LogUtils.getLogger().error("Cargo receipt register unavailable; original data retained", invalid);
            return retained;
        }
    }
    public static Optional<Receipt> find(MinecraftServer server, UUID parcel) { return get(server).receipt(parcel); }
    public Optional<Receipt> receipt(UUID parcel) { return Optional.ofNullable(receipts.get(Objects.requireNonNull(parcel))); }
    boolean record(Receipt receipt) {
        if (!available() || receipts.putIfAbsent(receipt.parcelId(), receipt) != null) return false;
        setDirty(); return true;
    }
    boolean acceptPickup(Receipt receipt, UUID buyer, UUID order, ItemStack box,
                         HolderLookup.Provider lookup) {
        if (!mayTransfer(receipt.parcelId())) return false;
        var entry = new CompoundTag();
        entry.putUUID("Buyer", buyer);
        entry.putUUID("Order", order);
        var contents = com.simibubi.create.content.logistics.box.PackageItem.getContents(box);
        var items = new ListTag();
        for (int slot = 0; slot < contents.getSlots(); slot++) {
            var stack = contents.getStackInSlot(slot);
            if (!stack.isEmpty()) items.add(stack.save(lookup));
        }
        if (items.isEmpty()) return false;
        entry.put("Items", items);
        pickup.put(receipt.parcelId(), entry);
        return record(receipt);
    }

    public boolean hasWaiting(ResourceLocation dimension, BlockPos pos, boolean atPackager) {
        if (!available()) return true;
        return pickup.keySet().stream().map(receipts::get).anyMatch(receipt -> receipt != null
                && receipt.dimension().equals(dimension)
                && (atPackager ? receipt.packager() : receipt.inventory()).equals(pos));
    }
    public static boolean atCounter(ServerPlayer player, BlockPos pos) {
        return player.canInteractWithBlock(pos, 0)
                && player.serverLevel().hasChunkAt(pos)
                && player.serverLevel().getBlockState(pos).is(CargoBlocks.PICKUP.get());
    }

    /** One pass per buyer view, also includes partially collected orders. */
    public java.util.Set<UUID> waitingOrders(UUID buyer) {
        var orders = new java.util.HashSet<UUID>();
        if (available()) for (var entry : pickup.values())
            if (buyer.equals(entry.getUUID("Buyer"))) orders.add(entry.getUUID("Order"));
        return orders;
    }

    /** The counter and its delayed notifications must count the same remaining item stacks. */
    public static int parcelUnits(ListTag items) {
        int units = 0;
        for (int i = 0; i < items.size(); i++) {
            var item = items.getCompound(i);
            // ItemStack's codec omits the default count of one.
            if (!item.getString("id").isBlank()) units += item.contains("count", Tag.TAG_ANY_NUMERIC) ? item.getInt("count") : 1;
        }
        return units;
    }

    public int waitingUnits(UUID buyer, UUID shipment) {
        return available() ? waitingUnits(pickup.values(), buyer, shipment) : 0;
    }

    static int waitingUnits(Iterable<CompoundTag> parcels, UUID buyer, UUID shipment) {
        int units = 0;
        for (var entry : parcels) {
            if (!buyer.equals(entry.getUUID("Buyer")) || !shipment.equals(entry.getUUID("Order"))) continue;
            // An unfinished transfer may already have reached the player's inventory.
            if (!entry.hasUUID("ClaimToken")) units += parcelUnits(entry.getList("Items", Tag.TAG_COMPOUND));
        }
        return units;
    }

    public static CompoundTag pickupView(ServerPlayer buyer, BlockPos pos, boolean open) {
        var result = new CompoundTag();
        var rows = new ListTag();
        result.putString("Section", "pickup");
        result.putLong("Pos", pos.asLong());
        result.putBoolean("Open", open);
        result.put("Rows", rows);
        if (!atCounter(buyer, pos)) return result;
        var store = get(buyer.getServer());
        if (!store.available()) {
            result.putString("Result", "cargo_receipts_unavailable");
            return result;
        }
        result.putInt("Incoming", com.example.examplemod.cargo.center.CargoShipmentRegistry.get(buyer.getServer())
                .incomingAt(buyer.getUUID(), buyer.serverLevel().dimension().location(), pos));
        for (var entry : store.pickup.entrySet()) {
            if (!store.canClaim(buyer, pos, entry.getKey(), entry.getValue())) continue;
            var items = entry.getValue().getList("Items", Tag.TAG_COMPOUND);
            if (items.isEmpty()) continue;
            var row = new CompoundTag();
            row.putUUID("Parcel", entry.getKey());
            row.putUUID("Order", entry.getValue().getUUID("Order"));
            row.put("Items", items.copy());
            rows.add(row);
            if (rows.size() == 24) break;
        }
        if (!rows.isEmpty()) com.example.examplemod.cargo.center.MasterStore.linkPickupOrders(buyer, rows);
        return result;
    }

    private boolean canClaim(ServerPlayer buyer, BlockPos pos, UUID id, CompoundTag entry) {
        var receipt = receipts.get(id);
        return receipt != null && receipt.inventory().equals(pos)
                && receipt.dimension().equals(buyer.serverLevel().dimension().location())
                && buyer.getUUID().equals(entry.getUUID("Buyer"));
    }

    public boolean claim(ServerPlayer buyer, BlockPos pos, UUID id) {
        var entry = pickup.get(id);
        if (entry == null || !atCounter(buyer, pos) || !canClaim(buyer, pos, id, entry)) return false;
        if (entry.hasUUID("ClaimToken")) return finishClaim(buyer, id, entry);
        var remainder = new ListTag();
        boolean changed = false;
        var inventory = buyer.getInventory();
        var slots = new java.util.ArrayList<ItemStack>(36);
        for (int slot = 0; slot < 36; slot++) slots.add(inventory.getItem(slot).copy());
        for (var item : entry.getList("Items", Tag.TAG_COMPOUND)) {
            var stack = ItemStack.parseOptional(buyer.registryAccess(), (CompoundTag)item);
            int count = stack.getCount();
            for (int slot = 0; slot < 36 && !stack.isEmpty(); slot++) {
                var present = slots.get(slot);
                if (present.isEmpty() || !ItemStack.isSameItemSameComponents(present, stack)) continue;
                int moved = Math.min(stack.getCount(), Math.max(0, present.getMaxStackSize() - present.getCount()));
                present.grow(moved);
                stack.shrink(moved);
            }
            for (int slot = 0; slot < 36 && !stack.isEmpty(); slot++) {
                if (slots.get(slot).isEmpty()) slots.set(slot, stack.split(stack.getMaxStackSize()));
            }
            changed |= stack.getCount() != count;
            if (!stack.isEmpty()) remainder.add(stack.save(buyer.registryAccess()));
        }
        if (!changed) return false;
        UUID token = UUID.randomUUID();
        entry.putUUID("ClaimToken", token);
        entry.put("ClaimRemainder", remainder);
        setDirty();
        try {
            CargoCheckpoint.write(buyer.getServer(), DATA_NAME, this);
        } catch (java.io.IOException failed) {
            entry.remove("ClaimToken");
            entry.remove("ClaimRemainder");
            throw new IllegalStateException("cargo_receipts_unavailable", failed);
        }
        for (int slot = 0; slot < 36; slot++) inventory.setItem(slot, slots.get(slot));
        inventory.setChanged();
        CargoCheckpoint.playerProofs(buyer).putBoolean(token.toString(), true);
        return finishClaim(buyer, id, entry);
    }

    private boolean finishClaim(ServerPlayer buyer, UUID id, CompoundTag entry) {
        UUID token = entry.getUUID("ClaimToken");
        if (!CargoCheckpoint.playerProofs(buyer).getBoolean(token.toString()))
            throw new IllegalStateException("cargo_claim_uncertain");
        try {
            CargoCheckpoint.savePlayerProof(buyer, token);
            var next = entry.copy();
            var remainder = next.getList("ClaimRemainder", Tag.TAG_COMPOUND);
            next.remove("ClaimToken");
            next.remove("ClaimRemainder");
            if (remainder.isEmpty()) pickup.remove(id);
            else { next.put("Items", remainder); pickup.put(id, next); }
            setDirty();
            CargoCheckpoint.write(buyer.getServer(), DATA_NAME, this);
        } catch (java.io.IOException failed) {
            pickup.put(id, entry);
            setDirty();
            throw new IllegalStateException("cargo_claim_uncertain", failed);
        }
        CargoCheckpoint.playerProofs(buyer).remove(token.toString());
        return true;
    }
    public static CargoDeliveryReceipts load(CompoundTag root, HolderLookup.Provider lookup) {
        if (root.getInt("Version") != 1) throw new IllegalArgumentException("Unsupported cargo receipt version");
        if (!(root.get("Receipts") instanceof ListTag entries)
                || !entries.isEmpty() && entries.getElementType() != Tag.TAG_COMPOUND)
            throw new IllegalArgumentException("Invalid cargo receipt list");
        CargoDeliveryReceipts data = new CargoDeliveryReceipts();
        for (Tag raw : root.getList("Receipts", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("Dimension"));
            if (!tag.hasUUID("Parcel") || !tag.hasUUID("Final") || dimension == null
                    || !tag.contains("Inventory", Tag.TAG_LONG) || !tag.contains("Packager", Tag.TAG_LONG))
                throw new IllegalArgumentException("Invalid cargo receipt");
            Receipt receipt = new Receipt(tag.getUUID("Parcel"), tag.getUUID("Final"), dimension,
                    BlockPos.of(tag.getLong("Inventory")), BlockPos.of(tag.getLong("Packager")), tag.getLong("Time"));
            if (!data.record(receipt)) throw new IllegalArgumentException("Duplicate cargo receipt UUID");
            if (tag.contains("Pickup")) {
                var claim = tag.getCompound("Pickup");
                var items = claim.getList("Items", Tag.TAG_COMPOUND);
                if (!claim.hasUUID("Buyer") || !claim.hasUUID("Order") || items.isEmpty()
                        || items.stream().map(CompoundTag.class::cast).anyMatch(item -> ItemStack.parseOptional(lookup,item).isEmpty()))
                    throw new IllegalArgumentException("Invalid cargo pickup contents");
                if (claim.contains("ClaimToken") || claim.contains("ClaimRemainder")) {
                    if (!claim.hasUUID("ClaimToken") || !(claim.get("ClaimRemainder") instanceof ListTag rest)
                            || !rest.isEmpty() && (rest.getElementType() != Tag.TAG_COMPOUND || rest.stream()
                            .map(CompoundTag.class::cast).anyMatch(item -> ItemStack.parseOptional(lookup,item).isEmpty())))
                        throw new IllegalArgumentException("Invalid pending cargo transfer");
                }
                data.pickup.put(receipt.parcelId(), claim.copy());
            }
        }
        data.setDirty(false); return data;
    }
    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        if (unreadableFile) throw new IllegalStateException("Cannot replace unreadable cargo receipt file");
        if (!available()) return unreadable.copy();
        root.putInt("Version", 1); ListTag entries = new ListTag();
        receipts.values().stream().sorted(Comparator.comparing(Receipt::parcelId)).forEach(receipt -> {
            CompoundTag tag = new CompoundTag(); tag.putUUID("Parcel", receipt.parcelId()); tag.putUUID("Final", receipt.finalPoint());
            tag.putString("Dimension", receipt.dimension().toString()); tag.putLong("Inventory", receipt.inventory().asLong());
            tag.putLong("Packager", receipt.packager().asLong()); tag.putLong("Time", receipt.gameTime()); if (pickup.containsKey(receipt.parcelId())) tag.put("Pickup", pickup.get(receipt.parcelId()).copy()); entries.add(tag);
        });
        root.put("Receipts", entries); return root;
    }
}
