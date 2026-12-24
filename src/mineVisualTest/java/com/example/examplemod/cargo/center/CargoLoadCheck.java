package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.CargoProbeCheck;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Fixed-size workload: a large old ledger must not enter the active shipping loop. */
public final class CargoLoadCheck {
    private static void require(boolean value,String reason) {
        if (!value) throw new AssertionError(reason);
    }

    public static void main(String[] args) throws Exception {
        if (net.neoforged.fml.loading.LoadingModList.get()==null) {
            net.neoforged.fml.loading.LoadingModList.of(List.of(),List.of(),List.of(),List.of(),Map.of());
        }
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        CargoProbeCheck.verify();
        var lookup=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var location=new CargoInfrastructure.Location(Level.OVERWORLD.location(),BlockPos.ZERO);
        var root=new CompoundTag();
        root.putInt("Version",3);
        var rows=new ListTag();
        root.put("Entries",rows);
        var owner=OwnerRef.player(UUID.randomUUID());
        var type=new ItemStack(Items.COPPER_INGOT);
        for (int i=0;i<4100;i++) {
            var entry=new CompoundTag();
            entry.putUUID("Id",new UUID(0,i));
            entry.putUUID("Creator",owner.id());
            entry.put("Owner",owner.save());
            entry.putUUID("SourceWarehouse",new UUID(1,i));
            entry.putUUID("DestinationWarehouse",new UUID(2,i));
            entry.putUUID("Source",new UUID(3,i));
            entry.putUUID("Final",new UUID(4,i));
            entry.put("Receiver",location.save());
            entry.put("Inventory",location.save());
            entry.put("Item",type.save(lookup));
            entry.putInt("Quantity",1);
            entry.putString("Stage",switch (i) {
                case 4096 -> "REQUESTED";
                case 4097 -> "BLOCKED";
                case 4098 -> "FAILED";
                case 4099 -> "IN_TRANSIT";
                default -> i%2==0 ? "COMPLETED" : "CANCELLED";
            });
            rows.add(entry);
        }
        com.example.examplemod.city.SnapshotPersistenceCheck.run(lookup, rows.getCompound(4099).copy());
        var registry=CargoShipmentRegistry.load(root,lookup);
        require(registry.active().size()==4 && registry.all().size()==4100,"historical ledger remains accessible");
        require(!registry.inUse("warehouse",new UUID(1,1111)),"finished order does not lock the source");
        require(registry.active().stream().allMatch(shipment->shipment.matchesItem(type)),"stock matching");
        for(int i=4096;i<4100;i++) require(registry.inUse("warehouse",new UUID(1,i)),"unsettled warehouse lock");
        registry.cancelled(new UUID(0,4096));
        require(!registry.inUse("warehouse",new UUID(1,4096)) && registry.active().size()==3,"release after cancellation");
        var restored=CargoShipmentRegistry.load(registry.save(new CompoundTag(),lookup),lookup);
        require(restored.all().size()==4100 && restored.active().size()==3,"rebuild active queue after restart");
        require(restored.active().stream().allMatch(shipment->ShipmentLocks.active(shipment.stage())),"only active stages");
        System.out.println("PASS: stock and route scans visit 4 active shipments instead of 4100, 3 after cancellation and restart");
    }
}
