package com.example.examplemod.community;
import com.example.examplemod.city.*;
import com.example.examplemod.projects.*;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.alliance.*;
import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.auth.PlayerDisplayNames;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.*;
import java.util.*;
/** Small recipient-scoped projection; no city/member directory or financial data. */
public final class CommunitySummary {
    private CommunitySummary(){}
    static void memberships(ServerPlayer player,CompoundTag out,CityManager manager) {
        var list=new ListTag();
        for(var city:manager.getMemberCities(player.getUUID())) {
            var row=new CompoundTag();row.putUUID("Id",city.getId());row.putString("Name",city.getName());
            row.putBoolean("Additional",!city.hasPrimaryMember(player.getUUID()));list.add(row);
        }
        out.put("Memberships",list);
    }
    public static CompoundTag build(ServerPlayer p,CompoundTag out,boolean includeInbox,int page){
        var s=p.getServer();var cities=CityManager.get(s.overworld());var own=cities.getMemberCity(p.getUUID());var inbox=CommunityInbox.get(s);var social=com.example.examplemod.social.SocialSavedData.get(s).book;
        memberships(p,out,cities);
        if(!includeInbox)out.put("BoardProjects",com.example.examplemod.projectboard.BoardMapIndex.communityFeed(s,false));
        out.putString("SelfName",PlayerNames.name(p));out.putString("OwnRole",own==null?"":own.getMember(p.getUUID()).getRole().name());
        if(own!=null){out.putUUID("OwnCity",own.getId());out.putString("OwnName",own.getName());out.putInt("OwnColor",own.getColorRgb());out.putInt("OwnMembers",own.getMemberCount());}
        out.putInt("Unread",(int)social.dialogs.keySet().stream().filter(pair->pair.includes(p.getUUID())&&social.unread(p.getUUID(),pair.other(p.getUUID()))>0).count());
        out.putInt("FriendRequests",(int)social.requests.stream().filter(e->e.to().equals(p.getUUID())).count());
        var actor = ProjectNetworkHandlers.actor(p, cities, own);
        var projects = EconomyManager.get(s.overworld()).projects();
        inbox.projectPage(p.getUUID(), out, includeInbox, page, id -> {
            var project = projects.get(id);
            return project != null && CommunityActions.visible(project, actor) ? project : null;
        }, projects.journal());
        if (includeInbox) {
            for (Tag raw : out.getList("Inbox", Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) raw;
                String kind = row.getString("Kind");
                String recorded = row.getString("Name");
                if (row.hasUUID("Peer") && (kind.equals("message") || kind.equals("friend_request")
                        || kind.equals("friend_accepted") || kind.equals("friend_request_closed"))) {
                    row.putString("Name", PlayerNames.historical(s, row.getUUID("Peer"), recorded));
                } else if (kind.startsWith("cr_") && !kind.equals("cr_deposit") && !kind.equals("cr_withdraw")) {
                    // Legacy bank notices store only the formatted amount and the counterparty label.
                    String separator = " CR · ";
                    int at = recorded.indexOf(separator);
                    if (at < 0) continue;
                    int start = at + separator.length();
                    String label = recorded.substring(start);
                    if (PlayerDisplayNames.placeholder(null, label))
                        row.putString("Name", recorded.substring(0,start) + PlayerDisplayNames.UNKNOWN);
                }
            }
        }
        var tasks=new ListTag();
        for(var c:cities.getCities()){var invite=c.getInvite(p.getUUID());if(invite!=null&&tasks.size()<24){var t=task("invite",c.getId(),c.getName(),"invite");t.putUUID("Token",invite.token());t.putBoolean("Allowed",cities.getMemberCity(p.getUUID())==null&&(invite.getInvokerId()==null||c.isAdmin(invite.getInvokerId())));tasks.add(t);}}
        int projectTotal=0;
        for(var project:EconomyManager.get(s.overworld()).projects().all())if(CommunityActions.visible(project,actor)&&!project.status().terminal()){
            projectTotal++;String action=CommunityActions.attention(project,actor);if(!action.isBlank()&&tasks.size()<24){var t=task("project",project.id(),project.title(),action);t.putString("Status",project.status().name());t.putBoolean("Allowed",true);tasks.add(t);}
        }
        var alliances=AllianceSavedData.get(s).book;
        if(own!=null){var a=alliances.city(own.getId());if(a!=null){out.putUUID("AllianceId",a.id);out.putString("AllianceName",a.name);var ref=new AllianceBook.CityRef(own.getId(),own.getName(),own.getOwner(),own.getMembers().stream().map(CityMember::getPlayerId).collect(java.util.stream.Collectors.toSet()));
            UUID read=inbox.allianceRead(p.getUUID(),a.id);int at=-1;for(int i=0;i<a.chat.size();i++)if(a.chat.get(i).id().equals(read))at=i;
            boolean unread=read==null?inbox.history(p.getUUID()).stream().anyMatch(e->!e.read()&&e.kind().equals("alliance_message")&&a.id.equals(e.alliance())):a.chat.subList(at+1,a.chat.size()).stream().anyMatch(m->!m.author().equals(p.getUUID()));out.putInt("AllianceUnread",unread?1:0);
            for(var vote:a.proposals.values())if(tasks.size()<24&&vote.expires>System.currentTimeMillis()
                    && alliances.canVote(a,ref,p.getUUID(),vote))tasks.add(task("council",a.id,a.name,"vote"));
        }
            for(var incoming:alliances.all())if(tasks.size()<24&&incoming.invitations.getOrDefault(own.getId(),0L)>System.currentTimeMillis()){var t=task("alliance",incoming.id,incoming.name,"alliance");t.putBoolean("Allowed",own.isOwner(p.getUUID()));tasks.add(t);}
        }
        out.putInt("ProjectCount",projectTotal);out.put("Tasks",tasks);out.putInt("TaskCount",tasks.size());out.putString("Result","ok");return out;
    }
    private static CompoundTag task(String kind,UUID id,String name,String action){var t=new CompoundTag();t.putString("Kind",kind);t.putUUID("Id",id);t.putString("Name",name);t.putString("Action",action);t.putBoolean("Allowed",true);return t;}
}
