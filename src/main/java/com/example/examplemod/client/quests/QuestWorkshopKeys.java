package com.example.examplemod.client.quests;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class QuestWorkshopKeys {
    private static final KeyMapping OPEN = new KeyMapping(
            "key.createcityexpansioncore.open_quests", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, "key.categories.createcityexpansioncore");

    private QuestWorkshopKeys() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        boolean pressed = false;
        while (OPEN.consumeClick()) {
            pressed = true;
        }
        Minecraft client = Minecraft.getInstance();
        if (pressed && client.screen == null && client.player != null && client.level != null) {
            client.setScreen(new QuestWorkshopScreen());
        }
    }

    @EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        private Registration() {}

        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent event) {
            event.register(OPEN);
        }
    }
}
