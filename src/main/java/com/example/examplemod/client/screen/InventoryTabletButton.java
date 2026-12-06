package com.example.examplemod.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class InventoryTabletButton extends AbstractButton {
    private static final int WIDTH = 20;
    private static final int HEIGHT = 18;
    private static final Tooltip OPEN_HINT = Tooltip.create(TabletScreen.text("open"));
    private static final Tooltip CARRIED_HINT = Tooltip.create(TabletScreen.text("put_item_down"));

    private final AbstractContainerScreen<?> inventory;

    private InventoryTabletButton(AbstractContainerScreen<?> inventory) {
        super(0, 0, WIDTH, HEIGHT, TabletScreen.text("open"));
        this.inventory = inventory;
        updatePosition();
    }

    @SubscribeEvent
    public static void positionBeforeRender(ScreenEvent.Render.Pre event) {
        var button = find(event.getScreen());
        if (button != null) {
            button.updatePosition();
        }
    }

    @SubscribeEvent
    public static void addToInventory(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof InventoryScreen screen) {
            int recipeX = screen.getGuiLeft() + 104;
            int recipeY = screen.height / 2 - 22;
            // This is the vanilla recipe book toggle added by InventoryScreen.init().
            var recipeButton = screen.children().stream().filter(child -> child instanceof ImageButton button
                    && button.getX() == recipeX && button.getY() == recipeY
                    && button.getWidth() == WIDTH && button.getHeight() == HEIGHT).findFirst();
            recipeButton.ifPresent(event::removeListener);
            event.addListener(new InventoryTabletButton(screen));
        } else if (event.getScreen() instanceof CreativeModeInventoryScreen screen) {
            event.addListener(new InventoryTabletButton(screen));
        }
    }

    @SubscribeEvent
    public static void handleClick(ScreenEvent.MouseButtonPressed.Pre event) {
        var button = find(event.getScreen());
        if (button == null) {
            return;
        }
        button.updatePosition();
        if (!button.visible || !button.getRectangle().containsPoint((int) Math.floor(event.getMouseX()),
                (int) Math.floor(event.getMouseY()))) {
            return;
        }
        if (event.getButton() != 0 || !button.active) {
            event.setCanceled(true);
        }
    }

    private static InventoryTabletButton find(Screen screen) {
        if (!(screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen)) {
            return null;
        }
        for (var listener : screen.children()) {
            if (listener instanceof InventoryTabletButton button) {
                return button;
            }
        }
        return null;
    }

    private void updatePosition() {
        int left = inventory.getGuiLeft();
        int top = inventory.getGuiTop();
        if (inventory instanceof InventoryScreen) {
            left += 104;
            top = inventory.height / 2 - 22;
        } else {
            left -= WIDTH + 5;
        }
        setPosition(left, top);
        visible = left >= 0 && left + WIDTH <= inventory.width && top >= 0 && top + HEIGHT <= inventory.height;
        active = inventory.getMenu().getCarried().isEmpty();
        setTooltip(active ? OPEN_HINT : CARRIED_HINT);
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        TabletScreen.drawControl(graphics, getX(), getY(), getWidth(), getHeight(), isHoveredOrFocused(), active);
        TabletScreen.drawTabletIcon(graphics, getX() + 4, getY() + 4,
                active ? WorldMapChrome.ACCENT : WorldMapChrome.MUTED);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }

    @Override
    public void onPress() {
        if (inventory.getMenu().getCarried().isEmpty()) {
            Minecraft.getInstance().setScreen(new TabletScreen(inventory));
        }
    }
}
