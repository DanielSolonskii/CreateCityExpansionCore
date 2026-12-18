package com.example.examplemod.client.screen;

import com.example.examplemod.client.BankClient;
import com.example.examplemod.client.CommunityFx;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

import java.util.LinkedHashSet;
import java.util.UUID;


/** Brief, bounded previews. The full list remains available in the private inbox. */
public final class BankAlerts {
    private static final LinkedHashSet<UUID> seen = new LinkedHashSet<>();

    private BankAlerts() {}

    public static void clear() {
        seen.clear();
        CommunityNoticeClient.clearBank();
    }

    public static void accept(CompoundTag data) {
        UUID id = data.getUUID("Notice");
        if (!seen.add(id)) return;
        if (seen.size() > 256) seen.removeFirst();
        CommunityFx.load();
        String kind = data.getString("Kind");
        String sound = switch (kind) {
            case "cr_deposit" -> "bank_deposit";
            case "cr_withdraw" -> "bank_withdraw";
            case "cr_in", "cr_received" -> "bank_in";
            case "cr_out", "cr_paid" -> "bank_out";
            default -> "bank_status";
        };
        boolean credit = sound.equals("bank_in") || sound.equals("bank_withdraw");
        boolean status = sound.equals("bank_status");
        String sign = status ? "" : credit ? "+" : "−";
        String amount = sign + BankClient.money(data.getLong("Amount")) + " CR";
        var title = Component.translatable("gui.createcityexpansioncore.hub.event." + kind);
        String name = data.getString("Name");
        if (!kind.equals("cr_deposit") && !kind.equals("cr_withdraw")) name = ClientPlayerNames.display(null,name);
        CommunityNoticeClient.bank(title, amount + " · " + name, credit ? BankScreen.MINT : 0xffffce83, sound);
    }
}
