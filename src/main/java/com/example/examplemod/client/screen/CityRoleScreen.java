package com.example.examplemod.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.UUID;
public class CityRoleScreen extends ModalOverlayScreen {

    private final Screen parent;
    private final UUID targetPlayer;
    private final String playerName;

    public CityRoleScreen(
            Screen parent,
            UUID targetPlayer,
            String playerName
    ) {
        super(parent, Component.translatable("gui.createcityexpansioncore.city.role.title"));

        this.parent = parent;
        this.targetPlayer = targetPlayer;
        this.playerName = playerName;
    }

    @Override
    protected void init() {
        CommunityScreen.openRoles(this.parent,this.targetPlayer);
    }

    /*
     * =========================================
     * ЗАКРЫТИЕ
     * =========================================
     */

    @Override
    public void onClose() {

        if (this.minecraft != null) {

            this.minecraft.setScreen(
                    this.parent
            );
        }
    }
    public Screen getParentScreen() {
        return this.parent;
    }
    /*
     * =========================================
     * ОТРИСОВКА
     * =========================================
     */
    @Override
    protected void renderModalContent(
            GuiGraphics guiGraphics,
            int mouseX,
            int mouseY,
            float partialTick
    ) {

        int panelWidth = 300;
        int panelHeight = 230;

        int left =
                (this.width - panelWidth) / 2;

        int top =
                (this.height - panelHeight) / 2;

        CityPylonTheme.dialog(guiGraphics, left, top, panelWidth, panelHeight, 44);

        /*
         * =========================================
         * ЗАГОЛОВОК
         * =========================================
         */

        guiGraphics.drawString(
                this.font,
                Component.translatable("gui.createcityexpansioncore.city.role.heading"),
                left + 15,
                top + 10,
                CommunityStyle.TEXT
        );

        /*
         * =========================================
         * ИМЯ ИГРОКА
         * =========================================
         */

        guiGraphics.drawString(
                this.font,
                Component.literal(
                        playerName
                ),
                left + 15,
                top + 29,
                CommunityStyle.MUTED
        );

        /*
         * =========================================
         * ПОДСКАЗКА
         * =========================================
         */

        guiGraphics.drawString(
                this.font,
                Component.translatable("gui.createcityexpansioncore.city.role.select"),
                left + 25,
                top + 48,
                CommunityStyle.MUTED
        );

        /*
         * =========================================
         * КНОПКИ
         * =========================================
         */

        renderOwnWidgets(guiGraphics, mouseX, mouseY, partialTick);
    }

}
