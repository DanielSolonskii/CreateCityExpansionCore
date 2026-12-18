package com.example.examplemod.personnel;

import com.example.examplemod.client.screen.CommunityButton;
import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

final class MerchantEditor {
    private final PersonnelScreen parent;
    private final ItemStack[] items = new ItemStack[Merchant.SLOTS];
    private final String[] counts = new String[Merchant.SLOTS];
    private final String[] prices = new String[Merchant.SLOTS];
    private final Direction[] fronts = new Direction[Merchant.SLOTS];
    private final int[] turns = new int[Merchant.SLOTS];
    private boolean buying;
    private int left;
    private int top;
    private int width;
    private String error = "";

    private final boolean market;

    MerchantEditor(PersonnelScreen parent, CompoundTag settings) {
        this.parent = parent;
        var level = Minecraft.getInstance().level;
        var link = settings.getCompound("trade_counter");
        market = link.contains("pos") && level.dimension().location().toString().equals(link.getString("dimension"))
                && level.getBlockState(net.minecraft.core.BlockPos.of(link.getLong("pos"))).is(TradeCounter.MARKET.get());
        var data = settings.getCompound("trade");
        buying = data.getBoolean("buying");
        var registries = Minecraft.getInstance().level.registryAccess();
        for (int slot = 0; slot < Merchant.SLOTS; slot++) {
            var offer = Merchant.Offer.load(data.getCompound("slot" + slot), registries);
            items[slot] = offer == null ? ItemStack.EMPTY : offer.item();
            fronts[slot] = offer == null ? null : offer.displayFront();
            turns[slot] = offer == null ? 0 : offer.quarterTurns();
            counts[slot] = offer == null ? "1" : Integer.toString(offer.count());
            prices[slot] = offer == null ? "1" : Long.toString(offer.price());
        }
    }

    void init(int left, int top, int width) {
        this.left = left;
        this.top = top;
        this.width = width;
        var mc = Minecraft.getInstance();
        button(buying ? "Режим: скупка" : "Режим: продажа", left, top, width, () -> {
            buying = !buying;
            parent.rebuildTradeWidgets();
        });
        int quantityWidth = 39;
        int priceWidth = Math.min(94, Math.max(48, width / 3));
        int sampleWidth = width - priceWidth - quantityWidth - 29;
        for (int slot = 0; slot < Merchant.SLOTS; slot++) {
            final int index = slot;
            int start = left + slot * width / Merchant.SLOTS;
            int end = left + (slot + 1) * width / Merchant.SLOTS;
            var rotate = parent.tradeWidget(Button.builder(Component.literal("Поворот " + (slot + 1)),
                    b -> mc.setScreen(new Rotation(index))).bounds(start, row(Merchant.SLOTS), end - start - 2, 19).build(CommunityButton::new));
            rotate.active = !items[slot].isEmpty();
            int y = row(slot);
            String caption = items[slot].isEmpty() ? "Выбрать" : items[slot].getHoverName().getString();
            button(mc.font.plainSubstrByWidth(caption, sampleWidth - 8), left + 19, y, sampleWidth,
                    () -> mc.setScreen(new Picker(index)));
            var count = parent.tradeWidget(new EditBox(mc.font, left + 21 + sampleWidth, y, quantityWidth, 19,
                    Component.literal("Количество в партии")));
            count.setMaxLength(3);
            count.setFilter(value -> value.matches("[0-9]*"));
            count.setValue(counts[slot]);
            count.setResponder(value -> counts[index] = value);
            var price = parent.tradeWidget(new EditBox(mc.font, left + 23 + sampleWidth + quantityWidth, y, priceWidth - 13, 19,
                    Component.literal("Цена за партию")));
            price.setMaxLength(19);
            price.setFilter(value -> value.matches("[0-9]*"));
            price.setValue(prices[slot]);
            price.setResponder(value -> prices[index] = value);
            button("×", left + width - 18, y, 18, () -> {
                items[index] = ItemStack.EMPTY;
                fronts[index] = null;
                turns[index] = 0;
                counts[index] = "1";
                prices[index] = "1";
                error = "";
                parent.rebuildTradeWidgets();
            });
        }
    }

