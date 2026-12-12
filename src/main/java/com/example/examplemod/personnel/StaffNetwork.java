package com.example.examplemod.personnel;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.nbt.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.Arrays;

@EventBusSubscriber(modid=Personnel.ID,bus=EventBusSubscriber.Bus.MOD)
public final class StaffNetwork {
    static final int CHUNK = 16384;
    record Message(String operation, CompoundTag data) implements CustomPacketPayload {
        static final Type<Message> TYPE = new Type<>(Personnel.id("personnel"));
        static final StreamCodec<RegistryFriendlyByteBuf,Message> CODEC = StreamCodec.of(
            (b,p) -> { b.writeUtf(p.operation,16); b.writeNbt(p.data); },
            b -> new Message(b.readUtf(16), java.util.Objects.requireNonNull(b.readNbt())));
        @Override public Type<Message> type() { return TYPE; }
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playBidirectional(Message.TYPE, Message.CODEC, (p,c) -> c.enqueueWork(() -> {
            if (c.player() instanceof ServerPlayer sp) receive(sp,p);
            else PersonnelClient.receive(p);
        }));
    }
    static void manifest(ServerPlayer sp) {
        var tag=new CompoundTag(); tag.putString("manifest",StaffCatalog.manifest.toString());
        send(sp,"manifest",tag);
    }
    static void open(ServerPlayer sp,int id,InteractionHand hand) {
        var tag=new CompoundTag(); tag.putInt("id",id); tag.putBoolean("off",hand==InteractionHand.OFF_HAND);
        if(id<0){
            var city=CityStaff.city(sp.serverLevel(),sp);
            CompoundTag quotas = city != null && !sp.isCreative()
                    ? CityStaff.get(sp.serverLevel()).quotas(city.getId()) : new CompoundTag();
            quotas.putBoolean("mayPlaceMerchant", sp.hasPermissions(2));
            tag.put("quotas", quotas);
        }
        send(sp,"open",tag);
    }
    static void send(ServerPlayer sp,String operation,CompoundTag data) {
        PacketDistributor.sendToPlayer(sp,new Message(operation,data));
    }
    static void receive(ServerPlayer sp,Message message) {
        var data=message.data;
        if (message.operation.equals("get")) {
            String hash=data.getString("hash");
            byte[] bytes=StaffCatalog.blobs.get(hash);
            int offset=data.getInt("offset");
            if (bytes==null || offset<0 || offset>=bytes.length || offset%CHUNK!=0) return;
            var part=new CompoundTag();
            part.putString("hash",hash); part.putInt("offset",offset); part.putInt("size",bytes.length);
            part.putByteArray("bytes",Arrays.copyOfRange(bytes,offset,Math.min(offset+CHUNK,bytes.length)));
            send(sp,"chunk",part); return;
        }
        if (message.operation.equals("label_save")) { CabinetPlate.save(sp,data); return; }
        var held=sp.getItemInHand(data.getBoolean("off")?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND);
        if (!held.is(Personnel.TERMINAL.get())) return;
        if (message.operation.equals("select")) {
            String job=data.getString("profession");
            if (Merchant.JOB.equals(job) ? !sp.hasPermissions(2)
                    : !sp.isCreative() && CityStaff.city(sp.serverLevel(),sp)==null) return;
            if(!Terminal.select(held,job,data.getString("model")))
                sp.displayClientMessage(net.minecraft.network.chat.Component.literal("Модель недоступна для этой профессии"),true);
            return;
        }
        if (!(sp.level().getEntity(data.getInt("id")) instanceof StaffNpc npc) || sp.distanceToSqr(npc)>64 || !sp.hasLineOfSight(npc)) return;
        boolean merchant = Merchant.isMerchant(npc);
        if (merchant ? !sp.hasPermissions(2) : !CityStaff.mayEdit(sp.serverLevel(),sp,npc)) return;
        if (message.operation.equals("trade_save")) {
            if (merchant && data.hasUUID("npc") && data.getUUID("npc").equals(npc.getUUID())
                    && data.contains("trade", Tag.TAG_COMPOUND)) {
                var settings = npc.settings();
                if (Merchant.setOffers(sp, npc, settings, data.getCompound("trade"))) {
                    npc.configure(settings);
                    Merchant.notify(sp, "Предложения торговца сохранены");
                }
            }
            return;
        }
        if (message.operation.equals("remove")) { npc.discard(); return; }
        if (!message.operation.equals("save")) return;
        var settings=npc.settings();
        String model=data.getString("model"), job=settings.getString("profession");
        if (model.length()>160) return;
        if (!sp.getServer().isSingleplayerOwner(sp.getGameProfile()) && !model.isEmpty()
                && !StaffCatalog.allowed(job,model) && !model.equals(settings.getString("model"))) return;
        CompoundTag pose=data.getCompound("pose");
        if (pose.size()>256) return;
        for (String bone:pose.getAllKeys()) {
            int[] angles=pose.getIntArray(bone);
            if (bone.length()>128 || angles.length!=3 || Arrays.stream(angles).anyMatch(a -> a < -180 || a > 180)) return;
        }
        var style=data.getCompound("style");
        if (style.size()>128) return;
        int worn=0;
        for(String key:java.util.List.copyOf(style.getAllKeys()))if(key.startsWith(StaffAttachment.PREFIX)){
            String name=style.getString(key);
            var catalog=StaffCatalog.manifest.getAsJsonObject("attachments");
            if(!key.equals(StaffAttachment.key(name)))return;
            if(catalog==null || !catalog.has(name) || !StaffAttachment.available(job,name)){
                if(!settings.getCompound("style").getString(key).equals(name))return;
                style.remove(key);continue;
            }
            if(++worn>StaffAttachment.LIMIT)return;
        }
        for (String key:style.getAllKeys()) if (key.length()>160 || !style.contains(key,Tag.TAG_STRING) || style.getString(key).length()>200) return;
        settings.put("style",style.copy()); settings.putLong("motionStart",sp.level().getGameTime());
        var offsets=data.getCompound("offsets");
        if(offsets.size()>256)return;
        for(String key:offsets.getAllKeys()){
            int[] v=offsets.getIntArray(key);
            if(key.length()>128 || v.length!=3 || Arrays.stream(v).anyMatch(n->n< -256 || n>256))return;
        }
        settings.put("offsets",offsets.copy());
        settings.put("pose",pose.copy()); settings.putString("model",model); settings.putBoolean("tracking",data.getBoolean("tracking"));
        if (data.contains("label")) {
            String label=data.getString("label").strip();
            if (!data.contains("label",Tag.TAG_STRING) || !CabinetPlate.validName(label)
                    || !data.hasUUID("npc") || !npc.getUUID().equals(data.getUUID("npc"))) return;
            String current=npc.hasCustomName()?npc.getCustomName().getString():"";
            if (!current.equals(data.getString("original"))) {
                sp.displayClientMessage(net.minecraft.network.chat.Component.literal("Имя уже изменилось. Сохранено текущее имя NPC"),true);
            } else StaffComputers.get(sp.serverLevel()).rename(sp.serverLevel(),npc,label);
        }
        npc.setYRot(Math.floorMod(data.getInt("facing"),360));
        npc.configure(settings);
    }
}
