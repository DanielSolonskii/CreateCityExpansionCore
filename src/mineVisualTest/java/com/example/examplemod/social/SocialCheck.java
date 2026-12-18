package com.example.examplemod.social;
import com.example.examplemod.network.*;
import com.example.examplemod.client.screen.SocialLayout;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import io.netty.buffer.Unpooled;
import java.util.*;
import static com.example.examplemod.social.SocialBook.*;
public final class SocialCheck {
    private static int checks;
    private static void require(boolean b,String reason){checks++;if(!b)throw new AssertionError(reason);}
    private static String apply(SocialBook b,UUID a,UUID c,Action action,String text){return b.apply(a,c,action,b.revision(a),text,0,1000,UUID.randomUUID());}
    public static void main(String[] args){
        groups();
        com.example.examplemod.client.screen.ChatEmojiCheck.run();
        var data=new SocialSavedData();var b=data.book;UUID a=UUID.randomUUID(),c=UUID.randomUUID(),outsider=UUID.randomUUID();
        require(apply(new SocialBook(),a,c,Action.SEND,"hello").equals("ok"),"non-friends can send");
        require(apply(b,a,a,Action.REQUEST,"").equals("self"),"self request rejected");
        require(apply(b,a,c,Action.REQUEST,"").equals("ok"),"friend request");require(b.relation(c,a)==Relation.INCOMING,"recipient sees incoming");
        require(apply(b,outsider,c,Action.ACCEPT,"").equals("state"),"outsider cannot accept another request");
        require(apply(b,a,c,Action.ACCEPT,"").equals("state"),"sender cannot accept own request");
        require(apply(b,c,a,Action.ACCEPT,"").equals("ok"),"receiver accepts");require(b.relation(a,c)==Relation.FRIEND&&b.relation(c,a)==Relation.FRIEND,"mutual friendship");
        long revision=b.revision(a);UUID nonce=UUID.randomUUID();require(b.apply(a,c,Action.SEND,revision,"Привет 👋",0,1234,nonce).equals("ok"),"send unicode");
        require(b.apply(a,c,Action.SEND,revision,"Привет 👋",0,1234,nonce).equals("duplicate"),"replay acknowledged without second message");
        require(b.apply(a,c,Action.SEND,revision,"different",0,1234,UUID.randomUUID()).equals("stale"),"old revision cannot send new message");
        require(b.messages(outsider,c,0).isEmpty()&&b.messages(outsider,a,0).isEmpty(),"outsider has no private history");require(b.unread(c,a)==1&&b.unread(a,c)==0,"recipient-only unread");
        long last=b.messages(c,a,0).getLast().id();require(b.apply(c,a,Action.READ,0,"",last+1,0,UUID.randomUUID()).equals("invalid"),"cannot mark unseen future read");
        require(b.apply(c,a,Action.READ,0,"",last,0,UUID.randomUUID()).equals("ok")&&b.unread(c,a)==0,"mark actual returned cursor read");
        require(apply(b,a,c,Action.SEND,"\n").equals("invalid"),"control text rejected");require(apply(b,a,c,Action.SEND,"x".repeat(501)).equals("invalid"),"oversized text rejected");
        var legacy = SocialSavedData.load(data.save(new CompoundTag(), null), null);
        require(legacy.book.messages(a,c,0).getFirst().reactions().choices().isEmpty(), "messages without reactions load");
        require(b.react(outsider,c,last,"❤").equals("stale"), "outsider cannot react in another dialog");
        require(b.react(c,a,last+1,"🔥").equals("stale"), "unknown message rejected");
        require(b.react(c,a,last,"text").equals("invalid"), "arbitrary reactions rejected");
        long oldRevision = b.revision(a);
        require(b.lastMessageId(a,c)==last && b.lastMessageId(a,outsider)==0, "dialog order uses last message id");
        require(b.react(c,a,last,"🔥").equals("ok") && b.react(c,a,last,"🔥").equals("ok"), "repeated set is safe");
        require(b.react(a,c,last,"❤").equals("ok") && b.react(c,a,last,"❤").equals("ok"), "both may react and change");
        var page = SocialReactions.page(nonce,c,b.messages(c,a,0));
        require(page.rows().get(last).equals(List.of(new ChatReactions.Chip("❤",2,true))), "same reaction grouped");
        require(b.react(c,a,last,"").equals("ok") && b.react(c,a,last,"").equals("ok"), "repeated clear is safe");
        require(b.lastMessageId(a,c)==last && b.revision(a)==oldRevision && b.unread(a,c)==0 && b.unread(c,a)==0, "reaction does not disturb compose or read state");
        require(SocialReactions.page(nonce,c,b.messages(c,a,0)).rows().get(last)
                .equals(List.of(new ChatReactions.Chip("❤",1,false))), "private reaction ownership is per viewer");
        var restored=SocialSavedData.load(data.save(new CompoundTag(),null),null);var rb=restored.book;
        require(rb.relation(a,c)==Relation.FRIEND&&rb.messages(c,a,0).getFirst().text().equals("Привет 👋"),"restart keeps friends and message");
        require(rb.unread(c,a)==0,"restart keeps read cursor");require(rb.apply(a,c,Action.SEND,revision,"retry",0,9999,nonce).equals("duplicate"),"restart preserves replay protection");
        require(rb.messages(a,c,0).getFirst().reactions().choices().equals(Map.of(a,"❤")), "reaction survives restart");
        require(apply(rb,c,a,Action.REMOVE,"").equals("ok"),"remove friend");require(apply(rb,a,c,Action.SEND,"hello").equals("ok"),"removal preserves messaging");require(!rb.messages(a,c,0).isEmpty(),"remove preserves history");
        require(apply(rb,a,c,Action.REQUEST,"").equals("ok"),"can request again");require(apply(rb,c,a,Action.BLOCK,"").equals("ok"),"block cancels request");require(rb.requests.isEmpty()&&rb.relation(a,c)==Relation.UNAVAILABLE,"blocking cancels and hides reason from sender");
        require(rb.react(a,c,last,"👍").equals("permission") && rb.react(c,a,last,"").equals("permission"), "block disables reactions in both directions");
        require(apply(rb,a,c,Action.REQUEST,"").equals("state"),"blocked cannot re-request");require(apply(rb,c,a,Action.UNBLOCK,"").equals("ok")&&rb.relation(a,c)==Relation.NONE,"unblock does not restore friendship");
        apply(rb,a,c,Action.REQUEST,"");apply(rb,c,a,Action.ACCEPT,"");
        for(int i=0;i<225;i++)require(apply(rb,a,c,Action.SEND,"message "+i).equals("ok"),"history append");
        require(rb.dialogs.get(Pair.of(a,c)).size()==HISTORY_LIMIT,"bounded history");var latest=rb.messages(a,c,0);var earlier=rb.messages(a,c,latest.getFirst().id());require(latest.size()==20&&earlier.size()==20&&earlier.getLast().id()<latest.getFirst().id(),"history paging has no overlaps");
        require(rb.react(a,c,last,"👍").equals("stale"), "evicted message cannot acquire reactions");
        require(rb.react(a,c,earlier.getLast().id(),"😂").equals("ok"), "older pages can receive reactions");
        require(SocialReactions.page(nonce,a,rb.messages(a,c,0)).rows().isEmpty(), "other pages do not leak reactions");
        var capped=new SocialBook();for(int i=0;i<CONTACT_LIMIT;i++)apply(capped,a,UUID.randomUUID(),Action.REQUEST,"");require(apply(capped,a,outsider,Action.REQUEST,"").equals("full"),"request spam cannot exceed cap");
        var global=new SocialBook();for(int group=0;group<250;group++){
            var pair=Pair.of(UUID.randomUUID(),UUID.randomUUID());var history=new ArrayList<Message>();
            for(int i=0;i<200;i++)history.add(new Message(++global.sequence,UUID.randomUUID(),pair.first(),0,"old"));global.dialogs.put(pair,history);
        }
        global.friends.add(Pair.of(a,c));require(apply(global,a,c,Action.SEND,"new").equals("ok"),"global retention accepts new messages");
        require(global.dialogs.values().stream().mapToInt(List::size).sum()==GLOBAL_MESSAGES,"global history budget stays bounded");
        packets(a,c,latest);
        var previousRows = List.of(new SocialLayout.MessageSpan(41, 20, 40),
                new SocialLayout.MessageSpan(42, 65, 40), new SocialLayout.MessageSpan(43, 110, 40));
        var nextRows = List.of(new SocialLayout.MessageSpan(42, 20, 40),
                new SocialLayout.MessageSpan(43, 65, 40), new SocialLayout.MessageSpan(44, 110, 40));
        require(SocialLayout.anchorMessages(78, previousRows, nextRows) == 33,
                "background refresh preserves the position inside a message when an older row drops out");
        require(SocialLayout.anchorMessages(78, previousRows, previousRows) == 78,
                "repeated updates with the same messages do not move the scroll");
        require(SocialLayout.anchorMessages(78, previousRows, List.of()) == 78,
                "a refresh without a shared message leaves the scroll for the viewport to clamp");
        for(int width:new int[]{240,320,480,700,960})for(int height:new int[]{180,240,360,600}){
            var l=SocialLayout.calculate(width,height);require(l.x()>=0&&l.y()>=0&&l.width()*l.scale()<=width&&l.height()*l.scale()<=height,"window fits GUI scale");
            require(l.messages().height()>0&&l.input().right()<l.send().x(),"message and composer geometry");
            var r=l.send();require(r.contains(l.localX(l.x()+(r.x()+2)*l.scale()),l.localY(l.y()+(r.y()+2)*l.scale())),"hitbox uses render transform");
            require(l.screen(l.messages()).height()>0,"absolute scissor exists");
            require(l.chatHeader().contains(l.chatMenu().x(),l.chatMenu().y())
                    && l.chatMenu().right()<l.chatHeader().right(),"chat menu stays inside the header");
            require(l.chatHeader().bottom()<l.messages().y()
                    && l.chatMenuItem(6).bottom()<=l.detail().bottom(),"history and full action menu fit");
        }
        System.out.println("PASS: "+checks+" social lifecycle, privacy, replay, persistence, packet and layout checks");
    }
    private static void groups() {
        var data=new FriendGroups();
        var book=new SocialBook();
        UUID owner=UUID.randomUUID(), a=UUID.randomUUID(), b=UUID.randomUUID(), outsider=UUID.randomUUID();
        UUID room=UUID.randomUUID(), message=UUID.randomUUID();
        var create=new GroupNetwork.Request(room,GroupNetwork.Request.Action.CREATE,null,null,"Team",List.of(a,b),0);
        require(data.apply(owner,book,create,1).equals("permission"),"unrelated users cannot be added");
        book.friends.add(Pair.of(owner,a));book.friends.add(Pair.of(owner,b));
        book.blocks.add(new Edge(a,b));
        require(data.apply(owner,book,create,1).equals("permission"),"blocked friends cannot be grouped");
        book.blocks.clear();
        require(data.apply(owner,book,create,1).equals("ok"),"create group from friends");
        var send=new GroupNetwork.Request(message,GroupNetwork.Request.Action.SEND,room,null,"Hi 🔥",List.of(),0);
        require(data.apply(outsider,book,send,2).equals("permission"),"nonmember cannot post");
        require(data.apply(a,book,send,2).equals("ok")&&data.apply(a,book,send,2).equals("duplicate"),"group send and retry");
        var react=new GroupNetwork.Request(UUID.randomUUID(),GroupNetwork.Request.Action.REACT,room,message,"👍",List.of(),0);
        require(data.apply(b,book,react,3).equals("ok"),"member can react");
        require(data.apply(outsider,book,react,4).equals("permission"),"outsider cannot react");
        data=FriendGroups.load(data.save(new CompoundTag(),null),null);
        var view=data.view(b,room,0,UUID::toString);
        var item=view.getList("Chat",10).getCompound(0);
        require(item.getString("Text").equals("Hi 🔥")&&!item.contains("Reactions")
            &&ChatReactions.readSummary(item).getFirst().mine(),"group history and projected reactions survive reload");
        require(view.getList("Groups",10).getCompound(0).getInt("Unread")==1,"group unread count");
        require(!data.view(outsider,room,0,UUID::toString).contains("Chat"),"no private projection");
        var leave=new GroupNetwork.Request(UUID.randomUUID(),GroupNetwork.Request.Action.LEAVE,room,null,"",List.of(),0);
        require(data.apply(b,book,leave,5).equals("ok")&&!data.view(b,room,0,UUID::toString).contains("Chat"),"leave revokes access");
        book.blocks.add(new Edge(a,b));
        require(apply(book,a,b,Action.SEND,"test").equals("permission")&&apply(book,b,a,Action.SEND,"test").equals("permission"),"blocking prevents direct messages both ways");
    }

