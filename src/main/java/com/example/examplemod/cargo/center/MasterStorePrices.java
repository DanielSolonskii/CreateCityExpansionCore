package com.example.examplemod.cargo.center;

import net.minecraft.nbt.*;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.*;
import static com.example.examplemod.cargo.center.MasterCityTradeBook.*;

/** All monetary values are integral CR per unit. Reservations always use the server quote. */
final class MasterStorePrices {
    private MasterStorePrices() {}
    record Rate(long base,long ask,long bid,UUID contract) {}

    static Map<String,Policy> rules(MasterCityTradeBook book) {
        var result = new HashMap<String,Policy>();
        for (var p : book.policies()) {
            var item = p.item();
            if (!item.contains("components") && p.direction() != Direction.OFF)
                result.put(item.getString("id"),p);
        }
        return result;
    }

    static Rate quote(MasterCityTradeBook b, MasterCityCatalog.Entry entry, Policy p) {
        long base = entry.basePrice();
        long floor = 1;
        Contract contract = null;
        double move = b.store.pressure(entry.id(),b.now());
        if (p != null) {
            contract = b.open(p.id()).filter(c -> c.expires() > b.now() && b.contractRemaining(c) > 0).orElse(null);
            if (p.direction() == Direction.IMPORT || p.direction() == Direction.BOTH) {
                base = p.sellPrice();
                var measured = b.market(p.id()).orElse(null);
                if (measured != null && p.sensitivity() != 0) {
                    var balance = (long)p.target() - measured.stock() - measured.inbound();
                    double imbalance = (balance - Math.min(measured.supply(),p.target()) * .5) / Math.max(1,p.target());
                    move += Math.clamp(imbalance,-1,1) * p.sensitivity()/100d;
                }
                move = Math.clamp(move, -p.sensitivity()/100d, p.sensitivity()/100d);
            }
            if (p.direction() != Direction.IMPORT)
                floor = Math.addExact(1,Math.max(b.bidCeiling(p),contract == null ? 0 : contract.price()));
        }
        long ask = Math.max(floor,Math.min(b.maximum(),Math.round(base * (1 + move))));
        return new Rate(base,ask,contract == null ? 0 : contract.price(),contract == null ? null : contract.id());
    }

    static Sample adjust(MasterCityTradeBook b, Policy p, Sample rate) {
        if (p.sensitivity() == 0) return rate;
        double move = b.store.pressure(p.item().getString("id"),b.now());
        if (move == 0) return rate;
        var bounds = MasterCityRates.preview(p.buyPrice(),p.sellPrice(),p.sensitivity(),
                p.direction() == Direction.BOTH,b.maximum());
        long ask = Math.clamp(rate.ask() + Math.round(p.sellPrice()*move),bounds.minAsk(),bounds.maxAsk());
        long bid = Math.clamp(rate.bid() + Math.round(p.buyPrice()*move),bounds.minBid(),bounds.maxBid());
        if (rate.bid() < bounds.minBid()) bid = rate.bid();
        return new Sample(rate.time(),rate.stock(),rate.inbound(),rate.demand(),rate.supply(),bid,ask);
    }

    private static CompoundTag listing(MasterCityCatalog.Entry e, Rate rate) {
        var row = new CompoundTag();
        row.putString("Id",e.id()); row.putString("Name",e.name()); row.putString("Category",e.category());
        row.putLong("Price",rate.ask()); row.putLong("Base",rate.base()); row.putLong("Bid",rate.bid());
        if (rate.contract() != null) row.putUUID("Contract",rate.contract());
        return row;
    }

    static void list(net.minecraft.server.MinecraftServer server, MasterCityTradeBook book,
                     CompoundTag request,CompoundTag reply) {
        var categories = new TreeSet<String>();
        var mods = new TreeSet<String>();
        var favorites = new HashSet<String>();
        for (Tag id : request.getList("Favorites",Tag.TAG_STRING)) if (favorites.size() < 256) favorites.add(id.getAsString());
        String category = request.getString("Category"), mod = request.getString("Mod");
        String search = request.getString("Search").strip().toLowerCase(Locale.ROOT);
        if (search.length() > 128) throw new IllegalArgumentException("master_cart_invalid");
        var nameMatches = BitSet.valueOf(request.getLongArray("NameMatches"));
        var matched = new ArrayList<MasterCityCatalog.Entry>();
        var rules = rules(book);
        boolean wanted = request.getBoolean("Wanted");
        for (var e : MasterCityCatalog.entries(server)) {
            String namespace = e.id().substring(0,e.id().indexOf(':'));
            categories.add(e.category()); mods.add(namespace);
            if ((!category.isEmpty() && !category.equals(e.category())) || (!mod.isEmpty() && !mod.equals(namespace))
                    || (request.contains("Favorites") && !favorites.contains(e.id()))) continue;
            if (!e.matches(search) && (nameMatches.isEmpty()
                    || !nameMatches.get(BuiltInRegistries.ITEM.getId(e.stack().getItem())))) continue;
            if (wanted && (!book.enabled() || !rules.containsKey(e.id())
                    || quote(book,e,rules.get(e.id())).contract() == null)) continue;
            matched.add(e);
        }
        var rows = new ListTag();
        int page = Math.clamp(request.getInt("Page"),0,Math.max(0,(matched.size()-1)/24));
        for (var e : matched.subList(page*24,Math.min(matched.size(),page*24+24))) {
            rows.add(listing(e,quote(book,e,rules.get(e.id()))));
        }
        if (request.contains("Cart")) {
            var lines = request.getList("Cart",Tag.TAG_COMPOUND);
            if (lines.size() > MasterStoreBook.MAX_LINES) throw new IllegalArgumentException("master_cart_invalid");
            var prices = new ListTag();
            for (int i=0; i<lines.size(); i++) {
                var entry = MasterCityCatalog.find(server,lines.getCompound(i).getString("Id"));
                if (entry != null) prices.add(listing(entry,quote(book,entry,rules.get(entry.id()))));
            }
            reply.put("CartPrices",prices);
        }
        reply.put("Rows",rows);
        reply.putInt("Total",matched.size()); reply.putInt("Page",page); reply.putBoolean("More",(page+1)*24<matched.size());
        var groups = new ListTag(); categories.forEach(k -> groups.add(StringTag.valueOf(k)));
        var namespaces = new ListTag(); mods.forEach(k -> namespaces.add(StringTag.valueOf(k)));
        reply.put("Categories",groups); reply.put("Mods",namespaces);
        var product = MasterCityCatalog.find(server,request.getString("Product"));
        if (product != null) {
            var series = book.store.history(product.id());
            var rate = quote(book,product,rules.get(product.id()));
            reply.put("ProductRow",listing(product,rate));
            series.add(new LongArrayTag(new long[]{book.now(),rate.bid(),rate.ask(),0,0}));
            reply.put("History",series); reply.putString("Product",product.id());
        }
    }
}
