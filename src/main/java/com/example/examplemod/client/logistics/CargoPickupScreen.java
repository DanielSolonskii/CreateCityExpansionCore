package com.example.examplemod.client.logistics;

import com.example.examplemod.cargo.center.CenterRequest;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;

import static com.example.examplemod.client.logistics.LogisticsSkin.*;

final class CargoPickupScreen extends Screen implements CenterResponseScreen {
    private CompoundTag data;
    private UUID pending;
    private UUID requestedParcel;
    private boolean success;
    private long sent;
    private int page, left, panelWidth;
    private String message = "";

    CargoPickupScreen(CompoundTag data) {
        super(tr("pickup.title"));
        this.data = data;
        if (data.contains("Result")) message = result(data.getString("Result"));
    }

    @Override protected void init() {
        panelWidth = Math.min(520, width - 24);
        left = (width - panelWidth) / 2;
        var rows = data.getList("Rows", 10);
        int size = pageSize();
        page = Math.clamp(page, 0, Math.max(0, (rows.size() - 1) / size));
        for (int i = page * size; i < Math.min(rows.size(), (page + 1) * size); i++) {
            var row = rows.getCompound(i);
            var claim = addRenderableWidget(new ActionButton(left + panelWidth - 120, rowY(i % size) + 5, 112, 22,
                    tr("pickup.claim"), () -> request(row.getUUID("Parcel")), 7).primary().hint(tr("pickup.claim_hint")));
            claim.active = pending == null;
        }
        addRenderableWidget(new ActionButton(left, height - 31, 84, 21, tr("back"), this::onClose));
        var refresh = addRenderableWidget(new ActionButton(left + 92, height - 31, 88, 21, tr("pickup.refresh"),
                () -> request(null), 16).hint(tr("pickup.refresh_hint")));
        refresh.active = pending == null;
        if (page > 0) addRenderableWidget(new ActionButton(left + panelWidth - 82, height - 31, 38, 21,
                Component.literal("‹"), () -> { page--; rebuildWidgets(); }).hint(tr("market.previous_hint")));
        if ((page + 1) * size < rows.size()) addRenderableWidget(new ActionButton(left + panelWidth - 38, height - 31, 38, 21,
                Component.literal("›"), () -> { page++; rebuildWidgets(); }).hint(tr("market.next_hint")));
    }

    private int pageSize() { return Math.max(1, (height - 148) / 38); }
    private int rowY(int index) { return 84 + index * 38; }

    private void request(UUID parcel) {
        if (pending != null) return;
        var message = new CompoundTag();
        pending = UUID.randomUUID();
        requestedParcel = parcel;
        success = false;
        this.message = text("loading");
        sent = net.minecraft.Util.getMillis();
        message.putUUID("Request", pending);
        message.putString("Section", "pickup");
        message.putString("Action", parcel == null ? "PICKUP_VIEW" : "PICKUP_CLAIM");
        message.putLong("Pos", data.getLong("Pos"));
        if (parcel != null) message.putUUID("Parcel", parcel);
        PacketDistributor.sendToServer(new CenterRequest(message));
        rebuildWidgets();
    }

    @Override public void tick() {
        if (pending != null && CenterPresentation.timedOut(sent, net.minecraft.Util.getMillis())) {
            pending = null;
            message = text("timeout");
            rebuildWidgets();
        }
    }

    @Override public void accept(CompoundTag reply) {
        if (!reply.hasUUID("Request") || !reply.getUUID("Request").equals(pending)) return;
        pending = null;
        success = "ok".equals(reply.getString("Result"));
        message = success ? "" : result(reply.getString("Result"));
        if (success && requestedParcel != null && reply.contains("Rows")) {
            boolean remaining = reply.getList("Rows", 10).stream().map(CompoundTag.class::cast)
                    .anyMatch(row -> requestedParcel.equals(row.getUUID("Parcel")));
            message = text(remaining ? "pickup.claim_partial" : "pickup.claim_done");
        }
        requestedParcel = null;
        if (reply.contains("Rows")) data = reply;
        rebuildWidgets();
    }

    @Override public void render(GuiGraphics g, int mx, int my, float dt) {
        background(g, width, height);
        header(g, left, 10, panelWidth, title, tr("pickup.subtitle"), 7);
        var rows = data.getList("Rows", 10);
        int size = pageSize();
        var address=net.minecraft.core.BlockPos.of(data.getLong("Pos")).toShortString();
        int incoming=data.getInt("Incoming");
        g.drawString(font,fit(LogisticsCenterScreen.desk("at",address,incoming).getString(),panelWidth-14),
                left+7,64,BRASS,false);
        if(rows.isEmpty()&&message.isBlank()){
            var hint=incoming>0?LogisticsCenterScreen.desk("incoming"):tr("pickup.empty");
            g.drawWordWrap(font,hint,left+8,90,panelWidth-16,MUTED);
        }
        for (int i = page * size; i < Math.min(rows.size(), (page + 1) * size); i++) {
            var row = rows.getCompound(i);
            int y = rowY(i % size);
            surface(g, left, y, panelWidth, 33, PANEL);
            var items = row.getList("Items", 10);
            var stack = ItemStack.parseOptional(minecraft.player.registryAccess(), items.getCompound(0));
            int units = CenterPresentation.parcelUnits(items);
            g.renderItem(stack, left + 8, y + 8);
            int room = Math.max(10, panelWidth - 160);
            var shipment = Component.translatable("ccec.center.pickup.order", row.getUUID("Order").toString().substring(0, 8));
            var order = row.hasUUID("StoreOrder")
                    ? Component.translatable("ccec.center.pickup.store_order", row.getUUID("StoreOrder").toString().substring(0, 8)) : null;
            boolean stacked = order != null && font.width(order) + 10 + font.width(shipment) > room;
            g.drawString(font, font.plainSubstrByWidth(stack.getHoverName().getString() + " ×" + units,room),
                    left + 31, y + (stacked ? 2 : 6), 0xffffffff);
            if (order != null) g.drawString(font, order, left + 31, y + (stacked ? 12 : 19), BRASS, false);
            int inset = stacked || order == null ? 0 : font.width(order) + 10;
            g.drawString(font, shipment, left + 31 + inset, y + (stacked ? 22 : 19), MUTED, false);
        }
        if (!message.isBlank()) {
            int messageHeight = font.wordWrapHeight(Component.literal(message), panelWidth);
            g.drawWordWrap(font, Component.literal(message), left, height - 35 - messageHeight, panelWidth,
                    pending != null ? MUTED : success ? TEAL : BRASS);
        }
        super.render(g, mx, my, dt);
    }

    @Override public boolean isPauseScreen() { return false; }
}
