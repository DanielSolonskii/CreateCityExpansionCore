package com.example.examplemod.network;

import com.example.examplemod.CreateCityExpansionCore;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import com.example.examplemod.city.StateLand;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record LandMarketPayload(int container,int owned,int limit,long balance,List<Integer> prices,Set<Long> freePlots) implements CustomPacketPayload {
    public LandMarketPayload {
        prices=List.copyOf(prices);
        freePlots=Set.copyOf(freePlots);
        if (freePlots.size()>StateLand.LIMIT) throw new IllegalArgumentException("Too many state plots");
    }
    public static final Type<LandMarketPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID,"land_market"));
    public static final StreamCodec<RegistryFriendlyByteBuf,LandMarketPayload> CODEC=StreamCodec.of((buf,p)->{
        buf.writeVarInt(p.container);buf.writeVarInt(p.owned);buf.writeVarInt(p.limit);buf.writeVarLong(p.balance);
        for(int price:p.prices)buf.writeVarInt(price);
        buf.writeVarInt(p.freePlots.size());
        for(long plot:p.freePlots)buf.writeLong(plot);
    },buf->{
        int container=buf.readVarInt(),owned=buf.readVarInt(),limit=buf.readVarInt();
        long balance=buf.readVarLong();
        var prices=new ArrayList<Integer>(10);
        for(int i=0;i<10;i++)prices.add(buf.readVarInt());
        int count=buf.readVarInt();
        if(count<0 || count>StateLand.LIMIT) throw new IllegalArgumentException("Invalid state plot count");
        var free=new java.util.HashSet<Long>();
        for(int i=0;i<count;i++)free.add(buf.readLong());
        return new LandMarketPayload(container,owned,limit,balance,prices,free);
    });
    @Override public Type<LandMarketPayload> type(){return TYPE;}
}
