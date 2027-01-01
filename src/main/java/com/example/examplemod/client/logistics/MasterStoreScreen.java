package com.example.examplemod.client.logistics;

import com.example.examplemod.cargo.center.AirdropRules;

import com.example.examplemod.cargo.center.CenterRequest;
import com.example.examplemod.client.screen.AtlasFormStyle;
import com.example.examplemod.client.screen.PolishedWorldMapScreen;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.example.examplemod.client.logistics.LogisticsSkin.*;

/** Morzhgrad's store. A server quote binds the entire cart, the physical receiver and the rail fare. */
final class MasterStoreScreen extends Screen implements CenterResponseScreen {
    private enum Page { CATALOG, CATEGORY, MOD, ITEM, CART, ADDRESS, QUOTE, ORDERS, ORDER, CANCEL, REPEAT }
    private static final Map<Object, MasterStoreCart> CARTS = new WeakHashMap<>();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM HH:mm")
            .withZone(ZoneId.of("Europe/Minsk"));
    private final LogisticsCenterScreen parent;
    private final MasterStoreCart cart;
    private final Map<String, ItemStack> icons = new HashMap<>();
    private final List<Card> cards = new ArrayList<>();
    private final Map<ActionButton, CompoundTag> orderCards = new IdentityHashMap<>();
    private final List<Caption> captions = new ArrayList<>();
    private final List<Address> addresses = new ArrayList<>();
    private final List<CompoundTag> pickups = new ArrayList<>();
    private Page page = Page.CATALOG;
    private CompoundTag catalog = new CompoundTag(), item = new CompoundTag(), orders = new CompoundTag();
    private CompoundTag order, quote, pending;
    private String search = "", category = "", mod = "", amount = "1", status = "";
    private boolean stars, editingLine, volume, wanted;
    private final Set<String> unavailable = new HashSet<>();
    private List<MasterStoreCart.Line> undo = List.of();
    private long shortfall;
    private Language indexedLanguage;
    private final Map<Integer, String> searchNames = new HashMap<>();
    private int catalogPage, orderPage, catalogOffset, offset, visible, rows;
    private int x, w, right, y, top, bottom, footer, chartY, chartH;
    private EditBox input;
    private ActionButton add;
    private Caption catalogSummary;
    private MarketChart chart, trades;
    private long sendAt, sent, validUntil, refreshAt, lastSend;
    private int throttles;

    private record Address(CompoundTag row, boolean pickup) {
        String name() { return msg(pickup ? "pickup" : "warehouse") + " · " + row.getString("Name"); }
        String id() { return row.getString("Value"); }
        boolean available() { return !row.getBoolean("Unavailable"); }
        String detail() {
            String owner = row.getString("Owner");
            String location = row.contains("Location") ? LogisticsCenterScreen.address(row.getCompound("Location")) : "";
            return String.join(" · ", java.util.stream.Stream.of(owner, location).filter(s -> !s.isBlank()).toList());
        }
    }

    private record Card(ActionButton target, String icon, String name, String detail, int color, String hint) {}
    private record Caption(int x, int y, int width, String text, int color) {}

    MasterStoreScreen(LogisticsCenterScreen parent) {
        super(tr("desk.contracts"));
        this.parent = parent;
        var mc = Minecraft.getInstance();
        cart = CARTS.computeIfAbsent(mc.getConnection(), key -> new MasterStoreCart(
                mc.gameDirectory.toPath().resolve("config/ccec-store-favorites.txt")));
        requestCatalog(0);
    }

    private static String msg(String key, Object... args) {
        return Component.translatable("ccec.center.store." + key, args).getString();
    }

    private static String issue(String code) {
        if (code.startsWith("air_")) return msg(code);
        String fallback = result(code);
        return fallback.equals(text("error.action_unavailable")) ? code : fallback;
    }

    private static List<CompoundTag> rowsOf(CompoundTag tag, String key) {
        return tag.getList(key, Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast).toList();
    }

    private ItemStack icon(String id) {
        return icons.computeIfAbsent(id, key -> {
            var location = ResourceLocation.tryParse(key);
            return location == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.get(location).getDefaultInstance();
        });
    }

    private String display(String id) {
        var stack = icon(id);
        return stack.isEmpty() ? id : stack.getHoverName().getString();
    }

    private Address address() {
        for (var address : addresses)
            if (address.pickup == cart.pickup && address.id().equals(cart.destination) && address.available()) return address;
        return null;
    }

    private String action() { return pending == null ? "" : pending.getString("Action"); }
    private boolean committing() { return action().equals("STORE_BUY") || action().equals("STORE_CANCEL"); }

    private CompoundTag packet(String action) {
        var q = new CompoundTag();
        q.putString("Action", action);
        q.putString("Section", "master_store");
        q.putUUID("Request", UUID.randomUUID());
        return q;
    }

    private void send(CompoundTag data, int delay) {
        if (committing()) return;
        status = "";
        pending = data;
        sent = 0;
        throttles = 0;
        sendAt = Math.max(lastSend + 260, Util.getMillis() + delay);
    }

    private void requestCatalog(int delay) {
        var q = packet("STORE_VIEW");
        q.putString("Search", search);
        q.putString("Category", category);
        q.putString("Mod", mod);
        q.putInt("Page", catalogPage);
        if (stars) q.put("Favorites", cart.favoriteIds());
        if (wanted) q.putBoolean("Wanted",true);
        if (page == Page.CART) q.put("Cart",cart.payload());
        if (page == Page.ITEM) q.putString("Product", item.getString("Id"));
        send(q, delay);
    }

    private void requestOrders() {
        var q = packet("STORE_ORDERS");
        q.putInt("Page", orderPage);
        send(q, 0);
    }

    private void checkout(boolean confirm) {
        checkout(confirm,confirm && quote != null && quote.getBoolean("Air"));
    }

    private void checkout(boolean confirm,boolean air) {
        if (pending != null || (!air && address() == null) || cart.size() == 0) return;
        if (confirm && (quote == null || !quote.hasUUID("Token") || Util.getMillis() >= validUntil)) return;
        var q = packet(confirm ? "STORE_BUY" : "STORE_QUOTE");
        q.put("Cart", cart.payload());
        q.putBoolean("Air", air);
        q.putBoolean("Pickup", !air && cart.pickup);
        q.putString("Destination", air ? "" : cart.destination);
        if (confirm) {
            q.putBoolean("Confirmed", true);
            q.putUUID("Token", quote.getUUID("Token"));
        }
        send(q, 0);
        rebuildWidgets();
    }

