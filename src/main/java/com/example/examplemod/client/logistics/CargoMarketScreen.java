package com.example.examplemod.client.logistics;

import com.example.examplemod.cargo.center.CenterRequest;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.logistics.CargoMarketLayout.Page;
import com.example.examplemod.client.screen.AtlasFormStyle;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

import static com.example.examplemod.client.logistics.LogisticsSkin.*;

/** Merchant directory → goods → delivered prices. Only the server's quote screen can place an order. */
final class CargoMarketScreen extends Screen implements CenterResponseScreen {
    private static final int PAPER = TEXT, FADED = MUTED, GOLD = ACCENT, MINT = TEAL;
    private static final int OLIVE = blend(PANEL, TEAL, .1f);
    private CompoundTag hoverRow;
    private long hoverSince;
    private final LogisticsCenterScreen parent;
    private final List<CompoundTag> products = new ArrayList<>(), offers = new ArrayList<>(), shops = new ArrayList<>();
    private final List<CompoundTag> warehouses = new ArrayList<>(), pickupPoints = new ArrayList<>();
    private final Map<String, ItemStack> icons = new HashMap<>();
    private Page view = Page.SHOPS;
    private CargoMarketLayout layout;
    private CompoundTag product, shop, prepared;
    private String search = "", filter = "", quantity = "1", destination = "", error = "";
    private UUID request, checkout, after;
    private long sent, sendAt, quoteAt, entered;
    private int page, scroll, cursor = -1, savedScroll, catalogScroll;
    private boolean moreProducts, compared, pickup, chooseDefault, mapOpen;
    private EditBox input;

    CargoMarketScreen(LogisticsCenterScreen parent) {
        super(tr("market.title"));
        this.parent = parent;
        schedule(0);
    }

    /** Enter the public city shop. The market response rechecks the published address before selection. */
    CargoMarketScreen(LogisticsCenterScreen parent, CompoundTag exchange) {
        this(parent);
        shop = new CompoundTag();
        shop.putString("Value",exchange.getString("Shop"));
        shop.putString("Name",exchange.getString("CityName"));
        view = Page.PRODUCTS;
        cityCounter = exchange.getString("Counter");
        chooseDefault = true;
    }
    private String cityCounter = "";

    @Override protected void init() {
        if (mapOpen) {
            mapOpen = false;
            if (product != null && !compared) compare();
            if (product == null && busy()) schedule(0);
        }
        layout = CargoMarketLayout.of(width, height, view);
        int x = layout.x(), right = layout.right(), w = layout.width();
        int sell = w >= 390 ? 102 : 78;
        int map = w >= 390 ? 102 : 31;
        input = null;
        switch (view) {
            case SHOPS -> {
                int orders=w>=390?100:75;
                button(right-sell-orders-5,19,orders,tr("market.projects"),
                        ()->minecraft.setScreen(new com.example.examplemod.client.screen.BoardExchangeScreen(this)),
                        6,"market.projects_hint").primary();
                button(right - sell, 19, sell, tr("market.sell"), parent::openMarketSeller, 6, "market.sell_short");
                int catalog = Math.min(154, w / 2);
                searchField(x, w - catalog - 6, filter);
                button(right - catalog, 59, catalog, tr("market.all_offers"), () -> openShop(null),
                        6, "market.all_stock").primary();
            }
            case PRODUCTS -> {
                addressButton(right, 19);
                int stores = Math.min(111, w / 3);
                button(x, 59, stores, tr("market.stores"), this::onClose, 12, "market.store_hint");
                searchField(x + stores + 6, w - stores - sell - 12, search);
                button(right - sell, 59, sell, tr("market.sell"), parent::openMarketSeller, 6, "market.sell_short");
            }
            case ADDRESSES -> {
                searchField(x, w - map - 6, filter);
                mapButton(right - map, map);
            }
            case OFFERS -> {
                button(x, 59, 24, Component.literal("−"), () -> setQuantity(number() - 1), -1, "market.less");
                input = AtlasFormStyle.field(font, x + 27, 60, 42, 20, tr("field.Quantity"));
                input.setMaxLength(4);
                input.setFilter(value -> value.matches("[0-9]{0,4}"));
                input.setValue(quantity);
                input.setTooltip(Tooltip.create(tr("market.quantity_hint")));
                input.setResponder(value -> { quantity = value; compare(); });
                input.setEditable(checkout == null);
                addRenderableWidget(input);
                // The edit box may have changed without re-initializing the buttons.
                button(x + 72, 59, 24, Component.literal("+"), () -> setQuantity(number() + 1), -1, "market.more");
                int start = x + 103;
                var item = stack(product);
                if (w >= 472 && !item.isEmpty() && item.getMaxStackSize() > 1) {
                    int size = Math.min(4096, item.getMaxStackSize());
                    button(start, 59, 46, Component.literal("×" + size), () -> setQuantity(size), -1, "market.stack_size");
                    start += 52;
                }
                var address = button(start, 59, right - map - start - 6, Component.literal(warehouseName()),
                        this::selectWarehouse, pickup ? 7 : 5, "market.address_hint");
                if (destination.isBlank()) address.primary();
                mapButton(right - map, map);
            }
        }
        button(x, height - 31, 77, tr("back"), this::onClose, 18,
                view == Page.ADDRESSES ? "market.back_picker" : view == Page.OFFERS ? "market.back_hint" : "setup_route.back_hint").active = true;
        if (view == Page.PRODUCTS && (page > 0 || moreProducts)) {
            button(right - 111, height - 31, 31, Component.literal("‹"), () -> changePage(-1), 18,
                    "market.previous_hint").active = page > 0 && !busy();
            button(right - 75, height - 31, 31, Component.literal("›"), () -> changePage(1), 19,
                    "market.next_hint").active = moreProducts && !busy();
        }
        if (view != Page.ADDRESSES)
            button(right - 31, height - 31, 31, Component.literal("↻"), this::refresh, 16, "market.redo");
    }

