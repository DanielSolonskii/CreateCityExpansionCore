package com.example.examplemod.network;

import com.example.examplemod.CreateCityExpansionCore;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record LandMarketPayload(int container,int owned,int limit,long balance,List<Integer> prices) implements CustomPacketPayload {
    public LandMarketPayload { prices=List.copyOf(prices); }
    public static final Type<LandMarketPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID,"land_market"));
    public static final StreamCodec<RegistryFriendlyByteBuf,LandMarketPayload> CODEC=StreamCodec.of((buf,p)->{
        buf.writeVarInt(p.container);buf.writeVarInt(p.owned);buf.writeVarInt(p.limit);buf.writeVarLong(p.balance);
        for(int price:p.prices)buf.writeVarInt(price);
    },buf->{
        int container=buf.readVarInt(),owned=buf.readVarInt(),limit=buf.readVarInt();
        long balance=buf.readVarLong();
        var prices=new ArrayList<Integer>(10);
        for(int i=0;i<10;i++)prices.add(buf.readVarInt());
        return new LandMarketPayload(container,owned,limit,balance,prices);
    });
    @Override public Type<LandMarketPayload> type(){return TYPE;}
}