    private void cancelOrder() {
        if (pending != null || !order.getBoolean("CanCancel")) return;
        var q = packet("STORE_CANCEL");
        q.putUUID("OrderId", order.getUUID("Id"));
        q.putBoolean("Confirmed", true);
        send(q, 0);
        rebuildWidgets();
    }

    private static String normalizeName(String value) {
        return value.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[\\s_\\-]+", " ").strip();
    }

    // Dedicated servers lack some translations. Send only matching synced registry IDs.
    private void addNameMatches(CompoundTag request) {
        String query = normalizeName(request.getString("Search"));
        if (query.isEmpty() || request.contains("NameMatches")) return;
        var active = Language.getInstance();
        if (indexedLanguage != active) {
            searchNames.clear();
            var resources = minecraft.getResourceManager();
            var locale = minecraft.getLanguageManager().getSelected();
            var ru = locale.equals("ru_ru") ? active : ClientLanguage.loadFrom(resources, List.of("ru_ru"), false);
            var en = locale.equals("en_us") ? active : ClientLanguage.loadFrom(resources, List.of("en_us"), false);
            for (var product : BuiltInRegistries.ITEM) {
                var stack = product.getDefaultInstance();
                if (stack.isEmpty()) continue;
                String key = stack.getDescriptionId();
                String names = stack.getHoverName().getString() + " " + ru.getOrDefault(key, "")
                        + " " + en.getOrDefault(key, "");
                searchNames.put(BuiltInRegistries.ITEM.getId(product), normalizeName(names));
            }
            indexedLanguage = active;
        }
        String[] tokens = query.split(" ");
        var matches = new BitSet();
        searchNames.forEach((id, names) -> {
            for (String token : tokens) if (!names.contains(token)) return;
            matches.set(id);
        });
        if (!matches.isEmpty()) {
            request.putLongArray("NameMatches", matches.toLongArray());
            if (request.toString().length() > 16384) request.remove("NameMatches");
        }
    }

    @Override public void tick() {
        long now = Util.getMillis();
        if (pending != null) {
            if (sent == 0 && now >= sendAt && minecraft.getConnection() != null) {
                if (action().equals("STORE_VIEW")) addNameMatches(pending);
                if (pending.toString().length() > 16384) {
                    pending = null;
                    status = msg("oversize");
                    rebuildWidgets();
                    return;
                }
                sent = lastSend = now;
                PacketDistributor.sendToServer(new CenterRequest(pending));
            } else if (sent != 0 && CenterPresentation.timedOut(sent, now)) {
                boolean purchase = action().equals("STORE_BUY");
                boolean mutation = committing();
                pending = null;
                if (mutation) {
                    if (purchase) cart.clear();
                    go(Page.ORDERS);
                    status = msg("uncertain");
                } else {
                    status = text("timeout");
                    refreshAt = now + 5000;
                    rebuildWidgets();
                }
            }
        } else if (page == Page.QUOTE && now >= validUntil) {
            go(Page.CART);
            status = issue("delivery_quote_expired");
        } else if ((page == Page.ORDERS || page == Page.ORDER) && now >= refreshAt) {
            requestOrders();
        }
    }

    @Override public void accept(CompoundTag data) {
        if (pending == null || !data.hasUUID("Request") || !pending.getUUID("Request").equals(data.getUUID("Request"))
                || !"master_store".equals(data.getString("Section"))) return;
        String result = data.getString("Result");
        long now = Util.getMillis();
        if (("rate_limit".equals(result) || data.getBoolean("Unchanged")) && throttles++ < 4) {
            sent = 0;
            sendAt = now + 320L * throttles;
            return;
        }
        String action = action();
        pending = null;
        refreshAt = now + 5000;
        if (data.contains("Balance")) catalog.putLong("Balance",data.getLong("Balance"));
        if (!"ok".equals(result)) {
            if (action.equals("STORE_BUY")) go(Page.CART);
            if (action.equals("STORE_CANCEL")) go(Page.ORDER);
            status = issue(result);
            redraw();
            return;
        }
        switch (action) {
            case "STORE_VIEW" -> {
                catalog = data;
                catalogPage = data.getInt("Page");
                addresses.clear();
                pickups.clear();
                for (var row : rowsOf(data, "Warehouses")) addresses.add(new Address(row, false));
                for (var row : rowsOf(data, "PickupPoints")) {
                    addresses.add(new Address(row, true));
                    if (row.contains("Location")) pickups.add(row);
                }
                if (!cart.destination.isEmpty() && address() == null) {
                    cart.destination = "";
                    status = text("market.address_lost");
                }
                if (page == Page.CART && data.contains("CartPrices")) {
                    unavailable.clear();
                    var prices = new HashMap<String,Long>();
                    for (var row : rowsOf(data,"CartPrices")) prices.put(row.getString("Id"),row.getLong("Price"));
                    boolean changed = false;
                    for (var line : cart.lines()) {
                        long price = prices.getOrDefault(line.id(),0L);
                        if (price <= 0) unavailable.add(line.id());
                        else if (price != line.price()) {
                            cart.set(line.id(),line.quantity(),price);
                            changed = true;
                        }
                    }
                    if (changed && status.isEmpty()) status = msg("repriced");
                }
                if (page == Page.ITEM && data.getString("Product").equals(item.getString("Id"))) {
                    if (data.contains("ProductRow")) item = data.getCompound("ProductRow");
                    else for (var row : rowsOf(data,"Rows"))
                        if (row.getString("Id").equals(item.getString("Id"))) item = row;
                    var history = new CompoundTag();
                    history.put("History", data.getList("History", Tag.TAG_LONG_ARRAY));
                    history.putString("Direction", item.getLong("Bid") > 0 ? "BOTH" : "IMPORT");
                    chart = new MarketChart(history, false);
                    // The last sample is the current quote, not a completed transaction.
                    var observations = history.getList("History", Tag.TAG_LONG_ARRAY).copy();
                    if (!observations.isEmpty()) observations.removeLast();
                    history.put("History", observations);
                    trades = new MarketChart(history, true);
                }
            }
            case "STORE_QUOTE" -> {
                if (!data.hasUUID("Token")) { status = issue("delivery_quote_changed"); break; }
                quote = data;
                validUntil = sent + 60_000;
                go(Page.QUOTE);
                return;
            }
            case "STORE_BUY", "STORE_CANCEL" -> {
                if (action.equals("STORE_BUY")) cart.clear();
                orderPage = 0;
                go(Page.ORDERS);
                return;
            }
            case "STORE_ORDERS" -> {
                orders = data;
                orderPage = data.getInt("Page");
                if (page == Page.ORDER) {
                    var updated = rowsOf(data, "Rows").stream()
                            .filter(r -> r.getUUID("Id").equals(order.getUUID("Id"))).findFirst();
                    if (updated.isPresent()) order = updated.get();
                    else { page = Page.ORDERS; offset = 0; }
                }
            }
        }
        redraw();
    }

