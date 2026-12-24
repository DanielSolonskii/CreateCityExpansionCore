package com.example.examplemod.city;

import net.minecraft.network.RegistryFriendlyByteBuf;

/** Private facts for a single recipient. Never persisted, never part of a public atlas. */
public record WarStatus(String task,int clock,boolean counted,int joining,int combat,boolean insured,
                        int height,int ultimatum,boolean issuer,boolean cash) {
    public static WarStatus simple(String call,int seconds){
        return new WarStatus(call,seconds,switch(call){case "hold","last","fight","defend"->true;default->false;},
                call.equals("joining")?seconds:0,call.equals("combat")?seconds:0,!call.equals("quiet"),0,
                call.equals("counter")||call.equals("pressure")?seconds:0,call.equals("pressure"),false);
    }
    public boolean delayed(){return task.equals("link") || task.equals("return");}
    public void write(RegistryFriendlyByteBuf b) {
        b.writeUtf(task,32);b.writeVarInt(clock);
        b.writeByte((counted?1:0)|(insured?2:0)|(issuer?4:0)|(cash?8:0));
        b.writeByte(joining);b.writeByte(combat);b.writeShort(height);b.writeVarInt(ultimatum);
    }
    public static WarStatus read(RegistryFriendlyByteBuf b) {
        var task=b.readUtf(32);int clock=b.readVarInt(),flags=b.readUnsignedByte();
        return new WarStatus(task,clock,(flags&1)!=0,b.readUnsignedByte(),b.readUnsignedByte(),(flags&2)!=0,
                b.readShort(),b.readVarInt(),(flags&4)!=0,(flags&8)!=0);
    }
}
