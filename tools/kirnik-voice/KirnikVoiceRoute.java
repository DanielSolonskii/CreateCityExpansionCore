package dev.createserver.kirnikvoice;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.*;
import net.neoforged.fml.common.Mod;
import java.util.UUID;

@Mod("kirnikvoice")
@ForgeVoicechatPlugin
public final class KirnikVoiceRoute implements VoicechatPlugin {
    private static final UUID TARGET = UUID.fromString("7c1de226-ea9b-3eda-9e49-39d390b16f3f");

    @Override public String getPluginId() { return "kirnikvoice"; }

    @Override public void registerEvents(EventRegistration events) {
        events.registerEvent(VoiceHostEvent.class, event -> {
            if (TARGET.equals(event.getPlayer().getUuid())) {
                event.setVoiceHost("72.56.39.98:24455");
                System.out.println("[kirnikvoice] kirnik231 assigned UDP 24455");
            }
        });
        events.registerEvent(PlayerConnectedEvent.class, event -> {
            if (TARGET.equals(event.getConnection().getPlayer().getUuid()))
                System.out.println("[kirnikvoice] kirnik231 connected");
        });
        events.registerEvent(PlayerDisconnectedEvent.class, event -> {
            if (TARGET.equals(event.getPlayerUuid()))
                System.out.println("[kirnikvoice] kirnik231 disconnected");
        });
    }
}
