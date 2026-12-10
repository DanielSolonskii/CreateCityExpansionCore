package com.example.examplemod.sawmill;

import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.item.Item;

enum Timber {
    SPRUCE(256),JUNGLE(256),DARK_OAK(192),OAK(128),BIRCH(128),ACACIA(64),CHERRY(64),MANGROVE(64);
    final int perMinute;
    final TagKey<Biome> biomes;
    final Item log;
    Timber(int rate){
        String id=name().toLowerCase(java.util.Locale.ROOT);
        perMinute=rate;
        biomes=TagKey.create(Registries.BIOME,ResourceLocation.fromNamespaceAndPath(Sawmill.ID,"sawmill/"+id));
        log=BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(id+"_log"));
    }
    static Timber at(Holder<Biome> biome){
        for(var timber:values())if(biome.is(timber.biomes))return timber;
        return null;
    }
}