    private void button(String text, int x, int y, int w, Runnable action) {
        parent.tradeWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, 19).build(CommunityButton::new));
    }

    private int row(int slot) { return top + 36 + slot * 23; }

    void render(GuiGraphics graphics, int mx, int my) {
        var font = Minecraft.getInstance().font;
        graphics.drawString(font, "Предмет", left + 19, top + 25, LogisticsCommunityChrome.MUTED);
        int priceWidth = Math.min(94, Math.max(48, width / 3));
        graphics.drawString(font, "Кол-во", left + width - priceWidth - 47, top + 25, LogisticsCommunityChrome.MUTED);
        graphics.drawString(font, "Цена", left + width - priceWidth - 6, top + 25, LogisticsCommunityChrome.MUTED);
        for (int slot = 0; slot < Merchant.SLOTS; slot++) {
            if (!items[slot].isEmpty()) graphics.renderItem(items[slot], left, row(slot) + 1);
        }
        if (!error.isEmpty()) graphics.drawWordWrap(font, Component.literal(error), left, row(Merchant.SLOTS) + 22, width, 0xffff9684);
    }

    void save(StaffNpc npc, boolean off) {
        var mc = Minecraft.getInstance();
        var trade = new CompoundTag();
        trade.putBoolean("buying", buying);
        for (int slot = 0; slot < Merchant.SLOTS; slot++) {
            if (items[slot].isEmpty()) continue;
            try {
                int count = Integer.parseInt(counts[slot]);
                long price = Long.parseLong(prices[slot]);
                if (count < 1 || count > items[slot].getMaxStackSize() || price < 1) throw new NumberFormatException();
                trade.put("slot" + slot, new Merchant.Offer(items[slot], count, price, fronts[slot], turns[slot]).save(mc.level.registryAccess()));
            } catch (NumberFormatException invalid) {
                error = "Проверьте количество и цену в предложении " + (slot + 1);
                return;
            }
        }
        var data = new CompoundTag();
        data.putBoolean("off", off);
        data.putInt("id", npc.getId());
        data.putUUID("npc", npc.getUUID());
        data.put("trade", trade);
        PersonnelClient.request("trade_save", data);
        error = "";
        parent.onClose();
    }

    private final class Rotation extends Screen {
        private final int slot;

        Rotation(int slot) {
            super(Component.literal("Слот " + (slot + 1) + " · Лицевая сторона"));
            this.slot = slot;
        }

        @Override protected void init() {
            int x = controlsX(), y = height / 2 - 34;
            Direction[] faces = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP, Direction.DOWN};
            String[] labels = {"Север", "Юг", "Запад", "Восток", "Верх", "Низ"};
            for (int i = 0; i < faces.length; i++) {
                Direction face = faces[i];
                var choice = addRenderableWidget(Button.builder(Component.literal(labels[i]), b -> select(face))
                        .bounds(x + i % 2 * 72, y + i / 2 * 22, 70, 20).build(CommunityButton::new));
                choice.active = fronts[slot] != face;
            }
            addRenderableWidget(Button.builder(Component.literal("Влево 90°"), b -> turn(1))
                    .bounds(x, y + 66, 70, 20).build(CommunityButton::new));
            addRenderableWidget(Button.builder(Component.literal("Вправо 90°"), b -> turn(-1))
                    .bounds(x + 72, y + 66, 70, 20).build(CommunityButton::new));
            addRenderableWidget(Button.builder(Component.literal("Сбросить на авто"), b -> select(null))
                    .bounds(x, y + 88, 142, 20).build(CommunityButton::new)).active = fronts[slot] != null || turns[slot] != 0;
            addRenderableWidget(Button.builder(Component.literal("Готово"), b -> onClose())
                    .bounds(x, y + 110, 142, 20).build(CommunityButton::new));
        }

        private void turn(int step) {
            turns[slot] = Math.floorMod(turns[slot] + step, 4);
            rebuildWidgets();
        }

        private void select(Direction face) {
            if (face == null) turns[slot] = 0;
            fronts[slot] = face;
            rebuildWidgets();
        }

        private int controlsX() {
            return (width + Math.min(312, width - 12)) / 2 - 142;
        }

        @Override public void render(GuiGraphics graphics, int mx, int my, float partial) {
            graphics.fill(0, 0, width, height, 0xde100e0b);
            graphics.drawCenteredString(font, title, width / 2, height / 2 - 64, LogisticsCommunityChrome.ACCENT);
            String name = font.plainSubstrByWidth(items[slot].getHoverName().getString(), width - 12);
            graphics.drawCenteredString(font, name, width / 2, height / 2 - 51, LogisticsCommunityChrome.MUTED);
            int left = (width - Math.min(312, width - 12)) / 2;
            int right = controlsX() - 6;
            int top = height / 2 - 34;
            LogisticsCommunityChrome.panel(graphics, left, top, right-left, 108, LogisticsCommunityChrome.PANEL);
            graphics.flush();
            var pose = graphics.pose();
            pose.pushPose();
            pose.translate((left + right) / 2f, top + 66, 120);
            float scale = Math.min(175f, (right - left - 8) * 1.5f);
            pose.scale(scale, -scale, scale);
            // Look down towards the north-facing display from the customer side.
            pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(30));
            pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180));
            TradeCounterRenderer.orientTray(pose);
            pose.pushPose();
            pose.translate(0, 0, -.006);
            pose.scale(1f / 256, -1f / 256, 1f / 256);
            int halfWidth = market ? 66 : 78;
            int halfDepth = market ? 73 : 40;
            graphics.fill(-halfWidth, -halfDepth, halfWidth, halfDepth, market ? 0xff99693e : 0xff636e70);
            graphics.fill(2 - halfWidth, 2 - halfDepth, halfWidth - 2, halfDepth - 2, market ? 0xff795032 : 0xff455155);
            graphics.flush();
            pose.popPose();
            var buffers = minecraft.renderBuffers().bufferSource();
            TradeCounterRenderer.renderGoods(items[slot], slot, market, fronts[slot], turns[slot], minecraft.level, pose, buffers, 0xf000f0);
            buffers.endBatch();
            pose.popPose();
            super.render(graphics, mx, my, partial);
        }

        @Override public void onClose() { minecraft.setScreen(parent); }
    }

    private final class Picker extends Screen {
        private final int slot;
        private int x;
        private int y;

        Picker(int slot) {
            super(Component.literal("Образец из инвентаря"));
            this.slot = slot;
        }

        @Override protected void init() {
            x = (width - 180) / 2;
            y = (height - 105) / 2;
            addRenderableWidget(Button.builder(Component.literal("Назад"), b -> onClose()).bounds(x, y + 86, 180, 20).build(CommunityButton::new));
        }

        @Override public void render(GuiGraphics graphics, int mx, int my, float partial) {
            graphics.fill(0, 0, width, height, 0xde100e0b);
            graphics.drawCenteredString(font, title, width / 2, y - 15, LogisticsCommunityChrome.ACCENT);
            var inventory = minecraft.player.getInventory();
            ItemStack hover = ItemStack.EMPTY;
            for (int i = 0; i < inventory.items.size(); i++) {
                int sx = x + i % 9 * 20, sy = y + i / 9 * 20;
                var stack = inventory.items.get(i);
                boolean over = mx >= sx && mx < sx + 19 && my >= sy && my < sy + 19;
                LogisticsCommunityChrome.badge(graphics, sx, sy, 19, 19, over ? LogisticsCommunityChrome.EDGE : LogisticsCommunityChrome.PANEL);
                graphics.renderItem(stack, sx + 1, sy + 1);
                if (over) hover = stack;
            }
            super.render(graphics, mx, my, partial);
            if (!hover.isEmpty()) graphics.renderTooltip(font, hover, mx, my);
        }

        @Override public boolean mouseClicked(double mx, double my, int button) {
            if (button == 0 && mx >= x && mx < x + 180 && my >= y && my < y + 80) {
                int index = (int)(mx - x) / 20 + (int)(my - y) / 20 * 9;
                var stack = minecraft.player.getInventory().items.get(index);
                if (stack.isEmpty()) return true;
                if (!Merchant.allowed(stack)) error = "Заполненные контейнеры запрещены";
                else {
                    if (!ItemStack.isSameItemSameComponents(items[slot], stack)) {
                        fronts[slot] = null;
                        turns[slot] = 0;
                    }
                    items[slot] = stack.copyWithCount(1);
                    counts[slot] = "1";
                    error = "";
                }
                onClose();
                return true;
            }
            return super.mouseClicked(mx, my, button);
        }

        @Override public void onClose() { minecraft.setScreen(parent); }
    }
}

