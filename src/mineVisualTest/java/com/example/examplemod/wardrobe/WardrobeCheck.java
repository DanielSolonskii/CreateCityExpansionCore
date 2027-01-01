package com.example.examplemod.wardrobe;

import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import com.example.examplemod.wardrobe.WardrobeStyle.Entry;
import com.example.examplemod.wardrobe.WardrobeStyle.Slot;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;

/** Regression for offline alpha visitors, boundary logins and changing outfits after alpha. */
public final class WardrobeCheck {
    public static void main(String[] args) throws Exception {
        for (var handler : java.util.List.of(WardrobeServer.class, WardrobeNetwork.class)) {
            var subscriber = handler.getAnnotation(net.neoforged.fml.common.EventBusSubscriber.class);
            check(subscriber != null && java.util.Arrays.equals(subscriber.value(),
                    new net.neoforged.api.distmarker.Dist[]{net.neoforged.api.distmarker.Dist.CLIENT}),
                    "No free wardrobe on a dedicated server: " + handler.getSimpleName());
        }
        for (var handler : java.util.List.of(com.example.examplemod.shop.RrNetwork.class,
                com.example.examplemod.shop.RrNetwork.Events.class)) {
            var subscriber = handler.getAnnotation(net.neoforged.fml.common.EventBusSubscriber.class);
            check(subscriber != null && java.util.Arrays.asList(subscriber.value())
                    .contains(net.neoforged.api.distmarker.Dist.DEDICATED_SERVER),
                    "Dedicated server must support RR: " + handler.getSimpleName());
        }
        var old = UUID.randomUUID();
        var boundary = UUID.randomUUID();
        var later = UUID.randomUUID();
        var folder = Files.createTempDirectory("ccec-wardrobe-history");
        var save = folder.resolve(old + ".dat");
        var stats = folder.resolve(old + ".json");
        try {
            Files.createFile(save);
            Files.createFile(stats);
            Files.setLastModifiedTime(save, FileTime.fromMillis(2000));
            Files.setLastModifiedTime(stats, FileTime.fromMillis(1000));
            var data = new WardrobeData();
            WardrobeServer.importVisits(data, folder, ".json");
            WardrobeServer.importVisits(data, folder, ".dat");
            data.visit(boundary, 1500);
            data.visit(later, 1600);
            check(data.equip(old,true) && data.equip(later,true), "Open alpha");
            data.setAlphaEnd(1500);
            check(data.owns(old) && !data.owns(boundary) && !data.owns(later), "Strict boundary");
            check(!data.wearing(later) && !data.equip(later,true), "Locked equip");
            data.historyImported = true;
            var restored = WardrobeData.load(data.save(new CompoundTag(), null), null);
            check(restored.historyImported && restored.alphaEnd() == 1500 && restored.wearing(old), "Restart");
            check(!restored.reward(old,719999,2), "Below both thresholds");
            check(!restored.applyOutfit(old,7), "Reject a mixed locked outfit atomically");
            check(restored.reward(old,720000,2) && restored.applyOutfit(old,3), "Ten cumulative hours");
            check(restored.reward(old,0,3) && restored.applyOutfit(old,7), "Three flower species");
            restored = WardrobeData.load(restored.save(new CompoundTag(),null),null);
            check(restored.ownedMask(old)==7 && restored.outfit(old)==7, "Rewards and combined outfit survive restart");
            restored.visit(old, 5000);
            check(restored.equip(old,false) && restored.equip(old,true), "Returning owner");
            check(!restored.equip(boundary,true), "Boundary after restart");
            checkStyles(restored, old, boundary);
            com.example.examplemod.shop.RrStoreCheck.run();
            com.example.examplemod.client.wardrobe.StyleAssetCheck.run();
        } finally {
            Files.deleteIfExists(save);
            Files.deleteIfExists(stats);
            Files.deleteIfExists(folder);
        }
    }

    private static void checkStyles(WardrobeData data, UUID owner, UUID locked) {
        var empty = WardrobeStyle.EMPTY;
        check(data.style(owner).equals(empty), "Old saves default to vanilla");
        check(WardrobeStyle.CATALOG.size() == 179, "20 sets, 20 appearances and 139 pieces");
        var rarities = java.util.EnumSet.noneOf(WardrobeItem.Rarity.class);
        for (var entry : WardrobeStyle.CATALOG) {
            var style = empty.toggle(entry);
            check(style.has(entry) && style.toggle(entry).equals(empty), entry.key());
            check(WardrobeStyle.load(style.save()).equals(style), "Persist " + entry.key());
            if (entry.slot() == null) rarities.add(entry.rarity());
        }
        check(rarities.size() == 5, "All five tiers");
        var mixed = empty.toggle(new Entry(null, 1)).toggle(new Entry(Slot.WINGS, 8))
                .toggle(new Entry(Slot.TAIL, 2)).toggle(new Entry(Slot.SKIN, 1));
        check(mixed.get(Slot.SKIN) == 0 && mixed.get(Slot.EARS) == 1 && mixed.get(Slot.TAIL) == 2
                && mixed.get(Slot.WINGS) == 8, "Own skin, cat ears, fox tails and moth wings");
        check(!data.applyStyle(locked, 1, mixed) && data.style(locked).equals(empty), "Atomic rejection");
        check(data.applyStyle(owner, 7, mixed) && !data.applyStyle(owner, 7, mixed), "Change once");
        data = WardrobeData.load(data.save(new CompoundTag(), null), null);
        check(data.outfit(owner) == 7 && data.style(owner).equals(mixed), "Combined v2 and v3 save");
        check(data.applyOutfit(owner, 6) && data.style(owner).equals(mixed), "Legacy client preserves outfit");
        var bad = mixed.save();
        bad.putInt("wings", 2);
        check(WardrobeStyle.load(bad).get(Slot.WINGS) == 0, "Skip unavailable variant in save");
        var wire = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            var req = new WardrobeNetwork.StyleRequest(new WardrobeNetwork.Request(WardrobeNetwork.Action.SAVE, 5, 7), mixed);
            WardrobeNetwork.StyleRequest.CODEC.encode(wire, req);
            check(req.equals(WardrobeNetwork.StyleRequest.CODEC.decode(wire)) && !wire.isReadable(), "Request codec");
            var state = new WardrobeNetwork.StyleState(new WardrobeNetwork.State(owner, 7, 7, 600, 3, 5), mixed);
            WardrobeNetwork.StyleState.CODEC.encode(wire, state);
            check(state.equals(WardrobeNetwork.StyleState.CODEC.decode(wire)) && !wire.isReadable(), "State codec");
            wire.writeZero(WardrobeStyle.SLOTS.size());
            wire.setByte(wire.readerIndex()+Slot.WINGS.ordinal(), 2);
            try {
                WardrobeStyle.read(wire);
                throw new AssertionError("Invalid wing identifier accepted");
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains("wings"), "Invalid slot");
            }
        } finally {
            wire.release();
        }
    }

    private static void check(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
    }
}
