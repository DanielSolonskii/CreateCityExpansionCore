package com.example.examplemod.client;

import com.example.examplemod.auth.LauncherSkinNetwork.Skin;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class LauncherSkins {
    private record Entry(ResourceLocation texture, PlayerSkin.Model model) {}
    private static final Map<UUID,Entry> skins=new HashMap<>();

    public static void receive(Skin skin) {
        var textures=Minecraft.getInstance().getTextureManager();
        MenuProfile.rememberSkin(skin);
        var old=skins.remove(skin.player());
        if (old!=null) textures.release(old.texture());
        if (skin.pixels()==null || skins.size()>=256) return;
        var image=new NativeImage(64,64,false);
        for (int i=0;i<4096;i++) {
            int argb=skin.pixels()[i];
            image.setPixelRGBA(i%64,i/64,(argb&0xff00ff00)|((argb&255)<<16)|((argb>>>16)&255));
        }
        var texture=ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","launcher_skin/"+skin.player());
        textures.register(texture,new DynamicTexture(image));
        skins.put(skin.player(),new Entry(texture,skin.slim()?PlayerSkin.Model.SLIM:PlayerSkin.Model.WIDE));
    }

    public static PlayerSkin resolve(UUID id,PlayerSkin fallback) {
        var entry=skins.get(id);
        if (entry==null) return fallback;
        return new PlayerSkin(entry.texture(),null,fallback.capeTexture(),fallback.elytraTexture(),entry.model(),false);
    }

    @SubscribeEvent public static void leave(ClientPlayerNetworkEvent.LoggingOut event) {
        var textures=Minecraft.getInstance().getTextureManager();
        skins.values().forEach(entry->textures.release(entry.texture()));
        skins.clear();
    }
}
