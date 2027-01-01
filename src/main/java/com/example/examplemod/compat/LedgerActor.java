package com.example.examplemod.compat;

import com.example.examplemod.auth.PlayerDisplayNames;
import com.example.examplemod.auth.PlayerNames;
import net.minecraft.server.MinecraftServer;

/** Implemented by BlockLedger's package-private Entry record via its existing accessors. */
public interface LedgerActor {
    String actor();
    String uuid();

    static String display(MinecraftServer server, String uuid, String recorded) {
        var id = PlayerDisplayNames.id(uuid);
        return id == null ? recorded : PlayerNames.historical(server, id, recorded);
    }
}