    private ActionButton button(int x, int y, int w, Component label, Runnable action, int glyph, String hint) {
        var b = addRenderableWidget(new ActionButton(x, y, w, 22, label, action, glyph).hint(tr(hint)));
        b.active = checkout == null;
        return b;
    }

    private void searchField(int x, int w, String current) {
        input = AtlasFormStyle.field(font, x, 60, w, 20, tr("search"));
        input.setMaxLength(64);
        input.setHint(tr("search"));
        input.setValue(current);
        input.setResponder(new SearchTextChange(input.getValue(), value -> {
            scroll = 0;
            cursor = -1;
            if (view == Page.PRODUCTS) {
                search = value;
                page = 0;
                products.clear();
                moreProducts = false;
                schedule(350);
            } else filter = value;
        }));
        addRenderableWidget(input);
    }

    private void mapButton(int x, int size) {
        var map = button(x, 59, size, size < 50 ? Component.empty() : tr("market.shops_map"),
                this::openPickupMap, 1, "pickup.map_hint");
        map.active = checkout == null && !pickupPoints.isEmpty();
    }

    private void addressButton(int right, int y) {
        int w = addressWidth();
        int map = layout.width() >= 472 ? 91 : 30;
        var entry = button(right - w, y, w - map - 5, Component.literal(warehouseName()), this::selectWarehouse,
                pickup ? 7 : 5, "market.address_hint");
        if (destination.isBlank()) entry.primary();
        button(right - map, y, map, map < 50 ? Component.empty() : tr("market.shops_map"),
                this::openPickupMap, 1, "pickup.map_hint").active = !pickupPoints.isEmpty();
    }

    private int addressWidth() { return Math.min(270, layout.width() / 2 + 11); }

    private int number() { return quantity.isEmpty() ? 0 : Integer.parseInt(quantity); }
    private void setQuantity(int value) {
        quantity = Integer.toString(Math.clamp(value, 1, 4096));
        compare();
        rebuildWidgets();
    }

    private void show(Page next) {
        view = next;
        entered = Util.getMillis();
        cursor = -1;
        scroll = 0;
        filter = "";
        rebuildWidgets();
    }

    private void openShop(CompoundTag selected) {
        shop = selected;
        page = 0;
        cityCounter = destination = search = "";
        pickup = false;
        chooseDefault = true;
        products.clear();
        moreProducts = false;
        warehouses.clear();
        pickupPoints.clear();
        schedule(0);
        show(Page.PRODUCTS);
    }

    private void changePage(int change) {
        if (busy() || change < 0 && page == 0 || change > 0 && !moreProducts) return;
        page += change;
        scroll = 0;
        cursor = -1;
        products.clear();
        schedule(0);
        rebuildWidgets();
    }

    private void refresh() {
        if (view == Page.OFFERS) compare();
        else schedule(0);
    }