    private void redraw() {
        boolean editing = input != null && input.isFocused();
        int caret = editing ? input.getCursorPosition() : 0;
        rebuildWidgets();
        if (editing && input != null) {
            setFocused(input);
            input.moveCursorTo(Math.min(caret, input.getValue().length()), false);
        }
    }

    private void go(Page next) {
        if (committing()) return;
        if (page == Page.CATALOG) catalogOffset = offset;
        if (next != Page.CART) {
            undo = List.of();
            unavailable.clear();
        }
        if (next != Page.QUOTE) quote = null;
        status = "";
        pending = null;
        page = next;
        offset = page == Page.CATALOG ? catalogOffset : 0;
        switch (page) {
            case CATALOG, ITEM, CART, ADDRESS -> requestCatalog(0);
            case ORDERS -> requestOrders();
            default -> {}
        }
        rebuildWidgets();
    }

    @Override public void onClose() {
        if (committing()) return;
        switch (page) {
            case CATALOG -> minecraft.setScreen(parent);
            case ITEM -> go(editingLine ? Page.CART : Page.CATALOG);
            case ADDRESS, QUOTE -> go(Page.CART);
            case ORDER -> go(Page.ORDERS);
            case CANCEL, REPEAT -> go(Page.ORDER);
            default -> go(Page.CATALOG);
        }
    }

    private void supply(UUID contract) {
        var center = new LogisticsCenterScreen();
        center.focusObject("trade_contract", contract);
        minecraft.setScreen(center);
    }

    private void exchange() {
        minecraft.setScreen(new LogisticsCenterScreen.View(13, false, false, false, "", 0, 0,
                false, "MARKET_BOARD", null).restore());
    }

    private void navigate(int delta) {
        if (pending != null) return;
        if (page == Page.ORDERS) { orderPage += delta; requestOrders(); }
        else { catalogPage += delta; requestCatalog(0); }
        offset = 0;
        rebuildWidgets();
    }

    private void select(Address address) {
        if (!address.available()) return;
        cart.destination = address.id();
        cart.pickup = address.pickup;
        go(Page.CART);
    }

    private void openMap() {
        pending = null;
        LogisticsMapOverlay.openPickup(parent, this, pickups, row -> {
            minecraft.setScreen(this);
            select(new Address(row, true));
        });
    }

    private void track(CompoundTag row) {
        var marker = new CompoundTag();
        marker.putUUID("Id", row.getUUID("Shipment"));
        pending = null;
        LogisticsMapOverlay.open(parent, marker);
        if (minecraft.screen instanceof PolishedWorldMapScreen map) map.returnToCommunity(this);
    }

    private void showItem(CompoundTag selected, boolean edit) {
        item = selected;
        editingLine = edit;
        amount = Integer.toString(Math.max(1, cart.count(selected.getString("Id"))));
        chart = trades = null;
        volume = false;
        go(Page.ITEM);
    }

    private void filter() {
        catalogPage = catalogOffset = 0;
        go(Page.CATALOG);
    }

    private ActionButton button(int left, int pos, int width, String label, Runnable action) {
        var widget = addRenderableWidget(new ActionButton(left, pos, width, 20, Component.literal(label), action));
        if (font.width(label) + 12 > width) widget.hint(Component.literal(label));
        widget.active = !committing();
        return widget;
    }

    private void caption(int left, int pos, int width, String line, int color) {
        captions.add(new Caption(left, pos, width, line, color));
    }

    private ActionButton card(int left, int pos, int width, int height, String icon, String name,
                              String detail, int color, String hint, Runnable action) {
        var target = addWidget(new ActionButton(left, pos, width, height, Component.literal(name), action));
        target.active = !committing();
        target.narration(Component.literal(name + " · " + detail));
        cards.add(new Card(target, icon, name, detail, color, hint));
        return target;
    }

    @Override protected void init() {
        w = Math.min(width - 18, 780);
        x = (width - w) / 2;
        right = x + w;
        y = Math.max(6, (height - 504) / 2);
        top = y + 49;
        bottom = height - y - 37;
        footer = bottom + 3;
        cards.clear();
        orderCards.clear();
        captions.clear();
        catalogSummary = null;
        rows = visible = 0;
        input = null;
        add = null;
        button(x, y, 23, "‹", this::onClose).hint(tr("back"));
        String title = catalog.getString("CityName");
        if (title.isBlank()) title = getTitle().getString();
        int half = w / 2;
        caption(x + 29, y + 6, half - 27, title, TEXT);
        long balance = page == Page.QUOTE ? quote.getLong("Balance") : catalog.getLong("Balance");
        String wallet = msg("balance", balance);
        if (!catalog.isEmpty()) {
            int length = Math.min(font.width(wallet), half - 32);
            caption(right - 29 - length, y + 6, length, wallet, TEAL);
        }
        button(right - 23, y, 23, "↻", () -> {
            switch (page) {
                case QUOTE -> go(Page.CART);
                case ORDER, ORDERS -> requestOrders();
                case CANCEL, REPEAT -> go(Page.ORDER);
                default -> requestCatalog(0);
            }
            rebuildWidgets();
        }).hint(tr("refresh"));
        int gap = w < 400 ? 3 : 6, unit = (w - gap * 4) / 5 + gap;
        boolean compact = w < 410;
        int ty = y + 24;
        button(x, ty, unit - gap, msg("catalog"), () -> go(Page.CATALOG))
                .tab(LogisticsGlyph.MARKET)
                .selected(page == Page.CATALOG || page == Page.CATEGORY || page == Page.MOD || page == Page.ITEM);
        button(x + unit, ty, unit - gap, msg(compact ? "sell_short" : "sell"), () -> supply(null))
                .tab(LogisticsGlyph.SEND)
                .hint(Component.literal(msg("sell_hint")));
        button(x + unit * 2, ty, unit - gap, msg("rates"), this::exchange)
                .tab(LogisticsGlyph.TRANSFER).hint(tr("exchange.hint"));
        button(x + unit * 3, ty, unit - gap, msg(compact ? "cart_short" : "cart",cart.size()), () -> go(Page.CART))
                .tab(LogisticsGlyph.PARCEL)
                .selected(page == Page.CART || page == Page.ADDRESS || page == Page.QUOTE);
        button(x + unit * 4, ty, w - unit * 4, msg("orders"), () -> { orderPage = 0; go(Page.ORDERS); })
                .tab(LogisticsGlyph.LEDGER)
                .selected(page == Page.ORDERS || page == Page.ORDER || page == Page.CANCEL || page == Page.REPEAT);
        switch (page) {
            case CATALOG -> catalog();
            case CATEGORY, MOD -> options();
            case ITEM -> product();
            case ADDRESS -> receivers();
            case CART -> cart();
            case QUOTE -> quote();
            case ORDERS -> orders();
            case ORDER -> detail();
            case CANCEL, REPEAT -> confirm();
        }
    }

