package com.example.examplemod.client.screen;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.client.AllianceClient;
import com.example.examplemod.network.*;
import com.example.examplemod.network.GroupNetwork.Request;
import com.example.examplemod.network.GroupNetwork.Request.Action;
import com.example.examplemod.social.ChatReactions;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import java.util.function.Consumer;
import java.time.*;
import java.time.format.DateTimeFormatter;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;
import static com.example.examplemod.client.screen.SocialLayout.Rect;

/** Room directory and selected conversation share the private chat viewport and composer. */
final class GroupPane {
    private final ChatEmoji<UUID> emoji = new ChatEmoji<>();
    private final List<CompoundTag> groups = new ArrayList<>(), rows = new ArrayList<>(), friends = new ArrayList<>();
    private final Set<UUID> chosen = new LinkedHashSet<>();
    private final Map<UUID,String> drafts = new HashMap<>();
    private final Map<Rect,Runnable> buttons = new LinkedHashMap<>();
    private CompoundTag data = new CompoundTag();
    private UUID room, pending, lastRead, readRequest;
    boolean acknowledge(CompoundTag tag){
        if(!tag.getUUID("Request").equals(readRequest))return false;
        if(!tag.getString("Result").equals("ok"))lastRead=null;
        readRequest=null;
        return true;
    }
    private boolean alliance, creating, confirm;
    private String title="", error="", sent="";
    private Action action;
    private int page, scroll, max;
    private long requested;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static Component tr(String key,Object... args){return Component.translatable("gui.createcityexpansioncore.social."+key,args);}
    private static String time(long millis){return TIME.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));}
    int limit(){return creating?32:256;}
    boolean reading(UUID id, boolean union) {
        return id.equals(room) && alliance == union && page == 0 && scroll >= max;
    }

    boolean active(){return creating || room!=null;}
    boolean supported(){
        var c=Minecraft.getInstance().getConnection();
        return c!=null && c.hasChannel(Request.TYPE);
    }

    void reset(EditBox input) {
        if(room!=null)drafts.put(room,input.getValue());
        room=pending=lastRead=readRequest=null;
        creating=alliance=confirm=false;
        data=new CompoundTag();
        page=scroll=max=0;
        error="";
        buttons.clear();
        emoji.close();
        chosen.clear();
        requested=0;
    }

    void select(UUID id,boolean union,String name,EditBox input){
        reset(input);
        room=id; alliance=union; title=name; creating=id==null;
        input.setMaxLength(creating?32:256);
        input.setValue(creating?"":drafts.getOrDefault(id,""));
        input.setHint(tr(creating?"group_title":"message_hint"));
        scroll=creating?0:Integer.MAX_VALUE;
        if(creating)friends.clear();
        request(creating?Action.FRIENDS:Action.LIST,null,"");
    }

    void tick(long now){
        if(pending!=null && now-requested>8000){pending=null;error="timeout";}
        if(pending==null && !creating && now-requested>3000)request(Action.LIST,null,"");
    }

    private void request(Action next,UUID message,String text){
        if(pending!=null && action!=Action.LIST && action!=Action.READ)return;
        if(!alliance&&!supported())return;
        pending=UUID.randomUUID();
        requested=Util.getMillis();
        action=next;
        sent=text;
        if(alliance){
            var kind=switch(next){
                case SEND -> AllianceBook.Action.CHAT;
                case REACT -> AllianceBook.Action.REACT;
                default -> AllianceBook.Action.VIEW;
            };
            var command=new AllianceBook.Command(pending,kind,room,message,0,text,"",0,0);
            PacketDistributor.sendToServer(new AllianceRequestPayload(command,0,page));
        }else PacketDistributor.sendToServer(new Request(pending,next,room,message,text,List.copyOf(chosen),page));
    }

    boolean matches(CompoundTag tag,boolean union){
        return pending!=null && alliance==union && tag.hasUUID("Request") && pending.equals(tag.getUUID("Request"));
    }

    void accept(CompoundTag tag,EditBox input){
        pending=null;
        String result=tag.getString("Result");
        if(!Set.of("ok","duplicate","sent").contains(result)){
            error=result;
            if(result.equals("busy")){lastRead=null;return;}
        }else if(action!=Action.LIST) error="";
        if(!alliance){
            if(tag.contains("Groups")){
                groups.clear();
                for(var raw:tag.getList("Groups",10))groups.add((CompoundTag)raw);
                groups.sort(Comparator.comparingLong((CompoundTag t)->t.getLong("Time")).reversed());
            }
            if(action==Action.FRIENDS){
                for(var raw:tag.getList("Friends",10))friends.add((CompoundTag)raw);
                friends.sort(Comparator.comparing(t->t.getString("Name"),String.CASE_INSENSITIVE_ORDER));
            }
            if(action==Action.CREATE && tag.hasUUID("Room")){
                creating=false;room=tag.getUUID("Room");title=tag.getString("Name");
                chosen.clear();input.setValue("");input.setMaxLength(256);input.setHint(tr("message_hint"));
                scroll=Integer.MAX_VALUE;
            }
        }
        if(room==null)return;
        if(!tag.getBoolean("Member")){
            reset(input);input.setValue("");input.setMaxLength(500);return;
        }
        if(alliance)title=tag.getCompound("Alliance").getString("Name");
        if(action==Action.SEND && Set.of("ok","sent","duplicate").contains(result)){
            if(input.getValue().equals(sent))input.setValue("");
            scroll=Integer.MAX_VALUE;
        }
        if(page==0 && scroll>=max)scroll=Integer.MAX_VALUE;
        data=tag;
        page=tag.getInt("ChatPage");
    }

    int directory(String query){
        rows.clear();
        var own=AllianceClient.ownSummary();
        if(own.hasUUID("Id") && own.getString("Name").toLowerCase(Locale.ROOT).contains(query))rows.add(own);
        for(var group:groups)if(group.getString("Name").toLowerCase(Locale.ROOT).contains(query))rows.add(group);
        return rows.size();
    }
    CompoundTag row(int index){return rows.get(index);}
    void drawRow(GuiGraphics g,Font f,Rect r,int index,boolean hover){
        var item=row(index);
        boolean union=item.contains("Emblem");
        rounded(g,r.x(),r.y(),r.width(),r.height(),4,item.getUUID("Id").equals(room)?0xff493b28:hover?RAISED:SURFACE);
        if(union && !item.getBoolean("Founded"))SocialHubIcons.Icon.EDIT.draw(g,r.x()+10,r.y()+11,true,0);
        else if(union)AllianceScreen.drawEmblem(g,r.x()+6,r.y()+7,24,item.getInt("Color"),item.getInt("Emblem"));
        else SocialHubIcons.Icon.FRIENDS.draw(g,r.x()+10,r.y()+11,true,0);
        label(g,f,item.getString("Name"),r.x()+36,r.y()+7,r.width()-70,ACCENT);
        int unread=item.getInt("Unread");
        if(unread>0)g.drawString(f,""+unread,r.right()-26,r.y()+7,ACCENT,false);
        String preview=item.getString("Preview");
        if(preview.isEmpty())preview=union?stateChat(item):tr("group").getString();
        label(g,f,preview,r.x()+36,r.y()+22,r.width()-43,MUTED);
    }

    private static String stateChat(CompoundTag state) {
        return SocialHubScreen.tr(state.getBoolean("Founded") ? "alliance_chat" : "draft_chat").getString();
    }

    private static void label(GuiGraphics g,Font f,String text,int x,int y,int width,int color){
        var c=ChatEmoji.formatted(text);
        if(f.width(c)>width)c=ChatEmoji.formatted(f.substrByWidth(c,width-8).getString()+"…");
        g.drawString(f,c,x,y,color,false);
    }

    private void button(GuiGraphics g,Font font,Rect r,String text,double mx,double my,Runnable click){
        buttons.put(r,click);
        rounded(g,r.x(),r.y(),r.width(),r.height(),4,r.contains(mx,my)?0xff71522b:RAISED);
        g.drawCenteredString(font,text,r.x()+r.width()/2,r.y()+(r.height()-8)/2,ACCENT);
    }

    void draw(GuiGraphics g,Font f,SocialLayout l,EditBox input,double mx,double my,float pt,Runnable close){
        buttons.clear();
        var h=l.chatHeader();var b=l.messages();var field=l.input();
        rounded(g,h.x(),h.y(),h.width(),h.height(),4,SURFACE);
        rounded(g,b.x(),b.y(),b.width(),b.height(),4,INSET);
        button(g,f,l.chatBack(),"‹",mx,my,close);
        label(g,f,creating?tr("new_group").getString():title,h.x()+40,h.y()+7,h.width()-175,ACCENT);
        String note=creating?tr("select_friends",chosen.size()).getString():alliance?stateChat(data.getCompound("Alliance")):data.getString("Members");
        if(!error.isEmpty())note=tr("result."+error).getString();
        label(g,f,note,h.x()+40,h.y()+23,h.width()-52,error.isEmpty()?MUTED:0xffff926d);
        if(!creating){
            if(!alliance)button(g,f,new Rect(h.right()-78,h.y()+3,72,17),tr(confirm?"confirm":"leave").getString(),mx,my,()->{
                if(confirm)request(Action.LEAVE,null,"");confirm=!confirm;
            });
            if(data.getInt("ChatTotal")>40){
                if(page>0)button(g,f,new Rect(h.right()-129,h.y()+3,21,17),"↓",mx,my,()->history(-1));
                if((page+1)*40<data.getInt("ChatTotal"))button(g,f,new Rect(h.right()-105,h.y()+3,21,17),"↑",mx,my,()->history(1));
            }
        }
        var scissor=l.screen(b);
        g.flush();g.enableScissor(scissor.x(),scissor.y(),scissor.right(),scissor.bottom());
        try{
            if(creating){
                max=Math.max(0,friends.size()*26+8-b.height());
                if(friends.isEmpty())label(g,f,tr("need_friends").getString(),b.x()+10,b.y()+15,b.width()-20,MUTED);
                for(int i=0;i<friends.size();i++){
                    var friend=friends.get(i);UUID id=friend.getUUID("Id");
                    var r=new Rect(b.x()+5,b.y()+4+i*26-scroll,b.width()-10,23);
                    if(r.bottom()<=b.y()||r.y()>=b.bottom())continue;
                    button(g,f,r,(chosen.contains(id)?"✓  ":"+  ")+friend.getString("Name"),mx,my,()->{
                        if(!chosen.remove(id)&&chosen.size()<15)chosen.add(id);
                    });
                }
            }else drawChat(g,f,b,mx,my);
        }finally{g.flush();g.disableScissor();}
        if(input.isVisible()){
            WorldMapChrome.field(g,field.x(),field.y(),field.width(),field.height(),input.isFocused(),field.contains(mx,my));
            input.render(g,(int)mx,(int)my,pt);
            if(!creating)emoji.composer(g,field.right(),field.y());
            button(g,f,l.send(),creating?tr("create_group").getString():tr("send").getString(),mx,my,()->send(input));
        }
        emoji.overlay(g);
    }

    private void history(int delta){
        if(pending!=null)return;
        page+=delta; scroll=Integer.MAX_VALUE; request(Action.LIST,null,"");
    }

    private void drawChat(GuiGraphics g,Font f,Rect b,double mx,double my){
        emoji.begin(b,data.getBoolean("Member"),mx,my);
        var log=data.getList("Chat",10);
        boolean align=scroll==Integer.MAX_VALUE;
        int y=7;
        for(var raw:log){
            var m=(CompoundTag)raw;
            var chips=ChatReactions.readSummary(m);
            var text=ChatEmoji.wrap(f,m.getString("Text"),b.width()-66);
            boolean own=m.getUUID("Author").equals(Minecraft.getInstance().player.getUUID());
            String author=m.getString("Name")+(alliance?" · "+m.getString("CityName"):"");
            int width=Math.clamp(Math.max(Math.max(text.width()+18,ChatEmoji.chipWidth(chips)+14),f.width(author)+60),116,b.width()-32);
            int height=text.height()+31+(chips.isEmpty()?0:18);
            int x=own?b.right()-width-8:b.x()+8,top=b.y()+y-scroll;
            if(top+height>b.y()&&top<b.bottom()){
                rounded(g,x,top,width,height,5,own?0xff2b4139:RAISED);
                emoji.bubble(g,f,m.getUUID("Id"),new Rect(x,top,width,height),chips);
                label(g,f,author,x+8,top+6,width-54,own?0xff96c8ae:ACCENT);
                g.drawString(f,time(m.getLong("Time")),x+width-39,top+6,MUTED,false);
                text.draw(g,f,x+8,top+21);
            }
            y+=height+7;
        }
        max=Math.max(0,y-b.height());
        scroll=Math.clamp(scroll,0,max);
        if(align){drawChat(g,f,b,mx,my);return;}
        if(log.isEmpty())label(g,f,tr("group_empty").getString(),b.x()+10,b.y()+14,b.width()-20,MUTED);
        else if(page==0&&scroll==max&&pending==null&&data.getBoolean("Member")){
            var last=log.getCompound(log.size()-1).getUUID("Id");
            if(!last.equals(lastRead)){
                lastRead=last;
                if(alliance)PacketDistributor.sendToServer(new CommunityRequestPayload(readRequest=UUID.randomUUID(),CommunityRequestPayload.Action.READ_ALLIANCE,null,room,last,0,0,""));
                else request(Action.READ,last,"");
            }
        }
    }

    boolean writable(){return creating||page==0&&data.getBoolean("Member");}
    void send(EditBox input){
        if(!writable()||input.getValue().isBlank())return;
        if(creating&&chosen.size()<2){error="need_two";return;}
        request(creating?Action.CREATE:Action.SEND,null,input.getValue());
    }
    boolean click(double x,double y,int key,SocialLayout l,EditBox input,Consumer<EditBox> focus){
        if(!creating && emoji.click(x,y,key,input,256,()->focus.accept(input),(id,value)->request(Action.REACT,id,value)))return true;
        if(key==0)for(var entry:buttons.entrySet()){
            var r=entry.getKey();
            if(r.contains(x,y)&&(!creating||r.width()!=l.messages().width()-10||l.messages().contains(x,y))){
                entry.getValue().run();return true;
            }
        }
        return false;
    }
    void scroll(double delta){emoji.close();scroll=Math.clamp(scroll-(int)(delta*26),0,max);}
    boolean dismiss(){return emoji.close();}
}
