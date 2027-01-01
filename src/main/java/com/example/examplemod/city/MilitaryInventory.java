package com.example.examplemod.city;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import java.util.*;

import static com.example.examplemod.city.ReputationRules.*;

/** Reads saved stacks without instantiating block entities, resolving loot tables or loading chunks. */
final class MilitaryInventory {
    static final class Total {
        long count;
        double points;

        void add(Cause cause,long units) {
            if (cause==null || units<=0) return;
            count+=units;
            points+=cost(cause)*units;
        }
    }

    private final HolderLookup.Provider registries;
    private final Map<String,Optional<Cause>> blockCosts=new HashMap<>();

    MilitaryInventory(HolderLookup.Provider registries) {
        this.registries=registries;
    }

    void player(CompoundTag player,Total total) {
        for (String key:List.of("Inventory","EnderItems","neoforge:attachments","ForgeCaps","Curios"))
            visit(player.get(key),total);
    }

    // Some mods serialize recipe previews, ghost slots, client render caches and filters as real stacks.
    private static boolean virtual(String key) {
        String name=key.toLowerCase(Locale.ROOT);
        return name.contains("filter") || name.contains("ghost") || name.contains("preview")
                || name.contains("recipe") || name.contains("render") || name.contains("display")
                || name.equals("resultslot") || name.equals("lastoutput") || name.equals("offers")
                || name.equals("blockstate") || name.equals("block_state") || name.equals("blockstatetag");
    }

    private void visit(Tag value,Total total) {
        if (value instanceof ListTag list) {
            if (list.getElementType()==Tag.TAG_COMPOUND || list.getElementType()==Tag.TAG_LIST)
                for (Tag child:list) visit(child,total);
        } else if (value instanceof CompoundTag tag) {
            if (tag.contains("id",Tag.TAG_STRING) && (tag.contains("count",Tag.TAG_ANY_NUMERIC)
                    || tag.contains("Count",Tag.TAG_ANY_NUMERIC))) {
                long count=tag.contains("count")?tag.getLong("count"):tag.getLong("Count");
                var id=ResourceLocation.tryParse(tag.getString("id"));
                if (id!=null && count>0) {
                    var item=BuiltInRegistries.ITEM.get(id);
                    if (item!=Items.AIR) {
                        var stack=item==Items.FIREWORK_ROCKET
                                ?ItemStack.parse(registries,tag).orElse(ItemStack.EMPTY):new ItemStack(item);
                        if (!stack.isEmpty()) total.add(ReputationProduction.classify(stack),count);
                    }
                }
            }
            if (tag.getString("id").equals("tfmg:napalm") && tag.contains("amount"))
                total.points+=cost(Cause.NAPALM)*tag.getInt("amount")/1000d;
            for (String key:tag.getAllKeys()) {
                var child=tag.get(key);
                if ((child instanceof CompoundTag || child instanceof ListTag) && !virtual(key)) visit(child,total);
            }
        }
    }

    private Optional<Cause> block(String name) {
        var key=ResourceLocation.tryParse(name);
        if (key==null) return Optional.empty();
        Block block=BuiltInRegistries.BLOCK.get(key);
        if (block.asItem()==Items.AIR) return Optional.empty();
        return Optional.ofNullable(ReputationProduction.classify(new ItemStack(block)));
    }

    // Persisted 1.21 palettes are local even when a live section uses global registry ids.
    // The low 8 bits of the packed index are x + 16*z. Skip all ordinary terrain palettes.
    void chunk(CompoundTag chunk,Total[] owners) {
        for (Tag entry:chunk.getList("sections",Tag.TAG_COMPOUND)) {
            var states=((CompoundTag)entry).getCompound("block_states");
            var palette=states.getList("palette",Tag.TAG_COMPOUND);
            Cause[] costs=new Cause[palette.size()];
            boolean relevant=false;
            for (int i=0;i<costs.length;i++) {
                String name=palette.getCompound(i).getString("Name");
                costs[i]=blockCosts.computeIfAbsent(name,this::block).orElse(null);
                relevant|=costs[i]!=null;
            }
            if (!relevant) continue;
            if (costs.length==1) {
                for (var owner:owners) if (owner!=null) owner.add(costs[0],16);
                continue;
            }
            var data=new SimpleBitStorage(Math.max(4,Mth.ceillog2(costs.length)),4096,states.getLongArray("data"));
            for (int i=0;i<4096;i++) {
                var owner=owners[i&255];
                if (owner!=null) owner.add(costs[data.get(i)],1);
            }
        }
        for (Tag entry:chunk.getList("block_entities",Tag.TAG_COMPOUND)) {
            var block=(CompoundTag)entry;
            var owner=owners[(block.getInt("x")&15) | ((block.getInt("z")&15)<<4)];
            if (owner!=null) visit(block,owner);
        }
    }

    void entities(CompoundTag chunk,Total[] owners) {
        for (Tag entry:chunk.getList("Entities",Tag.TAG_COMPOUND)) {
            var entity=(CompoundTag)entry;
            var pos=entity.getList("Pos",Tag.TAG_DOUBLE);
            if (pos.size()!=3) continue;
            int x=Mth.floor(pos.getDouble(0)), z=Mth.floor(pos.getDouble(2));
            var owner=owners[(x&15) | ((z&15)<<4)];
            if (owner==null) continue;
            // Do not count naturally spawned mobs' weapons or trades as city property.
            if (entity.contains("Health") && !entity.getString("id").equals("minecraft:armor_stand")) {
                visit(entity.get("Items"),owner);
                continue;
            }
            visit(entity,owner);
        }
    }
}
