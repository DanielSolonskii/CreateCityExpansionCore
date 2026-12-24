package com.example.examplemod.disc;

import com.motvard.customdiscs.Config;
import com.motvard.customdiscs.client.DiscPlaybackManager;
import com.motvard.customdiscs.client.audio.CustomDiscSoundInstance;
import com.motvard.customdiscs.util.CustomDiscFiles;
import net.minecraft.client.Minecraft;

final class BackpackSound {
    private static CustomDiscSoundInstance active;

    static void accept(BackpackDisc packet) {
        var client = Minecraft.getInstance();
        if (active != null) {
            client.getSoundManager().stop(active);
            active = null;
        }
        if (packet.source().isEmpty() || client.player == null || !Config.CLIENT.enableMusicDownload.get()
                || !CustomDiscFiles.isValidStamp(packet.stamp())) return;
        active = CustomDiscSoundInstance.forStorage(client.player.position(), client.player.getId(),
                packet.source(), packet.stamp(), packet.title());
        client.getSoundManager().play(active);
        DiscPlaybackManager.showNowPlaying(packet.title());
    }
}