    private void pager(int firstY, int step, int count) {
        rows = count;
        visible = Math.max(1, (bottom - firstY + 3) / step);
        offset = Math.clamp(offset, 0, Math.max(0, rows - visible));
    }

    private Caption pages(CompoundTag snapshot, String label) {
        boolean more = snapshot.getBoolean("More");
        int index = snapshot.getInt("Page");
        int room = w;
        if (index > 0 || more) {
            button(right - 56, footer, 26, "‹", () -> navigate(-1)).active = index > 0 && pending == null;
            button(right - 26, footer, 26, "›", () -> navigate(1)).active = more && pending == null;
            room -= 61;
            label = msg("page", index + 1) + "  ·  " + label;
        }
        if (rows > visible) {
            button(x, footer, 24, "↑", () -> scroll(-visible)).active = offset > 0;
            button(x + 28, footer, 24, "↓", () -> scroll(visible)).active = offset + visible < rows;
        }
        int inset = rows > visible ? 59 : 0;
        var summary = new Caption(x + inset, footer + 6, room - inset, label, MUTED);
        captions.add(summary);
        return summary;
    }

    private void catalog() {
        int categoryW = Math.min(w / 4, 145);
        int modW = Math.min(w / 5, 120);
        int inset = w >= 410 ? 22 : 1;
        int demandW = w >= 460 ? 82 : 28;
        int boundary = right - demandW - 4;
        input = AtlasFormStyle.field(font, x + inset, top, boundary - x - categoryW - modW - 42 - inset, 20, tr("search"));
        input.setHint(Component.literal(msg("search")));
        input.setMaxLength(64);
        input.setValue(search);
        input.setResponder(new SearchTextChange(input.getValue(), s -> {
            search = s;
            catalogPage = offset = 0;
            requestCatalog(310);
            for (var c : cards) c.target.active = false;
        }));
        addRenderableWidget(input);
        button(boundary - 35 - categoryW - modW, top, categoryW, category.isBlank() ? msg("category") : category,
                () -> go(Page.CATEGORY)).selected(!category.isEmpty());
        button(boundary - 31 - modW, top, modW, mod.isBlank() ? msg("mod") : mod,
                () -> go(Page.MOD)).selected(!mod.isEmpty());
        button(boundary - 27, top, 27, stars ? "★" : "☆", () -> { stars = !stars; filter(); })
                .selected(stars).hint(Component.literal(msg("favorites")));
        button(right - demandW, top, demandW, demandW > 28 ? msg("wanted") : "⇄",
                () -> { wanted = !wanted; filter(); }).selected(wanted).hint(Component.literal(msg("wanted_hint")));
        var products = rowsOf(catalog, "Rows");
        var grid = StoreGrid.fit(w, bottom - top - 26);
        int columns = grid.columns(), step = grid.step();
        pager(top + 26, step, Math.ceilDiv(products.size(), columns));
        if (products.isEmpty() && pending == null)
            caption(x + 6, top + 39, w - 12, msg(wanted ? "no_bids" : stars ? "no_favorites" : "empty"), MUTED);
        for (int i = offset * columns; i < Math.min(products.size(), (offset + visible) * columns); i++) {
            var row = products.get(i);
            String id = row.getString("Id");
            int count = cart.count(id);
            String detail = row.getLong("Price") + " CR" + (count > 0 ? "   × " + count : "");
            boolean buying = catalog.getBoolean("Enabled") && row.hasUUID("Contract");
            if (buying) detail = wanted ? msg("bid",row.getLong("Bid")) : detail + "  ·  " + msg("buying",row.getLong("Bid"));
            // Some mods share the vanilla display name, including the translated name of white concrete.
            if (!id.startsWith("minecraft:") && id.indexOf(':') > 0)
                detail += "  ·  " + id.substring(0, id.indexOf(':'));
            String hint = display(id) + "\n" + id + "\n" + row.getString("Category") + "\n" + msg("per", row.getLong("Price"));
            if (row.hasUUID("Contract")) hint += "\n" + msg("bid", row.getLong("Bid"));
            int column = i % columns;
            int left = grid.start(column, w);
            int cell = grid.start(column + 1, w) - left - grid.gap();
            card(x + left, top + 26 + (i / columns - offset) * step, cell, step - 4,
                    id, (cart.favorite(id) ? "★ " : "") + display(id), detail, count > 0 || buying ? TEAL : BRASS,
                    hint, () -> { if (pending == null) showItem(row, false); }).active = pending == null;
        }
        catalogSummary = pages(catalog, msg("results", catalog.getInt("Total")));
    }

    private void options() {
        boolean mods = page == Page.MOD;
        var choices = new ArrayList<String>();
        choices.add("");
        for (var t : catalog.getList(mods ? "Mods" : "Categories", Tag.TAG_STRING)) choices.add(t.getAsString());
        int cols = Math.clamp(w / 145, 2, 4), cw = (w + 4) / cols;
        pager(top, 26, Math.ceilDiv(choices.size(), cols));
        for (int i = offset * cols; i < Math.min(choices.size(), (offset + visible) * cols); i++) {
            String value = choices.get(i);
            String label = value.isEmpty() ? msg(mods ? "all_mods" : "all_categories") : value;
            button(x + i % cols * cw, top + (i / cols - offset) * 26, cw - 4, label,
                    () -> { if (mods) mod = value; else category = value; filter(); })
                    .selected(value.equals(mods ? mod : category));
        }
        pages(new CompoundTag(), msg(mods ? "mod" : "category"));
    }

