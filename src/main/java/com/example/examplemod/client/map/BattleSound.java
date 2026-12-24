package com.example.examplemod.client.map;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.client.CommunityFeedbackSettings.Option;
import com.example.examplemod.client.CommunityFx;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

import java.util.Locale;

/** Local map cues. All open maps share one mix so switching views cannot stack sounds. */
public enum BattleSound {
    VOLLEY(.42f,2350), ATTACK(.54f,1600), CONTEST(.50f,1800), CAPTURE(.64f,1250), RESET(.50f,1350),
    JOIN(.28f,1600), RELEASE(.35f,1500), SIGHT(.24f,5500), EDICT(.54f,2500),
    SEAL(.48f,1900), HONOR(.51f,1800), LOST(.54f,1500);

    private final SoundEvent event;
    private final float gain;
    private final int interval;
    private long readyAt;
    private SimpleSoundInstance voice;
    private static long quietUntil;

    BattleSound(float gain,int interval) {
        this.gain=gain;
        this.interval=interval;
        event=SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(
                CreateCityExpansionCore.MODID,"battle."+name().toLowerCase(Locale.ROOT)));
    }

    /** Respect community event preferences without consuming the cooldown for social alerts. */
    public boolean play() {
        long now=Util.getMillis();
        if (!MinimapClient.settings().battleSounds || now<readyAt ||
                now<quietUntil && this!=CAPTURE && this!=RESET && this!=LOST && this!=HONOR && this!=SEAL) return false;
        CommunityFx.load();
        var prefs=CommunityFx.feedback;
        if (CommunityFx.volume<=0 || !prefs.enabled(Option.EVENTS)
                || prefs.enabled(Option.DO_NOT_DISTURB) || prefs.snoozed(System.currentTimeMillis())) return false;

        // A background volley never masks a change in control. A short gap separates successive cues.
        if (this!=VOLLEY) {
            quietUntil=now+450;
            VOLLEY.readyAt=Math.max(VOLLEY.readyAt,now+800);
        }
        readyAt=now+interval;
        float pitch=this==VOLLEY? .94f+.06f*(now%3) : 1f;
        voice=SimpleSoundInstance.forUI(event,pitch,CommunityFx.volume*gain);
        Minecraft.getInstance().getSoundManager().play(voice);
        return true;
    }

    /** Stop only our instances. Keep cooldowns across rapid map close/reopen. */
    public static void stop() {
        var manager=Minecraft.getInstance().getSoundManager();
        for (var cue:values()) if (cue.voice!=null) {
            manager.stop(cue.voice);
            cue.voice=null;
        }
    }
}
