package com.example.examplemod.cargo;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.items.ItemStackHandler;

/** Counts work in the production admission checks. No real inventory or timing claims. */
public final class CargoProbeCheck {
    private CargoProbeCheck() {}

    public static void verify() {
        verifyBindings();
        int[] buckets=new int[10];
        for (int x=0;x<32;x++) for (int z=0;z<32;z++) {
            var pos=new BlockPos(x*64-960,72,z*64-960);
            int visits=0;
            for (int tick=0;tick<10;tick++) {
                if (CargoRouterBlockEntity.workPhase(pos)==tick) {
                    visits++;
                    buckets[tick]++;
                }
            }
            if (visits!=1) throw new AssertionError("Router skipped or processed twice");
        }
        int peak=Arrays.stream(buckets).max().orElseThrow();
        if (peak>200) throw new AssertionError("Synchronized routers " + Arrays.toString(buckets));

        var storage=new ItemStackHandler(4096) {
            int reads;
            @Override public ItemStack getStackInSlot(int slot) {
                reads++;
                return super.getStackInSlot(slot);
            }
        };
        storage.setStackInSlot(0,new ItemStack(Items.COPPER_INGOT,7));
        storage.setStackInSlot(4095,new ItemStack(Items.COPPER_INGOT,2));
        var types=List.of(new ItemStack(Items.COPPER_INGOT));
        for(int i=0;i<100;i++) CargoUnpackingObserver.beforeTransfer(storage,types,true);
        if (storage.reads!=0) throw new AssertionError("Probe performed a redundant evidence scan");
        long[] before=CargoUnpackingObserver.beforeTransfer(storage,types,false);
        if (storage.reads!=4096 || before.length!=1 || before[0]!=9) throw new AssertionError("Incomplete real transfer proof");
        System.out.println("PASS: 1024 routers per 10 ticks, peak "+peak+" per tick, "
                +"0 extra evidence reads for 100 simulated insertions, 4096 on a real handoff");
    }

    private static void verifyBindings() {
        var points=new CargoPointRegistry();
        UUID owner=UUID.randomUUID();
        for(int i=0;i<1024;i++) {
            UUID point=points.create(owner,"Terminal "+i).id();
            var ref=new CargoPointRegistry.RouterRef(Level.OVERWORLD.location(),new BlockPos(i*16,70,-200),new UUID(5,i));
            if (!points.bind(owner,point,ref)) throw new AssertionError("Point not bound");
        }
        var restored=CargoPointRegistry.load(points.save(new CompoundTag(),null),null);
        for (var point:restored.points()) {
            var ref=point.routers().iterator().next();
            if (!restored.pointForRouter(ref).orElseThrow().equals(point)) throw new AssertionError("Binding lost on load");
        }
        var original=restored.points().getFirst();
        var ref=original.routers().iterator().next();
        var replacement=new CargoPointRegistry.RouterRef(ref.dimension(),ref.pos(),UUID.randomUUID());
        var moved=new CargoPointRegistry.RouterRef(Level.NETHER.location(),ref.pos(),ref.instanceId());
        var remote=new CargoPointRegistry.RouterRef(Level.NETHER.location(),ref.pos(),UUID.randomUUID());
        UUID next=restored.create(owner,"New terminal").id();
        if (restored.pointForRouter(replacement).isPresent() || restored.pointForRouter(moved).isPresent()
                || restored.bind(owner,next,replacement) || restored.bind(owner,next,moved))
            throw new AssertionError("A replacement or relocated block must not inherit a binding");
        if (!restored.bind(owner,next,remote) || restored.unbind(UUID.randomUUID(),ref)
                || !restored.unbind(owner,ref) || !restored.bind(owner,next,replacement))
            throw new AssertionError("Authorized rebind failed");
        if (!restored.delete(owner,next) || restored.pointForRouter(replacement).isPresent()
                || !restored.bind(owner,original.id(),replacement) || !restored.bind(owner,original.id(),moved))
            throw new AssertionError("Both dimensions, locations and instances must be released");
        System.out.println("PASS: 1024 indexed router bindings after restart, relocation, replacement and rebind");
    }
}