    private CompoundTag destinationRow() {
        return (pickup ? pickupPoints : warehouses).stream()
                .filter(row -> destination.equals(row.getString("Value")) && !row.getBoolean("Unavailable"))
                .findFirst().orElse(null);
    }

    private String warehouseName() {
        var row = destinationRow();
        return row == null ? text("market.address") : row.getString("Name");
    }

    private String addressLine(CompoundTag row) {
        if (!row.contains("Location")) return text("market.warehouse");
        var location = row.getCompound("Location");
        var pos = BlockPos.of(location.getLong("Pos"));
        String dimension = location.getString("Dimension");
        String prefix = dimension.equals("minecraft:overworld") ? "" : dimension.substring(dimension.indexOf(':') + 1) + " · ";
        String address = row.getString("Address");
        return (address.isBlank() ? "" : address + " · ") + prefix + pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private void selectWarehouse() {
        savedScroll = scroll;
        show(Page.ADDRESSES);
    }

    private void chooseAddress(CompoundTag row) {
        if (row.getBoolean("Unavailable")) return;
        destination = row.getString("Value");
        pickup = row.contains("Location");
        chooseDefault = false;
        error = "";
        if (product != null) compare();
        show(product == null ? Page.PRODUCTS : Page.OFFERS);
        if (product == null) scroll = savedScroll;
    }

    private void openPickupMap() {
        if (minecraft.player == null || pickupPoints.isEmpty()) return;
        if (view == Page.PRODUCTS) savedScroll = scroll;
        // The map becomes the packet recipient while it is open. Supersede any partial comparison.
        if (busy() && product != null) invalidateComparison();
        mapOpen = true;
        LogisticsMapOverlay.openPickup(parent, this, pickupPoints, selected -> {
            // init() also resumes any catalog request answered while the map was open.
            minecraft.setScreen(this);
            chooseAddress(selected);
        });
    }

    private void invalidateComparison() {
        compared = false;
        request = checkout = after = null;
        sendAt = quoteAt = 0;
        prepared = null;
        error = "";
        offers.clear();
        cursor = -1;
        scroll = 0;
    }

    private void compare() {
        invalidateComparison();
        if (number() < 1 || number() > 4096) error = text("market.quantity_error");
        else if (!destination.isBlank()) schedule(300);
    }

    private boolean busy() { return request != null || sendAt != 0 || checkout != null; }

    private void schedule(long delay) {
        request = null;
        error = "";
        sendAt = Util.getMillis() + delay;
    }

    @Override public void tick() {
        long now = Util.getMillis();
        if (prepared != null && now >= quoteAt) {
            var snapshot = prepared.getCompound("Checkout");
            var values = prepared.getCompound("Values");
            var id = checkout;
            checkout = null;
            prepared = null;
            for (var raw : snapshot.getList("Forms", 10)) {
                var form = (CompoundTag) raw;
                if (!"BUY".equals(form.getString("Action"))) continue;
                parent.focusObject("offer", id);
                var screen = new CenterActionScreen(parent, form, snapshot, values);
                minecraft.setScreen(screen);
                screen.requestPreference("CHEAPEST");
                return;
            }
            // The listing vanished or can no longer be bought. Discard its stale delivered price.
            invalidateComparison();
            error = text("object_unavailable");
            rebuildWidgets();
        }
        if (request != null && CenterPresentation.timedOut(sent, now)) {
            request = checkout = null;
            error = text("timeout");
            rebuildWidgets();
        }
        if (request != null || sendAt == 0 || sendAt > now || minecraft.getConnection() == null) return;
        sendAt = 0;
        request = UUID.randomUUID();
        sent = now;
        var data = new CompoundTag();
        data.putUUID("Request", request);
        data.putString("Action", "MARKET");
        data.putString("Section", "market");
        if (shop != null) data.putString("Shop", shop.getString("Value"));
        data.putString("Search", search);
        data.putInt("Page", page);
        if (product != null) data.putString("Product", product.getString("Product"));
        if (after != null) data.putUUID("After", after);
        if (checkout != null) data.putUUID("Checkout", checkout);
        if (product != null) {
            var values = new CompoundTag();
            values.putString("Destination", destination);
            values.putString("Pickup", Boolean.toString(pickup));
            values.putString("Quantity", quantity);
            data.put("Values", values);
        }
        PacketDistributor.sendToServer(new CenterRequest(data));
    }

    @Override public void accept(CompoundTag data) {
        if (request == null || !data.hasUUID("Request") || !request.equals(data.getUUID("Request"))) return;
        request = null;
        if (data.getBoolean("Unchanged")) {
            schedule(300);
            return;
        }
        if (shop != null && !shop.getString("Value").equals(data.getString("Shop"))) {
            checkout = null;
            error = text("object_unavailable");
            rebuildWidgets();
            return;
        }
        read(data, "Warehouses", warehouses);
        read(data, "PickupPoints", pickupPoints);
        if (shop != null) pickupPoints.removeIf(row -> !shop.getString("Value").equals(row.getString("Shop")));
        if (!destination.isBlank() && destinationRow() == null) {
            destination = "";
            pickup = false;
            invalidateComparison();
            error = text("market.address_lost");
            if (product != null) {
                rebuildWidgets();
                return;
            }
        }
        if (checkout != null) {
            // MARKET and QUOTE_BUY share the server's four-tick read limit.
            prepared = data;
            quoteAt = Util.getMillis() + 350;
            return;
        }
        if (chooseDefault) {
            chooseDefault = false;
            var address = CenterPresentation.defaultDestination(cityCounter, pickupPoints, warehouses);
            if (address != null) {
                pickup = address.contains("Location");
                destination = address.getString("Value");
            } else if (!cityCounter.isBlank()) {
                error = text("market.address_lost");
            }
        }
        if (product == null) {
            cityCounter = "";
            read(data, "Shops", shops);
            read(data, "Rows", products);
            icons.clear();
            page = data.getInt("Page");
            moreProducts = data.getBoolean("More");
        } else {
            for (var raw : data.getList("Rows", 10)) offers.add((CompoundTag) raw);
            if (data.hasUUID("After")) after = data.getUUID("After");
            if (data.getBoolean("More") && data.hasUUID("After")) {
                schedule(250);
                return;
            }
            compared = true;
            offers.sort(Comparator.comparingLong(row -> row.contains("Total") ? row.getLong("Total") : Long.MAX_VALUE));
        }
        // Keep the search or amount input focused after the server refreshes the cards.
        boolean editing = input != null && input.isFocused();
        int caret = editing ? input.getCursorPosition() : 0;
        rebuildWidgets();
        if (editing && input != null) {
            setFocused(input);
            input.moveCursorTo(Math.min(caret, input.getValue().length()), false);
        }
    }

    private static void read(CompoundTag data, String key, List<CompoundTag> target) {
        target.clear();
        for (var row : data.getList(key, 10)) target.add((CompoundTag) row);
    }

    private static String shopName(CompoundTag row) {
        return CenterText.ownerLabel(row.getString("Value"), row.getString("Name"), key -> Component.translatable(key).getString());
    }

    private static String pickupOwner(CompoundTag row) {
        return CenterText.ownerLabel(row.getString("Shop"), row.getString("Owner"), key -> Component.translatable(key).getString());
    }

    private List<CompoundTag> rows() {
        if (view == Page.PRODUCTS) return products;
        if (view == Page.OFFERS) return compared ? offers : List.of();
        String needle = filter.strip().toLowerCase(Locale.ROOT);
        if (view == Page.SHOPS) return needle.isEmpty() ? shops : shops.stream()
                .filter(row -> shopName(row).toLowerCase(Locale.ROOT).contains(needle)).toList();
        return java.util.stream.Stream.concat(pickupPoints.stream(), warehouses.stream())
                .filter(row -> needle.isEmpty() || (row.getString("Name") + " " + pickupOwner(row) + " " +
                        addressLine(row)).toLowerCase(Locale.ROOT).contains(needle))
                .sorted(Comparator.comparing(row -> row.getBoolean("Unavailable"))).toList();
    }

    private String headline() {
        return switch (view) {
            case SHOPS -> text("market.stores");
            case PRODUCTS -> shop != null ? shopName(shop) : title.getString();
            case ADDRESSES -> text("market.address");
            case OFFERS -> itemName(product).getString() + " × " + quantity;
        };
    }

    private String marketHint() {
        if (view == Page.SHOPS) return text("market.subtitle");
        if (view == Page.ADDRESSES) return shop == null ? text("market.address_hint") : shopName(shop);
        var row = destinationRow();
        if (row == null) return text("market.select_address");
        String prefix = pickup ? text("market.pickup") : text("market.warehouse");
        return prefix + " · " + (pickup ? addressLine(row) : row.getString("Name"));
    }

    @Override public void render(GuiGraphics g, int mx, int my, float dt) {
        background(g, width, height);
        int x = layout.x(), w = layout.width();
        surface(g, x, 8, w, 44, PANEL);
        if (view == Page.OFFERS) drawItem(g, product, x + 10, 18, 1.5f);
        else badge(g, x + 9, 17, view == Page.ADDRESSES ? 7 : 6, GOLD);
        int heading = w - 54 - switch (view) {
            case SHOPS -> w >= 390 ? 207 : 158;
            case PRODUCTS -> addressWidth();
            default -> 0;
        };
        String hint = marketHint();
        g.drawString(font, fit(headline(), heading), x + 43, 18, PAPER, false);
        g.drawString(font, fit(hint, heading), x + 43, 33, FADED, false);
        var list = rows();
        int limit = layout.maxScroll(list.size());
        scroll = Math.clamp(scroll, 0, limit);
        int hover = layout.hit(mx, my, scroll, list.size());
        var current = hover < 0 ? null : list.get(hover);
        if (hoverRow != current) {
            hoverRow = current;
            hoverSince = Util.getMillis();
        }
        g.enableScissor(x, layout.top(), layout.right(), layout.bottom());
        int first = scroll / layout.step() * layout.columns();
        for (int i = first; i < list.size(); i++) {
            int y = layout.y(i, scroll);
            if (y >= layout.bottom()) break;
            drawCard(g, list.get(i), i, layout.left(i), y, i == hover || i == cursor);
        }
        String status = status();
        if (list.isEmpty()) {
            String message = !status.isEmpty() ? status :
                    !filter.isBlank() || !search.isBlank() && view == Page.PRODUCTS ? text("market.search_none") :
                    view == Page.ADDRESSES ? text("market.no_receiver") :
                    view == Page.PRODUCTS && shop != null ? text("market.store_empty") : text("market.empty");
            g.drawWordWrap(font, Component.literal(message), x + 10, layout.top() + 12, w - 20, FADED);
        }
        g.disableScissor();
        if (limit > 0) {
            int viewport = layout.bottom() - layout.top();
            int thumb = Math.max(12, viewport * viewport / (viewport + limit));
            int y = layout.top() + (viewport - thumb) * scroll / limit;
            g.fill(layout.right() + 4, y, layout.right() + 6, y + thumb, GOLD);
        }
        if (!list.isEmpty()) {
            int available = w - (view == Page.PRODUCTS && (page > 0 || moreProducts) ? 205 : 125);
            String message = status.isEmpty() && view == Page.OFFERS && offers.getFirst().contains("Total")
                    ? text("market.choose_offer") : status;
            if (view == Page.PRODUCTS && (page > 0 || moreProducts) && message.isEmpty()) message = "· " + (page + 1) + " ·";
            g.drawString(font, fit(message, available), x + 86, height - 24, error.isEmpty() ? FADED : GOLD, false);
        }
        super.render(g, mx, my, dt);
        if (hover >= 0 && Util.getMillis() - hoverSince >= 320) {
            String tooltip = details(list.get(hover));
            g.renderTooltip(font, font.split(Component.literal(tooltip), Math.min(300, w - 24)), mx, my);
        } else if (mx >= x && mx < x + heading + 43 && my >= 8 && my < 52) {
            g.renderTooltip(font, font.split(Component.literal(headline() + "\n" + hint), w - 24), mx, my);
        }
    }

    private String status() {
        if (view == Page.ADDRESSES) return "";
        if (!error.isBlank()) return error;
        if (checkout != null) return text("market.quote");
        if (busy()) return text(view == Page.OFFERS ? "market.offers_loading" : "loading");
        if (view == Page.OFFERS && destination.isBlank()) return text("market.select_address");
        return "";
    }

    private void drawCard(GuiGraphics g, CompoundTag row, int i, int x, int y, boolean hover) {
        int w = layout.cardWidth();
        boolean best = view == Page.OFFERS && i == 0 && row.contains("Total");
        boolean blocked = row.contains("Problem") || row.getBoolean("Unavailable");
        boolean selected = view == Page.ADDRESSES && destination.equals(row.getString("Value"));
        int base = selected || best ? OLIVE : PANEL;
        float reveal = reducedMotion() ? 1 : CenterPresentation.ease(Util.getMillis() - entered - 24L * (i % layout.columns()), 180);
        float amount = !hover || blocked ? 0 : reducedMotion() || row != hoverRow ? 1 :
                CenterPresentation.ease(Util.getMillis() - hoverSince, 145);
        surface(g, x, y, w, layout.cardHeight(), blend(base, GOLD, amount * .11f));
        if (selected || best || hover) {
            int end = y + 5 + (int) ((layout.cardHeight() - 10) * reveal);
            g.fill(x, y + 5, x + 2, end, best || selected ? MINT : GOLD);
        }
        String name = row.getString("Name");
        switch (view) {
            case SHOPS -> {
                int count = 0;
                for (var point : pickupPoints) if (point.getString("Shop").equals(row.getString("Value"))) count++;
                shopPortrait(g, row, x + 9, y + 9);
                line(g, shopName(row), x + 42, y + 11, w - 51, PAPER);
                line(g, market("offer_count", row.getInt("Offers")), x + 42, y + 26, w - 51, GOLD);
                line(g, count == 0 ? text("market.store_none") : market("store_count", count),
                        x + 12, y + 48, w - 24, count > 0 ? MINT : FADED);
            }
            case PRODUCTS -> {
                drawItem(g, row, x + 10, y + 12 - (reducedMotion() ? 0 : Math.round(2 * amount)), 1.5f);
                line(g, itemName(row).getString(), x + 41, y + 13, w - 49, PAPER);
                line(g, market("offer_count", row.getInt("Offers")), x + 41, y + 28, w - 49, FADED);
                line(g, market("from", row.getLong("Price")), x + 11, y + 51, w - 20, GOLD);
            }
            case ADDRESSES -> {
                badge(g, x + 9, y + 9, blocked ? 13 : selected ? 20 : row.contains("Location") ? 7 : 5, GOLD);
                line(g, name, x + 42, y + 10, w - 50, PAPER);
                line(g, row.contains("Location") ? pickupOwner(row) : text("market.warehouse"),
                        x + 42, y + 25, w - 50, FADED);
                line(g, blocked ? text("pickup.temporarily_unavailable") : row.contains("Location") ? addressLine(row) : text("market.address"),
                        x + 11, y + 42, w - 22, blocked ? GOLD : MINT);
            }
            case OFFERS -> {
                line(g, row.getString("Seller"), x + 12, y + 10, w - 24, PAPER);
                String goods = market("price_for", number(), row.getLong("Price"));
                String info = row.contains("Total") ? market("delivery", row.getLong("Delivery"))
                        : market("remaining", row.getInt("Remaining"));
                line(g, goods + " · " + info, x + 12, y + 26, w - 24, FADED);
                if (!row.contains("Total")) {
                    line(g, result(row.getString("Problem")), x + 12, y + 51, w - 24, GOLD);
                } else {
                    String total = row.getLong("Total") + " CR";
                    String action = text(hover ? "market.check" : best && offers.size() > 1 ? "market.best" : "market.price_label");
                    int size = font.width(total);
                    line(g, total, x + 12, y + 53, w - 24, MINT);
                    String label = fit(action, w - size - 48);
                    g.drawString(font, label, x + w - font.width(label) - 30, y + 53, GOLD, false);
                    if (size + 48 < w) LogisticsGlyph.NEXT.draw(g, x + w - 24, y + 49, hover ? 1 : 0);
                }
            }
        }
    }

    private void shopPortrait(GuiGraphics g, CompoundTag row, int x, int y) {
        String key = row.getString("Value");
        if (key.startsWith("PLAYER/")) {
            try {
                var id = UUID.fromString(key.substring("PLAYER/".length()));
                var connection = minecraft.getConnection();
                var info = connection == null ? null : connection.getPlayerInfo(id);
                PlayerFaceRenderer.draw(g, info == null ? DefaultPlayerSkin.get(id) : info.getSkin(), x, y, 26);
                return;
            } catch (IllegalArgumentException ignored) {
                // Older shop identifiers have no UUID and use a generic portrait.
            }
        }
        badge(g, x, y, switch (row.getString("OwnerKind")) {
            case "COMPANY" -> 12;
            case "CITY" -> 23;
            default -> 6;
        }, GOLD);
    }

    private void line(GuiGraphics g, String value, int x, int y, int w, int color) {
        g.drawString(font, fit(value, w), x, y, color, false);
    }

    private void drawItem(GuiGraphics g, CompoundTag row, int x, int y, float scale) {
        var item = stack(row);
        if (item.isEmpty()) {
            badge(g, x, y, 7, GOLD);
            return;
        }
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.renderItem(item, 0, 0);
        g.pose().popPose();
    }

    private String details(CompoundTag row) {
        return switch (view) {
            case SHOPS -> shopName(row) + "\n" + text("market.store_hint");
            case PRODUCTS -> itemName(row).getString() + "\n" + text("market.unit_price");
            case ADDRESSES -> row.getString("Name") + "\n" + addressLine(row) +
                    (row.getBoolean("Unavailable") ? "\n" + text("pickup.temporarily_unavailable") : "");
            case OFFERS -> row.getString("Seller") + "\n" + market("offer_terms", row.getLong("Price"), row.getInt("Remaining")) +
                    "\n" + (row.contains("Total") ? market("total", row.getLong("Total")) + "\n" +
                    warehouseName() + " · " + marketHint() + "\n" + text("market.open_offer_hint") : result(row.getString("Problem")));
        };
    }

    private ItemStack stack(CompoundTag row) {
        var cached = icons.get(row.getString("Product"));
        if (cached != null) return cached;
        if (minecraft.level == null) return ItemStack.EMPTY;
        var item = ItemStack.parseOptional(minecraft.level.registryAccess(), row.getCompound("Item"));
        icons.put(row.getString("Product"), item);
        return item;
    }

    private Component itemName(CompoundTag row) {
        var item = stack(row);
        return item.isEmpty() ? Component.literal(row.getString("Name")) : item.getHoverName();
    }

    private static String market(String key, Object... args) {
        return Component.translatable("ccec.center.market." + key, args).getString();
    }

    private void activate(CompoundTag row) {
        if (checkout != null || row.getBoolean("Unavailable")) return;
        switch (view) {
            case SHOPS -> openShop(row);
            case PRODUCTS -> {
                product = row;
                catalogScroll = scroll;
                quantity = "1";
                savedScroll = scroll;
                compare();
                show(destination.isBlank() ? Page.ADDRESSES : Page.OFFERS);
            }
            case ADDRESSES -> chooseAddress(row);
            case OFFERS -> {
                if (!compared || !row.contains("Total") || !row.hasUUID("Id")) return;
                checkout = row.getUUID("Id");
                schedule(0);
                rebuildWidgets();
            }
        }
        CommunityFx.sound("map_navigation");
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) {
            var list = rows();
            int hit = layout.hit(x, y, scroll, list.size());
            if (hit >= 0) {
                activate(list.get(hit));
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (y < layout.top() || y >= layout.bottom()) return super.mouseScrolled(x, y, horizontal, vertical);
        scroll = Math.clamp(scroll - (int) (vertical * 36), 0, layout.maxScroll(rows().size()));
        cursor = -1;
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (getFocused() == null || key == 264 && input != null && input.isFocused()) {
            var list = rows();
            if (!list.isEmpty() && key >= 262 && key <= 265) {
                int step = switch (key) { case 262 -> 1; case 263 -> -1; case 264 -> layout.columns(); default -> -layout.columns(); };
                cursor = cursor < 0 ? 0 : Math.clamp(cursor + step, 0, list.size() - 1);
                setFocused(null);
                scroll = layout.reveal(cursor, scroll);
                return true;
            }
            if ((key == 257 || key == 335) && cursor >= 0 && cursor < list.size()) {
                if (claimActivationKey(key)) activate(list.get(cursor));
                return true;
            }
        }
        if (key == 258) cursor = -1;
        return super.keyPressed(key, scan, mods);
    }

    @Override public void onClose() {
        switch (view) {
            case SHOPS -> minecraft.setScreen(parent);
            case PRODUCTS -> {
                shop = null;
                destination = search = "";
                page = 0;
                pickup = chooseDefault = false;
                shops.clear();
                schedule(0);
                show(Page.SHOPS);
            }
            case OFFERS -> backToProducts();
            case ADDRESSES -> {
                if (product != null && destination.isBlank()) backToProducts();
                else {
                    show(product == null ? Page.PRODUCTS : Page.OFFERS);
                    scroll = savedScroll;
                }
            }
        }
    }

    private void backToProducts() {
        invalidateComparison();
        product = null;
        schedule(0);
        show(Page.PRODUCTS);
        scroll = catalogScroll;
    }

    @Override public boolean isPauseScreen() { return false; }
}
