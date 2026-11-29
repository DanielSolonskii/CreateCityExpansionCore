package com.example.examplemod.client.logistics;

import com.example.examplemod.cargo.center.CenterRequest;
import com.example.examplemod.client.screen.AtlasFormStyle;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

import static com.example.examplemod.client.logistics.LogisticsSkin.*;

final class CargoMarketScreen extends Screen implements CenterResponseScreen {
    private final LogisticsCenterScreen parent;
    private final List<CompoundTag> products = new ArrayList<>(), offers = new ArrayList<>(), warehouses = new ArrayList<>();
    private final List<CompoundTag> pickupPoints = new ArrayList<>();
    private boolean pickup;
    private final Map<String, ItemStack> icons = new HashMap<>();
    private CompoundTag product;
    private String search = "", quantity = "1", destination = "", error = "";
    private UUID request, checkout, after;
    private long sent, sendAt;
    private int page, scroll, left, panelWidth;
    private boolean moreProducts, comparing, compared;

    CargoMarketScreen(LogisticsCenterScreen parent) {
        super(tr("market.title"));
        this.parent = parent;
        sendAt = Util.getMillis();
    }

    @Override protected void init() {
        panelWidth = Math.min(680, width - 24);
        left = (width - panelWidth) / 2;
        if (product == null) {
            EditBox field = AtlasFormStyle.field(font, left, 61, panelWidth - 104, 20, tr("search"));
            field.setMaxLength(64);
            field.setHint(tr("search"));
            field.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tr("market.search_hint")));
            field.setValue(search);
            field.setResponder(value -> {
                search = value;
                page = scroll = 0;
                products.clear();
                moreProducts = false;
                schedule(350);
            });
            addRenderableWidget(field);
            addRenderableWidget(new ActionButton(left + panelWidth - 96, 61, 96, 20, tr("market.sell"),
                    () -> parent.openMarketSeller(), 6).hint(tr("market.sell_hint")));
            var prev = addRenderableWidget(new ActionButton(left + panelWidth - 88, height - 30, 40, 21,
                    Component.literal("‹"), () -> changePage(-1)).hint(tr("market.previous_hint")));
            var next = addRenderableWidget(new ActionButton(left + panelWidth - 40, height - 30, 40, 21,
                    Component.literal("›"), () -> changePage(1)).hint(tr("market.next_hint")));
            prev.active = page > 0;
            next.active = moreProducts;
        } else {
            int actionWidth = Math.min(120, panelWidth / 3);
            EditBox count = AtlasFormStyle.field(font, left, 61, 51, 20, tr("field.Quantity"));
            count.setMaxLength(4);
            count.setFilter(value -> value.matches("[0-9]{0,4}"));
            count.setValue(quantity);
            count.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tr("market.quantity_hint")));
            count.setResponder(value -> { quantity = value; invalidateComparison(); });
            addRenderableWidget(count);
            int pickupWidth = Math.min(120, (panelWidth - actionWidth - 63) / 2);
            var pickupButton = addRenderableWidget(new ActionButton(left + panelWidth - actionWidth - pickupWidth - 4,
                    61, pickupWidth, 20, tr("pickup.map"), this::openPickupMap, 7).hint(tr("pickup.map_hint")));
            pickupButton.active = !pickupPoints.isEmpty();
            var warehouse = addRenderableWidget(new ActionButton(left + 57, 61, panelWidth - actionWidth - pickupWidth - 67, 20,
                    Component.literal(warehouseName()), this::selectWarehouse, 5));
            warehouse.active = !warehouses.isEmpty();
            warehouse.hint(tr("market.warehouse_hint"));
            var compare = addRenderableWidget(new ActionButton(left + panelWidth - actionWidth, 61, actionWidth, 20,
                    tr("market.compare"), this::compare).primary().hint(tr("market.compare_hint")));
            compare.active = !destination.isBlank() && checkout == null && request == null && !comparing;
        }
        addRenderableWidget(new ActionButton(left, height - 30, 85, 21, tr("back"), this::onClose)
                .hint(tr(product == null ? "setup_route.back_hint" : "market.back_hint")));
    }

    private void changePage(int change) {
        page += change;
        scroll = 0;
        schedule(0);
    }

    private String warehouseName() {
        return (pickup ? pickupPoints : warehouses).stream().filter(row -> destination.equals(row.getString("Value")))
                .map(row -> row.getString("Name")).findFirst().orElse(text("market.no_warehouse"));
    }

    private void selectWarehouse() {
        int next = 0;
        for (int i = 0; i < warehouses.size(); i++) {
            if (destination.equals(warehouses.get(i).getString("Value"))) next = (i + 1) % warehouses.size();
        }
        pickup = false;
        destination = warehouses.get(next).getString("Value");
        invalidateComparison();
        rebuildWidgets();
    }

    private void openPickupMap() {
        LogisticsMapOverlay.openPickup(parent, this, pickupPoints, selected -> {
            pickup = true;
            destination = selected.getString("Value");
            invalidateComparison();
            minecraft.setScreen(this);
            compare();
        });
    }
    private void invalidateComparison() {
        if (!comparing && !compared && checkout == null) return;
        comparing = compared = false;
        checkout = null;
        offers.clear();
        after = null;
        scroll = 0;
        schedule(0);
    }

    private void compare() {
        if (quantity.isBlank() || Integer.parseInt(quantity) < 1 || Integer.parseInt(quantity) > 4096) {
            error = text("invalid_number");
            return;
        }
        comparing = true;
        compared = false;
        offers.clear();
        after = null;
        scroll = 0;
        schedule(0);
        rebuildWidgets();
    }

    private void schedule(long delay) {
        request = null;
        error = "";
        sendAt = Util.getMillis() + delay;
    }

    @Override public void tick() {
        long now = Util.getMillis();
        if (request != null && CenterPresentation.timedOut(sent, now)) {
            request = null;
            checkout = null;
            comparing = false;
            error = text("timeout");
            rebuildWidgets();
        }
        if (request != null || sendAt == 0 || sendAt > now) return;
        sendAt = 0;
        request = UUID.randomUUID();
        sent = now;
        var data = new CompoundTag();
        data.putUUID("Request", request);
        data.putString("Action", "MARKET");
        data.putString("Section", "market");
        data.putString("Search", search);
        data.putInt("Page", page);
        if (product != null) data.putString("Product", product.getString("Product"));
        if (after != null) data.putUUID("After", after);
        if (checkout != null) data.putUUID("Checkout", checkout);
        if (checkout != null || comparing) {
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
        if (checkout != null) {
            var id = checkout;
            checkout = null;
            var snapshot = data.getCompound("Checkout");
            for (var raw : snapshot.getList("Forms", 10)) {
                var form = (CompoundTag) raw;
                if (!"BUY".equals(form.getString("Action"))) continue;
                parent.focusObject("offer", id);
                minecraft.setScreen(new CenterActionScreen(parent, form, snapshot, data.getCompound("Values")));
                return;
            }
            error = text("object_unavailable");
            rebuildWidgets();
            return;
        }

        warehouses.clear();
        for (var raw : data.getList("Warehouses", 10)) warehouses.add((CompoundTag) raw);
        pickupPoints.clear();
        for (var raw : data.getList("PickupPoints", 10)) pickupPoints.add((CompoundTag) raw);
        if ((pickup ? pickupPoints : warehouses).stream().noneMatch(row -> destination.equals(row.getString("Value")))) {
            pickup = false;
            destination = warehouses.isEmpty() ? "" : warehouses.getFirst().getString("Value");
            if (comparing) {
                comparing = false;
                offers.clear();
                after = null;
                scroll = 0;
                schedule(250);
                rebuildWidgets();
                return;
            }
        }
        if (product == null) {
            products.clear();
            icons.clear();
            for (var raw : data.getList("Rows", 10)) products.add((CompoundTag) raw);
            page = data.getInt("Page");
            moreProducts = data.getBoolean("More");
        } else {
            for (var raw : data.getList("Rows", 10)) offers.add((CompoundTag) raw);
            if (data.hasUUID("After")) after = data.getUUID("After");
            if (data.getBoolean("More")) schedule(250);
            else if (comparing) {
                comparing = false;
                compared = true;
                offers.sort(Comparator.comparingLong(row -> row.contains("Total") ? row.getLong("Total") : Long.MAX_VALUE));
            }
        }
        rebuildWidgets();
    }

    private int columns() { return panelWidth >= 480 ? 3 : panelWidth >= 285 ? 2 : 1; }
    private int step() { return product == null ? 78 : 50; }
    private int maxScroll() {
        int lines = product == null ? (products.size() + columns() - 1) / columns() : offers.size();
        return Math.max(0, lines * step() - Math.max(1, height - 133));
    }

    @Override public void render(GuiGraphics g, int mx, int my, float dt) {
        background(g, width, height);
        header(g, left, 9, panelWidth, product == null ? title : itemName(product),
                tr(product == null ? "market.subtitle" : marketHint()), 6);
        scroll = Math.clamp(scroll, 0, maxScroll());
        int top = 93, bottom = height - 40;
        Component rowHint = null;
        g.enableScissor(left, top, left + panelWidth, bottom);
        if (product == null) {
            int columns = columns(), card = panelWidth / columns();
            for (int i = 0; i < products.size(); i++) {
                var row = products.get(i);
                int x = left + i % columns * card, y = top + i / columns * step() - scroll;
                if (y + 72 < top || y >= bottom) continue;
                boolean hover = mx >= x && mx < x + card - 6 && my >= Math.max(y, top) && my < Math.min(y + 72, bottom);
                surface(g, x, y, card - 6, 72, hover ? blend(RAISED, ACCENT, .16f) : PANEL);
                if (hover) rowHint = tr("market.open_product_hint");
                var stack = stack(row);
                if (!stack.isEmpty()) g.renderItem(stack, x + 11, y + 10);
                g.drawString(font, fit(itemName(row).getString(), card - 45), x + 34, y + 14, TEXT, false);
                g.drawString(font, fit(market("from", row.getLong("Price")), card - 24), x + 11, y + 36, TEAL, false);
                g.drawString(font, fit(market("offer_count", row.getInt("Offers")), card - 24), x + 11, y + 53, MUTED, false);
            }
        } else {
            for (int i = 0; i < offers.size(); i++) {
                var row = offers.get(i);
                int y = top + i * step() - scroll;
                if (y + 45 < top || y >= bottom) continue;
                boolean ready = compared && row.contains("Total");
                boolean hover = mx >= left && mx < left + panelWidth && my >= Math.max(y, top) && my < Math.min(y + 45, bottom);
                surface(g, left, y, panelWidth, 45, ready && hover ? blend(RAISED, ACCENT, .16f) : PANEL);
                if (hover && ready) rowHint = tr("market.open_offer_hint");
                if (hover && row.contains("Problem")) rowHint = Component.literal(result(row.getString("Problem")));
                String price = ready ? market("total", row.getLong("Total")) : "";
                int priceWidth = price.isEmpty() ? 0 : font.width(price) + 12;
                g.drawString(font, fit(row.getString("Seller"), panelWidth - priceWidth - 20), left + 10, y + 8, TEXT, false);
                if (ready) g.drawString(font, price, left + panelWidth - priceWidth, y + 8, TEAL, false);
                String info = row.contains("Problem") ? result(row.getString("Problem"))
                        : market("offer_terms", row.getLong("Price"), row.getInt("Remaining"));
                if (ready) info += "  ·  " + market("delivery", row.getLong("Delivery"));
                g.drawString(font, fit(info, panelWidth - 20), left + 10, y + 26, row.contains("Problem") ? BRASS : MUTED, false);
            }
        }
        if (product == null ? products.isEmpty() : offers.isEmpty()) {
            String state = request != null || sendAt != 0 ? "loading" : "market.empty";
            g.drawWordWrap(font, tr(state), left + 8, top + 8, panelWidth - 16, MUTED);
        }
        g.disableScissor();
        String status = !error.isEmpty() ? error : checkout != null || comparing ? text("loading")
                : compared && offers.stream().anyMatch(row -> row.contains("Total")) ? text("market.select_offer") : "";
        g.drawString(font, fit(status, panelWidth - 185), left + 94, height - 24, error.isEmpty() ? MUTED : BRASS, false);
        super.render(g, mx, my, dt);
        if (product != null && mx >= left && mx < left + panelWidth && my >= 9 && my < 53)
            g.renderTooltip(font, font.split(tr(marketHint()), Math.max(80, panelWidth - 24)), mx, my);
        else if (rowHint != null) g.renderTooltip(font, rowHint, mx, my);
    }

    private String marketHint() {
        if (destination.isBlank() && request == null && sendAt == 0)
            return pickupPoints.isEmpty() ? "market.need_receiver" : "market.choose_pickup";
        return "market.offers_hint";
    }

    private ItemStack stack(CompoundTag row) {
        if (minecraft.level == null) return ItemStack.EMPTY;
        return icons.computeIfAbsent(row.getString("Product"),
                key -> ItemStack.parseOptional(minecraft.level.registryAccess(), row.getCompound("Item")));
    }

    private Component itemName(CompoundTag row) {
        var item = stack(row);
        return item.isEmpty() ? Component.literal(row.getString("Name")) : item.getHoverName();
    }

    private static String market(String key, Object... args) {
        return Component.translatable("ccec.center.market." + key, args).getString();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && x >= left && x < left + panelWidth && y >= 93 && y < height - 40) {
            int line = ((int) y - 93 + scroll) / step();
            if (product == null) {
                int card = panelWidth / columns();
                int column = ((int) x - left) / card;
                int index = line * columns() + column;
                if (column < columns() && index < products.size()) {
                    product = products.get(index);
                    after = null;
                    scroll = 0;
                    offers.clear();
                    schedule(0);
                    rebuildWidgets();
                    return true;
                }
            } else if (compared && checkout == null && line < offers.size() && offers.get(line).contains("Total")) {
                checkout = offers.get(line).getUUID("Id");
                schedule(0);
                rebuildWidgets();
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (y < 93 || y >= height - 40) return super.mouseScrolled(x, y, horizontal, vertical);
        scroll = Math.clamp(scroll - (int) (vertical * 36), 0, maxScroll());
        return true;
    }

    @Override public void onClose() {
        if (product == null) minecraft.setScreen(parent);
        else {
            product = null;
            comparing = compared = false;
            checkout = null;
            after = null;
            scroll = 0;
            schedule(0);
            rebuildWidgets();
        }
    }

    @Override public boolean isPauseScreen() { return false; }
}
