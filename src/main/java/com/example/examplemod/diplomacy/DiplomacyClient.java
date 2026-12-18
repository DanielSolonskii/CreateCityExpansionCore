package com.example.examplemod.diplomacy;

import com.example.examplemod.client.screen.DiplomacyScreen;
import com.example.examplemod.diplomacy.TreatyBook.*;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.network.PacketDistributor;

public final class DiplomacyClient {
    private DiplomacyClient() {}
    private static UUID waiting;
    private static Screen parent;

    public static void open(UUID other) {
        send(Action.VIEW,null,0,other,null,null,0,0,"");
    }

    public static void send(Action action, UUID id, long revision, UUID other, Kind kind, UUID estate,
                            int days, long fee, String note) {
        var mc=Minecraft.getInstance();
        if (mc.player==null) return;
        waiting=UUID.randomUUID();
        parent=mc.screen;
        PacketDistributor.sendToServer(new DiplomacyNetwork.Request(waiting,
                new Command(action,id,revision,other,kind,estate,days,fee,note==null?"":note)));
    }

    static void accept(CompoundTag data) {
        var mc=Minecraft.getInstance();
        boolean command=data.getBoolean("Open");
        if (!command && (waiting==null || !data.hasUUID("Token") || !waiting.equals(data.getUUID("Token")))) return;
        Screen previous=parent;
        parent=null;
        waiting=null;
        if (mc.player==null || !command && mc.screen!=previous) return;
        if (mc.screen instanceof DiplomacyScreen screen) screen.accept(data);
        else mc.setScreen(new DiplomacyScreen(command?null:previous,data));
    }
}
