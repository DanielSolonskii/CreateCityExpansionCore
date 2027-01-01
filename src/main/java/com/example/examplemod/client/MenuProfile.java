package com.example.examplemod.client;

import com.example.examplemod.auth.LauncherSkinNetwork.Skin;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;

public final class MenuProfile {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "menu_skin");
    private MenuProfile() {}

    private static Path file(String suffix) {
        var mc = Minecraft.getInstance();
        return mc.gameDirectory.toPath().resolve("recreated-menu").resolve(mc.getUser().getProfileId() + suffix);
    }

    private static boolean official() {
        var mc = Minecraft.getInstance();
        return mc.getConnection() != null && com.example.examplemod.client.auth.GameTlsTransport
                .protectedConnection(mc.getConnection().getConnection());
    }

    public static void rememberCity(CompoundTag data) {
        if (!data.contains("OwnRole") || !official()) return;
        String name = data.contains("OwnName") ? data.getString("OwnName") : "Без города";
        int residents = data.contains("OwnName") && data.contains("OwnMembers") ? data.getInt("OwnMembers") : -1;
        save(".city", name + "\n" + residents);
    }

    public static void rememberBalance(long wallet) {
        if (official()) save(".balance", Long.toString(wallet));
    }

    private static void save(String suffix, String value) {
        if (value.equals(read(suffix))) return;
        try {
            Files.createDirectories(file("").getParent());
            Files.writeString(file(suffix), value);
        } catch (IOException ignored) {}
    }

    private static String read(String suffix) {
        try {
            if (Files.exists(file(suffix))) return Files.readString(file(suffix)).strip();
        } catch (IOException ignored) {}
        return "";
    }

    public record Summary(String city, String residents, String balance) {}

    public static Summary summary() {
        String[] parts = read(".city").split("\\n", 2);
        String residents = parts.length == 2 && parts[1].matches("[0-9]+") ? parts[1] : "";
        String city = residents.isEmpty() && parts[0].equals("Без города") ? "" : parts[0];
        String balance = "";
        try {
            balance = BankClient.money(Long.parseLong(read(".balance"))) + " CR";
        } catch (NumberFormatException ignored) {}
        return new Summary(city, residents, balance);
    }

    public static void rememberSkin(Skin skin) {
        var mc = Minecraft.getInstance();
        if (!skin.player().equals(mc.getUser().getProfileId()) || !official()) return;
        try {
            Files.createDirectories(file("").getParent());
            if (skin.pixels() == null) {
                Files.deleteIfExists(file(".skin"));
                return;
            }
            var buffer = java.nio.ByteBuffer.allocate(1 + 4096 * 4);
            buffer.put((byte)(skin.slim() ? 1 : 0));
            buffer.asIntBuffer().put(skin.pixels());
            Files.write(file(".skin"), buffer.array());
        } catch (IOException ignored) {}
    }

    public static Supplier<PlayerSkin> skin() {
        var mc = Minecraft.getInstance();
        try {
            if (Files.exists(file(".skin")) && Files.size(file(".skin")) == 16385) {
                var buffer = java.nio.ByteBuffer.wrap(Files.readAllBytes(file(".skin")));
                var model = buffer.get() == 1 ? PlayerSkin.Model.SLIM : PlayerSkin.Model.WIDE;
                var image = new NativeImage(64, 64, false);
                for (int i = 0; i < 4096; i++) {
                    int c = buffer.getInt();
                    image.setPixelRGBA(i % 64, i / 64, (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255));
                }
                mc.getTextureManager().register(TEXTURE, new DynamicTexture(image));
                var skin = new PlayerSkin(TEXTURE, null, null, null, model, false);
                return () -> skin;
            }
        } catch (IOException | java.nio.BufferUnderflowException ignored) {}
        return mc.getSkinManager().lookupInsecure(mc.getGameProfile());
    }
}