    private int quantity() { return amount.isEmpty() ? 0 : Integer.parseInt(amount); }

    private void product() {
        String id = item.getString("Id");
        int sell = item.hasUUID("Contract") ? Math.min(w / 3, 170) : 0;
        String prices = msg("per", item.getLong("Price"));
        if (item.getLong("Base") > 0) prices += "   ·   " + msg("base", item.getLong("Base"));
        card(x, top, w - sell - 34, 30, id, display(id), prices, BRASS, id + "\n" + prices, () -> {});
        button(right - 28, top + 5, 28, cart.favorite(id) ? "★" : "☆", () -> {
            String result = cart.toggle(id);
            status = result.isEmpty() ? "" : msg(result);
            rebuildWidgets();
        }).selected(cart.favorite(id)).hint(Component.literal(msg("favorites")));
        if (sell > 0) button(right - sell - 30, top + 5, sell - 6, msg("bid", item.getLong("Bid")),
                () -> supply(item.getUUID("Contract"))).active = pending == null && catalog.getBoolean("Enabled");
        chartY = top + 35;
        chartH = bottom - chartY - 26;
        int qy = bottom - 20;
        button(x, qy, 22, "−", () -> setAmount(quantity() - 1));
        input = AtlasFormStyle.field(font, x + 26, qy, 45, 20, tr("field.Quantity"));
        input.setMaxLength(4);
        input.setFilter(s -> s.matches("[0-9]{0,4}"));
        input.setValue(amount);
        input.setResponder(s -> { amount = s; updateAmount(); });
        addRenderableWidget(input);
        button(x + 75, qy, 22, "+", () -> setAmount(quantity() + 1));
        int toggle = Math.min(115, w / 4);
        button(right - toggle, qy, toggle, text(volume ? "exchange.price" : "exchange.volumes"),
                () -> { volume = !volume; rebuildWidgets(); })
                .hint(Component.literal(msg("volumes_hint"))).active = trades != null;
        int left = x + 101, stack = Math.max(1, icon(id).getMaxStackSize());
        var presets = new LinkedHashSet<>(List.of(1, stack, stack * 4, stack * 16, 4096));
        for (int n : presets) {
            if (left + 49 > right - toggle || n > MasterStoreCart.LIMIT) break;
            button(left, qy, 46, "×" + n, () -> setAmount(n));
            left += 49;
        }
        int width = Math.min(255, w * 2 / 3);
        button(x, footer, w - width - 5, text("back"), this::onClose);
        add = button(right - width, footer, width, "", () -> {
            if (cart.set(id, quantity(), item.getLong("Price"))) go(editingLine ? Page.CART : Page.CATALOG);
            else status = msg("full");
        }).primary();
        updateAmount();
    }

    private void updateAmount() {
        int n = quantity();
        add.active = n > 0 && n <= MasterStoreCart.LIMIT;
        String key = cart.count(item.getString("Id")) > 0 ? "update" : "add";
        String label = add.active ? msg(key, n * item.getLong("Price")) : text("market.quantity_error");
        add.setMessage(Component.literal(label));
        add.hint(Component.literal(label));
    }

    private void setAmount(int n) { input.setValue(Integer.toString(Math.clamp(n, 1, MasterStoreCart.LIMIT))); }

    private void receivers() {
        int map = Math.min(154, w / 3);
        caption(x, top + 6, w - map - 6, text("market.address"), TEXT);
        button(right - map, top, map, text("market.shops_map"), this::openMap)
                .hint(tr("pickup.map_hint")).active = !pickups.isEmpty() && pending == null;
        pager(top + 26, 36, addresses.size());
        for (int i = offset; i < Math.min(rows, offset + visible); i++) {
            var a = addresses.get(i);
            String detail = a.detail();
            if (!a.available()) detail = text("market.address_lost") + " · " + detail;
            card(x, top + 26 + (i - offset) * 36, w, 32, "", a.name(), detail,
                    a.available() ? MUTED : BRASS, a.name() + "\n" + detail, () -> select(a))
                    .active = a.available() && pending == null;
        }
        pages(new CompoundTag(), msg(addresses.isEmpty() ? "no_address" : "pick_address"));
    }

