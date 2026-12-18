package com.example.examplemod.cargo;

import com.simibubi.create.api.packager.unpacking.UnpackingHandler;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Observes exactly one native unpack call. Does not insert, extract, retry or unpack any goods itself. */
public final class CargoUnpackingObserver {
    private static final int MAX_SLOTS = 4096;
    private record Observation(ServerLevel level, BlockEntity target, IItemHandler inventory, int slots,
                               UUID parcel, UUID finalPoint, List<ItemStack> types, long[] expected, long[] before) {}
    private CargoUnpackingObserver() {}

    public static boolean unpack(UnpackingHandler nativeHandler, Level level, BlockPos target, BlockState state, Direction side,
                                 List<ItemStack> items, PackageOrderWithCrafts context, boolean simulate, ItemStack box, BlockPos packager) {
        com.example.examplemod.cargo.center.CargoShipmentRegistry registry = null;
        com.example.examplemod.cargo.center.CargoShipmentRegistry.Shipment orderShipment = null;
        UUID parcel = null;
        Observation proof = null;
        if (level instanceof ServerLevel server) {
            try {
                parcel = CargoParcelIdentity.id(box).orElse(null);
            } catch (IllegalArgumentException malformed) {
                return false;
            }
            String label = PackageItem.getAddress(box);
            var address = CargoAddress.parse(label).orElse(null);
            boolean counter = state.is(CargoBlocks.PICKUP.get());
            if (parcel != null || counter || CargoAddress.reserved(label)) {
                if (address == null && CargoAddress.reserved(label)) return false;
                registry = com.example.examplemod.cargo.center.CargoShipmentRegistry.get(server.getServer());
                var receipts = CargoDeliveryReceipts.get(server.getServer());
                if (!receipts.available() || parcel != null && (!receipts.mayTransfer(parcel) || registry.recoveredParcel(parcel)))
                    return false;
                orderShipment = parcel == null ? null : registry.forParcel(parcel).orElse(null);
                if (counter || orderShipment != null && orderShipment.pickup()) {
                    if (!counter || orderShipment == null || !registry.pickupArrival(server.getServer(), orderShipment,
                            parcel, box, server.dimension().location(), target, packager)) return false;
                    if (simulate) return true;
                    try {
                        registry.beforeUnpack(server.getServer(), orderShipment, parcel);
                        boolean accepted = receipts.acceptPickup(new CargoDeliveryReceipts.Receipt(parcel, orderShipment.finalPoint(),
                                server.dimension().location(), target, packager, server.getGameTime()), orderShipment.creator(),
                                orderShipment.id(), box, server.registryAccess());
                        if (accepted) CargoCheckpoint.write(server.getServer(), CargoDeliveryReceipts.DATA_NAME, receipts);
                        registry.unpackResolved(orderShipment, parcel);
                        return accepted;
                    } catch (java.io.IOException failure) {
                        registry.unpackUnconfirmed(orderShipment, parcel);
                        com.mojang.logging.LogUtils.getLogger().error("Cannot persist pickup parcel {}", parcel, failure);
                        return false;
                    }
                }
                if (orderShipment != null || address != null && address.shipment() != null) {
                    if (orderShipment == null || nativeHandler != UnpackingHandler.DEFAULT
                            || !registry.acceptsDelivery(server.getServer(), orderShipment, parcel, box,
                                    server.dimension().location(), target, packager)) return false;
                }
                if (nativeHandler == UnpackingHandler.DEFAULT && (orderShipment != null || !simulate)) {
                    try {
                        proof = begin(level, target, state, side, items, box, simulate);
                    } catch (RuntimeException unsupported) {
                        if (orderShipment != null) return false;
                    }
                }
                if (orderShipment != null && proof == null) return false;
            }
        }
        boolean moved;
        if (orderShipment != null && !simulate) {
            try {
                registry.beforeUnpack(proof.level().getServer(), orderShipment, parcel);
            } catch (java.io.IOException failed) {
                registry.unpackResolved(orderShipment, parcel);
                CargoInsertAttempt.checkpointRefused();
                com.mojang.logging.LogUtils.getLogger().error("Cargo checkpoint refused before unpacking parcel {}", parcel, failed);
                return false;
            }
        }
        try {
            moved = nativeHandler.unpack(level, target, state, side, items, context, simulate);
        } catch (RuntimeException failure) {
            if (orderShipment == null) throw failure;
            if (!simulate) registry.unpackUnconfirmed(orderShipment, parcel);
            com.mojang.logging.LogUtils.getLogger().error("Create could not unpack cargo parcel {}", parcel, failure);
            return false;
        }
        if (moved && !simulate && proof != null) {
            boolean confirmed = false;
            try {
                confirmed = finish(proof, target, packager, orderShipment != null);
            } catch (RuntimeException failure) {
                com.mojang.logging.LogUtils.getLogger().error("Could not verify cargo receipt {}", parcel, failure);
            }
            if (confirmed && orderShipment != null) {
                try {
                    CargoCheckpoint.write(proof.level().getServer(), CargoDeliveryReceipts.DATA_NAME,
                            CargoDeliveryReceipts.get(proof.level().getServer()));
                } catch (java.io.IOException failed) {
                    confirmed = false;
                    com.mojang.logging.LogUtils.getLogger().error("Cannot persist receipt {}", parcel, failed);
                }
            }
            if (orderShipment != null) {
                if (confirmed) registry.unpackResolved(orderShipment, parcel);
                else registry.unpackUnconfirmed(orderShipment, parcel);
            }
        } else if (!moved && !simulate && orderShipment != null) {
            boolean unchanged = false;
            try {
                unchanged = proof.level().getBlockEntity(target) == proof.target() && !proof.target().isRemoved()
                        && proof.inventory().getSlots() == proof.slots()
                        && java.util.Arrays.equals(proof.before(), totals(proof.inventory(), proof.types()));
            } catch (RuntimeException failure) {
                com.mojang.logging.LogUtils.getLogger().error("Cannot check refused cargo parcel {}", parcel, failure);
            }
            if (unchanged) registry.unpackResolved(orderShipment, parcel);
            else registry.unpackUnconfirmed(orderShipment, parcel);
        }
        return moved;
    }

