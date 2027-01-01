package com.example.examplemod.client.wardrobe;

import static com.example.examplemod.wardrobe.WardrobeItem.text;
import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import com.example.examplemod.client.shop.RrClient;
import com.example.examplemod.client.shop.RrScreen;
import com.example.examplemod.shop.RrProduct;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class WardrobeInventoryButton extends AbstractButton {
    private final AbstractContainerScreen<?> inventory;
    private final boolean shop;

    private WardrobeInventoryButton(AbstractContainerScreen<?> inventory, boolean shop) {
        super(0, 0, 20, 18, shop ? RrProduct.text("title") : text("title"));
        this.inventory = inventory;
        this.shop = shop;
        setTooltip(Tooltip.create(getMessage()));
        place();
    }

    @SubscribeEvent
    public static void add(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> inventory
                && (inventory instanceof InventoryScreen || inventory instanceof CreativeModeInventoryScreen)) {
            boolean wardrobe = WardrobeClient.available();
            if (wardrobe || RrClient.available()) event.addListener(new WardrobeInventoryButton(inventory, !wardrobe));
        }
    }

    @SubscribeEvent
    public static void position(ScreenEvent.Render.Pre event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> container) {
            for (var child : container.children()) if (child instanceof WardrobeInventoryButton button) button.place();
        }
    }

    private void place() {
        int left = inventory.getGuiLeft(), top = inventory.getGuiTop();
        if (inventory instanceof InventoryScreen survival) {
            setPosition(left + 128, inventory.height / 2 - 22);
            visible = inventory.width >= 379 || !survival.getRecipeBookComponent().isVisible();
        } else {
            setPosition(left - 25, top + 23);
            visible = getX() >= 0;
        }
        active = inventory.getMenu().getCarried().isEmpty();
    }

    @Override public void onPress() {
        if (active && inventory.getMenu().getCarried().isEmpty()) {
            Minecraft.getInstance().setScreen(shop ? new RrScreen(inventory) : new WardrobeScreen(inventory));
        }
    }

    @Override protected void renderWidget(GuiGraphics g, int mx, int my, float delta) {
        int x = getX(), y = getY();
        int ink = active ? LogisticsCommunityChrome.ACCENT : LogisticsCommunityChrome.MUTED;
        boolean hover = active && isHoveredOrFocused();
        if (shop) {
            RrScreen.entry(g, x, y, width, height, hover);
            return;
        }
        LogisticsCommunityChrome.badge(g, x, y, width, height, hover ? ink : LogisticsCommunityChrome.EDGE);
        LogisticsCommunityChrome.badge(g, x+1, y+1, width-2, height-2,
                hover ? LogisticsCommunityChrome.RAISED : LogisticsCommunityChrome.SIDEBAR);
        g.hLine(x+9, x+11, y+3, ink);
        g.vLine(x+12, y+4, y+5, ink);
        g.hLine(x+10, x+11, y+6, ink);
        g.vLine(x+10, y+7, y+8, ink);
        for (int step=0; step<3; step++) {
            g.hLine(x+8-step*2, x+9-step*2, y+9+step, ink);
            g.hLine(x+11+step*2, x+12+step*2, y+9+step, ink);
        }
        g.hLine(x+4, x+16, y+12, ink);
    }

    @Override protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