    private void cart() {
        var lines = cart.lines();
        var address = address();
        boolean ready = pending == null;
        long total = lines.stream().mapToLong(line -> line.quantity()*line.price()).sum();
        shortfall = Math.max(0,total-catalog.getLong("Balance"));
        int units = lines.stream().mapToInt(MasterStoreCart.Line::quantity).sum();
        int stacks = lines.stream().mapToInt(line -> AirdropRules.slots(line.quantity(),
                Math.max(1,icon(line.id()).getMaxStackSize()))).sum();
        int step = bottom-top < 175 ? 32 : 36;
        rows = lines.size();
        visible = Math.max(1,(bottom-top-46)/step);
        offset = Math.clamp(offset,0,Math.max(0,rows-visible));
        int controls = right;
        if (!undo.isEmpty()) {
            controls -= 72;
            button(controls,top,72,msg("undo"),() -> {
                cart.clear();
                undo.forEach(line -> cart.set(line.id(),line.quantity(),line.price()));
                undo = List.of();
                requestCatalog(0);
                rebuildWidgets();
            }).active = ready;
        } else if (rows > 0) {
            controls -= 72;
            button(controls,top,72,msg("clear"),() -> {
                undo = lines;
                cart.clear();
                unavailable.clear();
                status = "";
                rebuildWidgets();
            }).active = ready;
        }
        if (rows > visible) {
            controls -= 54;
            button(controls,top,22,"‹",() -> scroll(-visible)).active = offset > 0;
            button(controls+26,top,22,"›",() -> scroll(visible)).active = offset+visible < rows;
        }
        String counts = msg("counts",rows,MasterStoreCart.CAPACITY,units);
        String extra = "  ·  " + msg("stacks",stacks);
        if (font.width(counts+extra) <= controls-x-5) counts += extra;
        caption(x,top+6,controls-x-5,counts,TEXT);
        if (lines.isEmpty()) {
            caption(x + 4, top + 40, w - 8, msg("empty_cart"), MUTED);
            button(x, footer, w, msg("catalog"), () -> go(Page.CATALOG)).primary();
            return;
        }
        for (int i=offset; i<Math.min(rows,offset+visible); i++) {
            var line = lines.get(i);
            int pos = top+25+(i-offset)*step;
            int mid = pos+(step-4)/2;
            boolean missing = unavailable.contains(line.id());
            String name = display(line.id());
            String detail = missing ? msg("missing") : msg("line",line.quantity(),line.price(),line.quantity()*line.price());
            int space = w >= 460 ? 105 : 0;
            int cardWidth = w-117-space;
            card(x,pos,cardWidth,step-4,line.id(),name,space>0 && !missing ? msg("per",line.price()) : detail,
                    missing ? BRASS : MUTED,name+"\n"+line.id()+"\n"+detail+"\n"+msg("edit"),() -> {
                        var row = new CompoundTag();
                        row.putString("Id",line.id());
                        row.putLong("Price",line.price());
                        showItem(row,true);
                    }).active = ready && !missing;
            if (space>0 && !missing) {
                String sum = line.quantity()*line.price()+" CR";
                int length = Math.min(space-12,font.width(sum));
                caption(right-123-length,mid-4,length,sum,BRASS);
            }
            button(right-113,mid-10,22,"−",() -> change(line,-1))
                    .hint(Component.literal(msg("step"))).active = ready && !missing && line.quantity()>1;
            String value = Integer.toString(line.quantity());
            caption(right-73-font.width(value)/2,mid-4,32,value,TEXT);
            button(right-55,mid-10,22,"+",() -> change(line,1))
                    .hint(Component.literal(msg("step"))).active = ready && !missing && line.quantity()<MasterStoreCart.LIMIT;
            button(right-24,mid-10,24,"×",() -> {
                undo = lines;
                cart.remove(line.id());
                unavailable.remove(line.id());
                status = "";
                rebuildWidgets();
            }).hint(Component.literal(msg("remove"))).active = ready;
        }
        int map = Math.min(131,w/3);
        int airWidth = Math.min(140,w/3);
        int room = w-airWidth-5-(pickups.isEmpty() ? 0 : map+5);
        button(right-airWidth,bottom-21,airWidth,msg("air_button",stacks,AirdropRules.CAPACITY),
                () -> checkout(false,true)).hint(Component.literal(msg(stacks>AirdropRules.CAPACITY ? "air_full" : "air_hint")))
                .active = ready && unavailable.isEmpty() && catalog.getBoolean("Enabled") && stacks<=AirdropRules.CAPACITY;
        if (address == null) caption(x,bottom-15,room,msg("pick_address"),MUTED);
        else button(x,bottom-21,room,address.name(),() -> go(Page.ADDRESS))
                .hint(Component.literal(address.name()+"\n"+address.detail())).active = ready;
        if (!pickups.isEmpty()) button(right-map-airWidth-5,bottom-21,map,text("market.shops_map"),this::openMap)
                .hint(tr("pickup.map_hint")).active = ready;
        int width = Math.min(186,w/2);
        caption(x,footer+6,w-width-5,unavailable.isEmpty() ? msg("estimate",total) : msg("missing"),BRASS);
        button(right-width,footer,width,address == null ? text("market.address") : msg("quote"),
                () -> { if (address == null) go(Page.ADDRESS); else checkout(false); }).primary()
                .active = ready && unavailable.isEmpty() && (address == null || catalog.getBoolean("Enabled"));
    }

    private void change(MasterStoreCart.Line line, int n) {
        if (hasShiftDown()) n *= Math.max(1,icon(line.id()).getMaxStackSize());
        cart.set(line.id(),Math.clamp(line.quantity()+n,1,MasterStoreCart.LIMIT),line.price());
        undo = List.of();
        status = "";
        rebuildWidgets();
    }

    private void quote() {
        var address = address();
        String where = address == null ? text("market.address_lost") : address.name() + "  ·  " + address.detail();
        boolean air = quote.getBoolean("Air");
        if (air) where = msg("air")+"  ·  "+quote.getString("Destination");
        caption(x, top + 2, w, where, TEXT);
        caption(x, top + 15, w, msg("cost", quote.getLong("Goods"), quote.getLong("Transport")), BRASS);
        caption(x, top + 28, w, air ? msg("air_hint") : msg("train", quote.getString("TrainName"), quote.getLong("EtaSeconds")), TEAL);
        var lines = rowsOf(quote, "Rows");
        caption(x, top + 41, w, air ? msg("air_fixed") : msg("trips", quote.getInt("Trips"), quote.getLong("Tolls")), MUTED);
        pager(top + 55, 34, lines.size());
        for (int i = offset; i < Math.min(rows, offset + visible); i++) {
            var row = lines.get(i);
            String id = row.getString("Id");
            String name = display(id) + " × " + row.getInt("Quantity") + "  ·  " + msg("per", row.getLong("Price"));
            String detail = msg("source", row.getInt("Stock"), row.getInt("Import"));
            card(x, top + 55 + (i - offset) * 34, w, 30, id, name, detail, MUTED, name + "\n" + detail, () -> {});
        }
        int pay = Math.min(270, w * 2 / 3);
        button(x, footer, w - pay - 5, text("back"), this::onClose);
        boolean funded = quote.getLong("Total") <= quote.getLong("Balance");
        button(right - pay, footer, pay, msg("pay", quote.getLong("Total")), () -> checkout(true)).primary()
                .active = funded && (air || address != null) && pending == null && Util.getMillis() < validUntil;
        if (!funded) status = issue("insufficient_cr");
    }

    private static String orderTitle(CompoundTag row) {
        return "#" + row.getUUID("Id").toString().substring(0,8) + "  ·  " + orderStatus(row) + "  ·  " + row.getLong("Total") + " CR";
    }

    private static String orderStatus(CompoundTag row) {
        if (row.getBoolean("Waiting") && row.getString("Status").equals("DELIVERED"))
            return text("desk.ready");
        if (row.getBoolean("Pickup") && row.getBoolean("CounterKnown") && row.getString("Status").equals("DELIVERED"))
            return text("desk.collected");
        return msg(row.getString("Status"));
    }