    private static Observation begin(Level level, BlockPos pos, BlockState state, Direction side, List<ItemStack> items, ItemStack box, boolean simulate) {
        if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread() || box.getCount() != 1 || !PackageItem.isPackage(box)
                || !level.hasChunkAt(pos) || items.isEmpty() || items.size() > 9) return null;
        UUID parcel = CargoParcelIdentity.id(box).orElse(null);
        var address = PackageItem.getAddress(box);
        var route = CargoAddress.parse(address).orElse(null);
        var journey = CargoTransshipment.read(box.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag());
        if (parcel == null || route == null || journey == null || !journey.arrived()
                || !journey.finalPoint().equals(route.finalPoint()) || CargoPointRegistry.find(server.getServer(), route.finalPoint()).isEmpty()
                || CargoDeliveryReceipts.find(server.getServer(), parcel).isPresent()) return null;
        IItemHandler inventory = receivingHandler(server, pos, state, side);
        if (inventory == null) return null;
        BlockEntity target = level.getBlockEntity(pos);
        List<ItemStack> types = new ArrayList<>(); List<Long> amounts = new ArrayList<>();
        for (ItemStack item : items) {
            if (item.isEmpty()) continue;
            int type = -1;
            for (int i = 0; i < types.size(); i++) if (ItemStack.isSameItemSameComponents(types.get(i), item)) { type = i; break; }
            if (type < 0) { types.add(item.copyWithCount(1)); amounts.add((long) item.getCount()); }
            else amounts.set(type, Math.addExact(amounts.get(type), item.getCount()));
        }
        if (types.isEmpty()) return null;
        return new Observation(server, target, inventory, inventory.getSlots(), parcel, route.finalPoint(), types,
                amounts.stream().mapToLong(Long::longValue).toArray(), beforeTransfer(inventory,types,simulate));
    }

    // Create may probe a full vault many times. Only a real transfer needs before/after evidence.
    static long[] beforeTransfer(IItemHandler inventory, List<ItemStack> types, boolean simulate) {
        return simulate ? new long[0] : totals(inventory, types);
    }

    public static IItemHandler receivingHandler(ServerLevel level, BlockPos pos, BlockState state, Direction side) {
        if (!level.hasChunkAt(pos)) return null;
        var unpacker = UnpackingHandler.REGISTRY.get(state);
        if (unpacker != null && unpacker != UnpackingHandler.DEFAULT) return null;
        BlockEntity target = level.getBlockEntity(pos);
        if (target == null || target.isRemoved() || !(target.getClass() == ChestBlockEntity.class
                || target.getClass() == BarrelBlockEntity.class || target.getClass() == ItemVaultBlockEntity.class)) return null;
        var handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, state, target, side);
        return handler != null && handler.getSlots() > 0 && handler.getSlots() <= MAX_SLOTS ? handler : null;
    }

    private static long[] totals(IItemHandler inventory, List<ItemStack> types) {
        long[] counts = new long[types.size()];
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            for (int i = 0; i < types.size(); i++) if (ItemStack.isSameItemSameComponents(types.get(i), stack))
                counts[i] = Math.addExact(counts[i], stack.getCount());
        }
        return counts;
    }
    private static boolean finish(Observation proof, BlockPos target, BlockPos packager, boolean financialOrder) {
        if (!proof.level().hasChunkAt(target) || proof.level().getBlockEntity(target) != proof.target()
                || proof.target().isRemoved() || proof.inventory().getSlots() != proof.slots()) return false;
        if (!CargoUnpackingEvidence.complete(false, true, proof.expected(), proof.before(), totals(proof.inventory(), proof.types()))) return false;
        if (financialOrder) {
            // A double chest or a Create vault can span chunks. Persist the receiving dimension
            // while the saved parcel intent still prevents a second native insertion.
            if (proof.level().noSave) return false;
            proof.level().getChunkSource().save(true);
            net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        }
        return CargoDeliveryReceipts.get(proof.level().getServer()).record(new CargoDeliveryReceipts.Receipt(proof.parcel(),
                proof.finalPoint(), proof.level().dimension().location(), target, packager, proof.level().getGameTime()));
    }
}