    private static void packets(UUID a,UUID c,List<Message> messages){var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);try {
        var request=new SocialRequestPayload(UUID.randomUUID(),c,Action.SEND,3,"hello","name",0,0,0);SocialRequestPayload.STREAM_CODEC.encode(buffer,request);require(SocialRequestPayload.STREAM_CODEC.decode(buffer).equals(request),"request codec");buffer.clear();
        var state=new SocialStatePayload(request.request(),"ok",4,c,"Friend",Relation.FRIEND,0,0,1,List.of(new SocialStatePayload.Contact(c,"Friend",false,Relation.FRIEND,3)),messages,true,0,3);SocialStatePayload.STREAM_CODEC.encode(buffer,state);require(SocialStatePayload.STREAM_CODEC.decode(buffer).equals(state),"bounded response codec");
        buffer.clear();
        var reaction = new SocialRequestPayload(request.request(),c,Action.REACT,messages.getFirst().id(),"🔥","",2,0,1234);
        SocialRequestPayload.STREAM_CODEC.encode(buffer,reaction);
        require(SocialRequestPayload.STREAM_CODEC.decode(buffer).equals(reaction), "reaction id independent of history cursor");
        buffer.clear();
        var page = new SocialReactions(request.request(),Map.of(23L,List.of(new ChatReactions.Chip("🔥",1,true),
                new ChatReactions.Chip("👍",1,false))));
        SocialReactions.STREAM_CODEC.encode(buffer,page);
        require(SocialReactions.STREAM_CODEC.decode(buffer).equals(page),"reaction page codec");
        buffer.clear();
        var previews = new SocialDialogPreviews(request.request(), List.of(
                new SocialDialogPreviews.Entry(c, messages.getLast().id(), 1234, "Последнее сообщение")));
        SocialDialogPreviews.STREAM_CODEC.encode(buffer, previews);
        require(SocialDialogPreviews.STREAM_CODEC.decode(buffer).equals(previews), "dialog preview codec");
    }finally{buffer.release();}}
}