    private static int orderColor(CompoundTag row) {
        return switch (row.getString("Status")) {
            case "BLOCKED", "PARTIAL" -> BRASS;
            case "CANCELLED","CANCELLING" -> MUTED;
            case "DELIVERED" -> TEAL;
            default -> 0xff9ad5e2;
        };
    }

    private static int units(CompoundTag row) {
        int total = 0;
        for (Tag item : row.getList("Cart",Tag.TAG_COMPOUND)) total += ((CompoundTag)item).getInt("Quantity");
        return total;
    }

    private static String orderProgress(CompoundTag row) {
        return row.contains("Delivered") ? LogisticsCenterScreen.desk("received",row.getInt("Delivered"),units(row)).getString() : "";
    }

    private static String orderAdvice(CompoundTag row) {
        String status = row.getString("Status");
        if (row.getBoolean("Air")) return switch (status) {
            case "AIR_READY" -> msg("air_collect");
            case "AIR_TRAVEL" -> msg("air_fixed");
            case "CANCELLED" -> msg("air_refund");
            default -> text("desk.collected");
        };
        if ("BLOCKED".equals(status)) {
            String reason = result(row.getString("Problem"));
            return reason.isBlank() || reason.equals(text("error.action_unavailable")) ? msg("check_order") : reason;
        }
        if (row.getBoolean("Waiting")) return msg("collect_here");
        return switch (status) {
            case "DELIVERED" -> row.getBoolean("Pickup")
                    ? row.getBoolean("CounterKnown") ? text("desk.collected") : msg("check_counter") : msg("at_warehouse");
            case "CANCELLED","CANCELLING","PARTIAL" -> msg("closed_hint");
            case "WAITING_TRAIN","QUEUED","IMPORTING","PACKING","LOADING" -> msg("preparing");
            default -> msg("moving");
        };
    }

    private void orders() {
        var list = rowsOf(orders, "Rows");
        int step = height < 300 ? 48 : 56;
        pager(top, step, list.size());
        if (rows == 0 && pending == null) caption(x + 4, top + 15, w - 8, msg("no_orders"), MUTED);
        for (int i = offset; i < Math.min(rows, offset + visible); i++) {
            var row = list.get(i);
            var contents = rowsOf(row, "Cart");
            String id = contents.isEmpty() ? "" : contents.getFirst().getString("Id");
            String product = contents.isEmpty() ? "" : display(id) + " × " + contents.getFirst().getInt("Quantity")
                    + (contents.size() > 1 ? "  +" + (contents.size()-1) : "");
            String info = product + "  →  " + row.getString("Destination");
            String hint = orderTitle(row) + "\n" + info + "\n" + orderAdvice(row) + "\n" + row.getUUID("Id");
            var target = card(x, top + (i - offset) * step, w, step - 4, id, orderTitle(row), info,
                    orderColor(row), hint, () -> { order = row; go(Page.ORDER); });
            orderCards.put(target,row);
        }
        pages(orders, msg("orders_hint"));
    }

    private void detail() {
        boolean map = order.hasUUID("Shipment");
        int room = map ? w - 86 : w;
        if (map) button(right - 81, top, 81, text("map"), () -> track(order));
        caption(x, top + 1, room, orderTitle(order), orderColor(order));
        caption(x, top + 14, room, DATE.format(Instant.ofEpochMilli(order.getLong("Created")))
                + "  ·  " + orderProgress(order), MUTED);
        caption(x, top + 28, w, msg(order.getBoolean("Air") ? "air" : order.getBoolean("Pickup") ? "pickup" : "warehouse") + "  ·  " + order.getString("Destination"), TEXT);
        var advice = font.getSplitter().splitLines(orderAdvice(order), w, net.minecraft.network.chat.Style.EMPTY);
        int next = top + 41;
        for (int i = 0; i < Math.min(3,advice.size()); i++) {
            caption(x, next, w, advice.get(i).getString(), orderColor(order));
            next += 11;
        }
        var lines = rowsOf(order, "Cart");
        int first = Math.max(top + 57, next + 5);
        if (bottom - first >= 56) {
            long goods = lines.stream().mapToLong(r -> r.getLong("Price") * r.getInt("Quantity")).sum();
            caption(x, first, w, msg("cost", goods, order.getLong("Total") - goods), MUTED);
            first += 15;
        }
        pager(first, 36, lines.size());
        for (int i = offset; i < Math.min(rows, offset + visible); i++) {
            var row = lines.get(i);
            String id = row.getString("Id");
            String name = display(id) + " × " + row.getInt("Quantity");
            String detail = msg("line", row.getInt("Quantity"), row.getLong("Price"), row.getLong("Price") * row.getInt("Quantity"));
            var shipments = new StringJoiner(", ");
            for (Tag shipment : row.getList("Shipments",Tag.TAG_INT_ARRAY))
                shipments.add("#" + NbtUtils.loadUUID(shipment).toString().substring(0,8));
            if (shipments.length() > 0) detail = msg("shipments",shipments.toString()) + "  ·  " + detail;
            int pos = first + (i - offset) * 36;
            card(x, pos, w, 32, id, name, detail, BRASS, name + "\n" + detail, () -> {});
        }
        int half = (w - 5) / 2;
        if (order.getBoolean("CanCancel")) button(x, footer, half, msg("cancel"), () -> go(Page.CANCEL));
        button(right - half, footer, half, msg("repeat"), () -> {
            if (cart.size() > 0) go(Page.REPEAT);
            else repeat();
        }).primary();
    }

    private void repeat() {
        if (cart.repeat(order.getList("Cart", Tag.TAG_COMPOUND))) go(Page.CART);
        else status = issue("master_cart_invalid");
    }

    private void confirm() {
        boolean cancel = page == Page.CANCEL;
        caption(x, top + 2, w, orderTitle(order), TEXT);
        int half = (w - 5) / 2;
        button(x, footer, half, text("back"), this::onClose);
        button(right - half, footer, half, msg(cancel ? "cancel" : "replace"), cancel ? this::cancelOrder : this::repeat).primary();
    }

