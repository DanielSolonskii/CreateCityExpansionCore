package com.example.examplemod.shop;

import com.example.examplemod.shop.RrNetwork.Request;
import com.example.examplemod.shop.RrStore.Action;
import com.example.examplemod.shop.RrStore.Result;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import io.netty.buffer.Unpooled;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import static com.example.examplemod.shop.RrProduct.*;

public final class RrStoreCheck {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static Request order(RrStore store, UUID buyer, Action action, RrProduct item) {
        return new Request(1, action, item.key, store.account(buyer).revision(), item.price, item.quantity);
    }

    private static Result submit(RrStore store, UUID buyer, Action action, RrProduct item) {
        return store.apply(buyer, order(store, buyer, action, item));
    }

    public static void run() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        RrNetwork.Events.commands(new RegisterCommandsEvent(dispatcher, Commands.CommandSelection.DEDICATED, null));
        var add = dispatcher.getRoot().getChild("rr").getChild("add");
        var console = new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null,
                4, "console", Component.literal("console"), null, null);
        check(!add.canUse(console), "Only players can credit their own balance");
        check(add.getChildren().size() == 1 && add.getChild("amount") instanceof ArgumentCommandNode<?,?> node
                && node.getType() instanceof IntegerArgumentType number && number.getMinimum() == 1
                && number.getMaximum() == RrStore.LIMIT && node.getCommand() != null
                && node.getChildren().isEmpty(), "Self grant takes only a bounded amount");
        check(dispatcher.getRoot().getChild("ccec").getChild("rr").getChild("grant").canUse(console),
                "Admin grant remains available to the console");
        var ids = new HashSet<String>();
        for (var item : CATALOG) {
            check(ids.add(item.key) && item.key.length() <= 48 && item.price > 0 && item.quantity > 0, "Catalog");
            check(item.consumable() || item.quantity == 1, "Single unlock");
            if (item.category == Category.ORNAMENTS) {
                var slot = item.delivery.slot;
                check(slot != null && slot.accepts(item.delivery.variant), "Available wardrobe attachment " + item);
                check(switch (slot) {
                    case HAT, NECK, CHEST, WINGS -> true;
                    default -> false;
                }, "Individual ornaments only");
            }
            check(RrStoreCheck.class.getResource("/assets/createcityexpansioncore/textures/gui/rr/"
                    + item.key + ".png") != null, "Icon for " + item.key);
        }
        var shop = new RrStore();
        var buyer = UUID.randomUUID();
        var other = UUID.randomUUID();
        check(submit(shop, buyer, Action.BUY, BEETLE) == Result.SHORT, "No overdraft");
        check(submit(shop, buyer, Action.WEAR, BEETLE) == Result.LOCKED, "No free cosmetic");
        check(submit(shop, buyer, Action.USE, CONFETTI) == Result.LOCKED, "No free use");
        check(!shop.grant(buyer, -1) && shop.grant(buyer, 1000)
                && !shop.grant(buyer, Integer.MAX_VALUE), "Grant bounds");
        var before = shop.account(buyer);
        check(shop.apply(buyer, new Request(1, Action.BUY, "unknown", before.revision(), 1, 1))
                == Result.INVALID, "Product ID");
        check(shop.apply(buyer, new Request(1, Action.BUY, BEETLE.key, before.revision(), 0, 1))
                == Result.STALE, "Price");
        check(shop.apply(buyer, new Request(1, Action.BUY, CONFETTI.key, before.revision(), CONFETTI.price, 999))
                == Result.STALE, "Quantity");
        check(before.equals(shop.account(buyer)), "Rejected orders cannot mutate account");
        check(submit(shop, buyer, Action.BUY, BEETLE) == Result.PURCHASED, "First purchase");
        check(submit(shop, buyer, Action.BUY, BEETLE) == Result.OWNED, "Permanent unlock");
        check(submit(shop, buyer, Action.USE, BEETLE) == Result.INVALID, "Wrong delivery");
        check(submit(shop, buyer, Action.WEAR, BEETLE) == Result.OK, "Equip");
        for (var item : new RrProduct[]{SPARKS,MOTH}) {
            check(submit(shop, buyer, Action.BUY, item) == Result.PURCHASED, "Buy " + item);
            check(submit(shop, buyer, Action.WEAR, item) == Result.OK, "Wear " + item);
        }
        check(shop.account(buyer).wearing(MOTH) && !shop.account(buyer).wearing(BEETLE)
                && shop.account(buyer).wearing(SPARKS), "Replace only the selected slot");
        check(submit(shop,buyer,Action.REMOVE,MOTH) == Result.OK && !shop.account(buyer).wearing(MOTH),
                "Unequip without losing ownership");
        Request pack = order(shop, buyer, Action.BUY, CONFETTI);
        check(shop.apply(buyer, pack) == Result.PURCHASED && shop.apply(buyer, pack) == Result.STALE, "Replay");
        check(submit(shop, buyer, Action.BUY, CONFETTI) == Result.PURCHASED, "Repeatable");
        check(submit(shop, buyer, Action.WEAR, CONFETTI) == Result.INVALID, "Cannot wear a charge");
        check(submit(shop, buyer, Action.USE, CONFETTI) == Result.USED, "Consume one");
        var finalAccount = shop.account(buyer);
        check(finalAccount.balance() == 1000-BEETLE.price-SPARKS.price-MOTH.price-CONFETTI.price*2
                && finalAccount.count(CONFETTI) == 2*CONFETTI.quantity-1, "Exact balance and stock");
        var restored = RrStore.load(shop.save(new CompoundTag(), null), null);
        check(restored.account(buyer).equals(finalAccount) && restored.account(other).equals(RrStore.EMPTY),
                "Restart and player isolation");
        check(restored.apply(buyer, pack) == Result.STALE, "Replay after restart");
        for (int i=0; i<finalAccount.count(CONFETTI); i++) {
            check(submit(restored, buyer, Action.USE, CONFETTI) == Result.USED, "Last charge");
        }
        check(submit(restored, buyer, Action.USE, CONFETTI) == Result.LOCKED, "Empty pack");
        var limited = RrCatalog.read(new java.io.StringReader("{\"confetti\":{\"price\":25,\"quantity\":2}}"));
        restored.catalog = limited;
        check(submit(restored, buyer, Action.BUY, HEARTS) == Result.INVALID, "Delisted item");
        check(submit(restored, buyer, Action.WEAR, MOTH) == Result.OK, "Delisted items stay usable");
        check(submit(restored, buyer, Action.BUY, CONFETTI) == Result.STALE, "Changed offer");
        check(restored.apply(buyer, new Request(2, Action.BUY, CONFETTI.key, restored.account(buyer).revision(),25,2))
                        == Result.PURCHASED && restored.account(buyer).count(CONFETTI) == 2
                        && restored.account(buyer).balance() == finalAccount.balance()-25, "Server offer");
        var outfits = new RrStore();
        check(outfits.grant(other,5000), "Accessory test balance");
        var old = RrCatalog.read(new java.io.StringReader("{\"goggles\":{\"price\":120},\"beetle\":{\"price\":240}}"));
        check(RrProduct.find("goggles") == null && old.offers().size() == 1
                && old.offers().containsKey(BEETLE), "Retire goggles and keep the original bee ID");
        var equipped = java.util.List.of(WINGS,HALO,STAR,GAUGE,HELIX,ORBIT,BEETLE);
        for (var item : equipped) {
            check(submit(outfits,other,Action.WEAR,item)==Result.LOCKED, "Cannot equip before buying " + item);
            check(submit(outfits,other,Action.BUY,item)==Result.PURCHASED, "Buy " + item);
            check(submit(outfits,other,Action.WEAR,item)==Result.OK, "Equip " + item);
        }
        outfits = RrStore.load(outfits.save(new CompoundTag(), null), null);
        check(equipped.stream().allMatch(outfits.account(other)::wearing), "Combined outfit survives restart");
        for (var item : java.util.List.of(CLOCK,RAINBOW)) {
            check(submit(outfits,other,Action.BUY,item)==Result.PURCHASED, "Buy replacement");
            check(submit(outfits,other,Action.WEAR,item)==Result.OK, "Change active effect");
        }
        var combined = outfits.account(other);
        check(!combined.wearing(HELIX) && !combined.wearing(ORBIT) && combined.wearing(CLOCK)
                && combined.wearing(RAINBOW) && combined.wearing(HALO) && combined.wearing(WINGS), "Independent slots");
        var wire = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            RrNetwork.Request.CODEC.encode(wire, pack);
            check(pack.equals(RrNetwork.Request.CODEC.decode(wire)), "Order codec");
            var state = new RrNetwork.State(2, Result.PURCHASED, finalAccount, limited);
            RrNetwork.State.CODEC.encode(wire, state);
            check(state.equals(RrNetwork.State.CODEC.decode(wire)), "Private state codec");
            var look = new RrNetwork.Look(buyer, "", SPARKS.key);
            RrNetwork.Look.CODEC.encode(wire, look);
            check(look.equals(RrNetwork.Look.CODEC.decode(wire)) && !wire.isReadable(), "Public look codec");
            var accents = new RrNetwork.Accents(other,java.util.List.of(WINGS.key,HALO.key,CLOCK.key));
            RrNetwork.Accents.CODEC.encode(wire, accents);
            check(accents.equals(RrNetwork.Accents.CODEC.decode(wire)) && !wire.isReadable(), "Accessories codec");
        } finally { wire.release(); }
    }
}
