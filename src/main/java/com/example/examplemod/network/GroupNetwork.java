package com.example.examplemod.network;

import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.client.screen.SocialScreen;
import com.example.examplemod.social.*;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.*;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class GroupNetwork {
    public record Request(UUID id, Action action, UUID room, UUID message, String text, List<UUID> members, int page)
            implements CustomPacketPayload {
        public enum Action { LIST, CREATE, SEND, REACT, READ, LEAVE, FRIENDS }
        public Request {
            members = List.copyOf(members);
            if (members.size()>15 || page<0 || page>4 || text.length()>256) throw new IllegalArgumentException();
        }
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","group_request"));
        public Type<Request> type(){return TYPE;}
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((b,r)->{
            b.writeUUID(r.id); b.writeEnum(r.action);
            b.writeNullable(r.room,(buf,id)->buf.writeUUID(id));
            b.writeNullable(r.message,(buf,id)->buf.writeUUID(id));
            b.writeUtf(r.text,256); b.writeVarInt(r.members.size());
            r.members.forEach(b::writeUUID);
            b.writeVarInt(r.page);
        },b->{
            var id=b.readUUID(); var action=b.readEnum(Action.class);
            UUID room=b.readNullable(buf->buf.readUUID()), message=b.readNullable(buf->buf.readUUID());
            String text=b.readUtf(256);
            int size=b.readVarInt();
            if(size<0||size>15)throw new IllegalArgumentException();
            var members=new ArrayList<UUID>();
            for(int i=0;i<size;i++)members.add(b.readUUID());
            return new Request(id,action,room,message,text,members,b.readVarInt());
        });
    }

    public record State(CompoundTag data) implements CustomPacketPayload {
        public static final Type<State> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","group_state"));
        public Type<State> type(){return TYPE;}
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of(
                (b,p)->b.writeNbt(p.data), b->new State(Objects.requireNonNull(b.readNbt())));
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var channel=event.registrar("friend-groups-1").optional();
        channel.playToServer(Request.TYPE,Request.CODEC,(r,c)->c.enqueueWork(()->{
            if(c.player() instanceof ServerPlayer player) handle(player,r);
        }));
        channel.playToClient(State.TYPE,State.CODEC,(r,c)->c.enqueueWork(()->SocialScreen.acceptGroup(r.data(),false)));
    }

    private static void handle(ServerPlayer player, Request r) {
        var server=player.getServer();
        var actor=player.getUUID();
        var budget=player.getPersistentData();
        long second=System.currentTimeMillis()/1000;
        if(budget.getLong("GroupWindow")!=second){
            budget.putLong("GroupWindow",second); budget.putInt("GroupRequests",0);
        }
        var out=new CompoundTag();
        String result="busy";
        int count=budget.getInt("GroupRequests");
        if(count<6){
            budget.putInt("GroupRequests",count+1);
            var data=FriendGroups.get(server);
            var social=SocialSavedData.get(server).book;
            result=switch(r.action()){
                case LIST, FRIENDS -> "ok";
                default -> data.apply(actor,social,r,System.currentTimeMillis());
            };
            if (result.equals("ok") && (r.action() == Request.Action.SEND || r.action() == Request.Action.READ
                    || r.action() == Request.Action.LEAVE)) data.updateInbox(server,actor,social,r);
            var selected=r.action()==Request.Action.CREATE && result.equals("ok") ? r.id() : r.room();
            out=data.view(actor,selected,r.page(),id->PlayerNames.name(server,id));
            if(r.action()==Request.Action.FRIENDS){
                var friends=new ListTag();
                for(var id:social.contacts(actor))if(social.relation(actor,id)==SocialBook.Relation.FRIEND){
                    var tag=new CompoundTag();tag.putUUID("Id",id);tag.putString("Name",PlayerNames.name(server,id));friends.add(tag);
                }
                out.put("Friends",friends);
            }
        }
        out.putUUID("Request",r.id());
        out.putString("Result",result);
        PacketDistributor.sendToPlayer(player,new State(out));
    }
}