    private void scroll(int delta) {
        if (visible <= 0 || rows <= visible || committing()) return;
        int target = Math.clamp(offset + delta, 0, rows - visible);
        if (offset != target) { offset = target; redraw(); }
    }

    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (vertical == 0 || my < top || my > bottom) return false;
        scroll(vertical < 0 ? 1 : -1);
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (key == 266 || key == 267) {
            scroll(key == 266 ? -visible : visible);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    private String footnote() {
        if (!status.isEmpty()) return status;
        if (pending != null) return text("sync");
        if (page == Page.QUOTE) return msg("expires", Math.max(0, (validUntil - Util.getMillis() + 999) / 1000));
        if (page == Page.ORDER || page == Page.ORDERS) return msg("automatic");
        if (catalog.contains("Enabled") && !catalog.getBoolean("Enabled")) return issue("master_paused");
        if (page == Page.CART) {
            if (!unavailable.isEmpty()) return msg("missing_hint");
            if (shortfall > 0) return msg("shortfall",shortfall);
            return cart.size() == 0 ? "" : msg(w < 410 ? "compact_hint" : "estimate_hint");
        }
        if (page == Page.CATALOG && wanted) return msg("wanted_hint");
        if (page == Page.ITEM) return msg(volume ? "volumes_hint" : "quantity_hint");
        return msg("rail");
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partialTick) {
        background(g, width, height);
        if (page == Page.CATALOG && w >= 410) LogisticsGlyph.SEARCH.draw(g, x + 1, top + 2, 0);
        long now = Util.getMillis();
        boolean reduced = reducedMotion();
        Component hover = null;
        if (page == Page.ITEM) {
            surface(g, x, chartY, w, chartH, PANEL);
            var graph = volume ? trades : chart;
            if (graph != null) hover = graph.render(g, font, x + 7, chartY + 5, w - 14, chartH - 10, mx, my, catalog.getBoolean("Enabled"));
        }
        if (page == Page.CANCEL || page == Page.REPEAT)
            g.drawWordWrap(font, Component.literal(msg(page == Page.CANCEL ? "cancel_confirm" : "replace_confirm")),
                    x + 6, top + 29, w - 12, BRASS);
        for (var c : captions) {
            g.drawString(font, fit(c.text, c.width), c.x, c.y, c.color, false);
            if (mx >= c.x && mx < c.x + c.width && my >= c.y - 1 && my < c.y + 10 && font.width(c.text) > c.width)
                hover = Component.literal(c.text);
        }
        for (var card : cards) {
            var target = card.target;
            int left = target.getX(), pos = target.getY(), cw = target.getWidth(), ch = target.getHeight();
            boolean over = target.isMouseOver(mx, my);
            float amount = target.emphasis(over || target.isFocused(), now, reduced);
            boolean inCart = page == Page.CATALOG && cart.count(card.icon) > 0;
            int base = inCart ? blend(PANEL, TEAL, .075f) : PANEL;
            surface(g, left, pos, cw, ch, blend(base, ACCENT, amount * .11f));
            if (amount > .01f || inCart || target.isFocused()) {
                int half = (int)((ch / 2 - 4) * (inCart || target.isFocused() ? 1 : amount));
                g.fill(left, pos + ch / 2 - half, left + 2, pos + ch / 2 + half, inCart ? TEAL : ACCENT);
            }
            int content = left + (cw >= 195 ? 11 : 7);
            if (!card.icon.isEmpty()) {
                int lift = reduced ? 0 : Math.round(amount * 2);
                g.renderItem(icon(card.icon), content, pos + (ch - 16) / 2 - lift);
                content += cw >= 195 ? 27 : 23;
            }
            int room = cw - (content - left) - 6;
            var entry = orderCards.get(target);
            if (entry != null) {
                int ty = pos + ch / 2 - 17;
                String date = DATE.format(Instant.ofEpochMilli(entry.getLong("Created")));
                String progress = orderProgress(entry);
                boolean wide = font.width(date) + font.width(card.name) + 12 < room;
                if (wide) g.drawString(font,date,content+room-font.width(date),ty,MUTED,false);
                g.drawString(font, fit(card.name,room),content,ty,card.color,false);
                g.drawString(font, fit(card.detail,room),content,ty+12,TEXT,false);
                String note = "BLOCKED".equals(entry.getString("Status"))
                        ? orderAdvice(entry) : wide ? progress : date + "  ·  " + progress;
                if (entry.getBoolean("Waiting") && !"DELIVERED".equals(entry.getString("Status")))
                    note = text("desk.ready") + "  ·  " + note;
                g.drawString(font,fit(note,room),content,ty+24,MUTED,false);
                if (entry.contains("Delivered") && units(entry)>0) {
                    int fill = (int)(room * Math.clamp((double)entry.getInt("Delivered") / units(entry),0,1));
                    g.fill(content,pos+ch-3,content+room,pos+ch-2,EDGE);
                    g.fill(content,pos+ch-3,content+fill,pos+ch-2,card.color);
                }
            } else {
                g.drawString(font, fit(card.name, room), content, pos + ch / 2 - 10, target.active ? TEXT : MUTED, false);
                g.drawString(font, fit(card.detail, room), content, pos + ch / 2 + 2, card.color, false);
            }
            if (over && target.showHint(now)) {
                if (catalogSummary == null || hasShiftDown() || font.width(card.name) > room) {
                    hover = Component.literal(card.hint);
                } else {
                    // Keep the grid clear while browsing. Put metadata beside the page counter.
                    int start = catalogSummary.x + font.width(catalogSummary.text) + 12;
                    int end = catalogSummary.x + catalogSummary.width;
                    String info = card.hint.substring(card.hint.indexOf('\n') + 1).replace("\n", "  ·  ");
                    int infoWidth = font.width(info);
                    if (infoWidth <= end - start)
                        g.drawString(font, info, end - infoWidth, catalogSummary.y, MUTED, false);
                    else hover = Component.literal(card.hint);
                }
            }
        }
        String count = rows > visible ? (offset + 1) + "–" + Math.min(rows, offset + visible) + " / " + rows : "";
        int side = count.isEmpty() ? 0 : font.width(count) + 10;
        String line = footnote();
        g.drawString(font, fit(line,w - side), x, footer + 23, status.isEmpty() ? MUTED : BRASS, false);
        if (side > 0) g.drawString(font, count, right - side + 10, footer + 23, TEAL, false);
        if (my >= footer + 21 && mx >= x && mx <= right) hover = Component.literal(line);
        super.render(g, mx, my, partialTick);
        if (hover != null) g.renderTooltip(font, font.split(hover, Math.min(255,w - 10)), mx, my);
    }

    @Override public boolean isPauseScreen() { return false; }
}
