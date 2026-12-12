package com.example.examplemod.client.screen;
import com.example.examplemod.client.*;
import com.example.examplemod.economy.BankBook;
import com.example.examplemod.network.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.*;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import static com.example.examplemod.client.screen.WorldMapChrome.*;

public final class BankScreen extends CommunityPage {
    private CompoundTag state=new CompoundTag();private UUID pending,selected,source,peer,resolvePeer;private long sent,updated;private BankBook.Action action;
    private boolean choosingSource;
    private int tab,form;private String result="loading",peerName="";private EditBox name,amount,note;private final String[] drafts={"","",""};private Runnable confirmation;private Component confirmTitle;private boolean requesting,moveOut;private long confirmRevision;
    private BankScreen(Screen parent,UUID peer){super(parent,"center");resolvePeer=peer;tab=peer==null?0:1;}
    public static Component tr(String key,Object...args){return Component.translatable("gui.createcityexpansioncore.bank."+key,args);}
    public static void open(Screen parent,UUID peer){SocialHubScreen.show(parent,new BankScreen(parent,peer),SocialHubScreen.Section.FINANCES);}
    @Override protected void init(){super.init();if(name!=null){drafts[0]=name.getValue();drafts[1]=amount.getValue();drafts[2]=note.getValue();}name=field(0,96,drafts[0]);amount=field(1,19,drafts[1]);amount.setFilter(value->value.isEmpty()||value.matches("[0-9]{1,19}"));note=field(2,96,drafts[2]);pending=null;send(BankBook.Action.VIEW,null,null,null,0,0,"",0);}
    private EditBox field(int index,int max,String value){var field=AtlasFormStyle.field(font,28,142+index*47,552,23,Component.empty());field.setMaxLength(max);field.setValue(value);addWidget(field);return field;}
    public static void accept(BankState response){var page=SocialHubScreen.find(BankScreen.class,p->p.pending!=null&&response.data().hasUUID("Request")&&p.pending.equals(response.data().getUUID("Request")));if(page==null)return;var d=response.data();var action=page.action;page.pending=null;page.updated=net.minecraft.Util.getMillis();page.result=d.getString("Result");if(d.contains("Wallet")){page.state=d;if(page.source!=null&&page.account(page.source)==null)page.source=null;if(page.selected!=null&&page.account(page.selected)==null)page.selected=null;if(action==BankBook.Action.CREATE&&page.result.equals("ok"))page.selected=d.getUUID("Request");}if(d.hasUUID("Resolved")){page.peer=d.getUUID("Resolved");page.peerName=d.getString("ResolvedName");page.resolvePeer=null;page.confirmTransfer();}else if(action==BankBook.Action.RESOLVE)page.peer=null;
        if(action!=BankBook.Action.VIEW&&action!=BankBook.Action.RESOLVE){CommunityFx.sound(page.result.equals("ok")||page.result.equals("duplicate")?"success":"error");if(page.result.equals("ok")||page.result.equals("duplicate")){page.form=0;page.amount.setValue("");page.note.setValue("");}}
        if(page.resolvePeer!=null&&action==BankBook.Action.VIEW){page.name.setValue(page.resolvePeer.toString());page.peer=page.resolvePeer;page.peerName=page.resolvePeer.toString();page.resolvePeer=null;}
    }
    private void send(BankBook.Action action,UUID source,UUID destination,UUID peer,long value,long goal,String text,int kind){if(pending!=null)return;pending=UUID.randomUUID();this.action=action;sent=net.minecraft.Util.getMillis();long revision=confirmation==null?state.getLong("Revision"):confirmRevision;PacketDistributor.sendToServer(new BankRequest(pending,revision,action,source,destination,peer,value,goal,text,kind,false));}
    @Override public void tick(){if(!SocialHubScreen.unobstructed(this))return;long now=net.minecraft.Util.getMillis();if(pending!=null&&now-sent>8000){pending=null;result="timeout";updated=now;}if(pending==null&&confirmation==null&&!choosingSource&&form==0&&now-updated>4000)send(BankBook.Action.VIEW,null,null,null,0,0,"",0);}
    private long value(){try{return Long.parseLong(amount.getValue());}catch(NumberFormatException e){return -1;}}
    private void select(int next){tab=next;form=0;confirmation=null;transition();focus(null);}
    private void focus(EditBox input){for(var f:List.of(name,amount,note))f.setFocused(f==input);setFocused(input);}
    private CompoundTag account(UUID id){for(Tag raw:state.getList("Accounts",10)){var t=(CompoundTag)raw;if(t.getUUID("Id").equals(id))return t;}return null;}
    private Component accountName(UUID id){var a=id==null?null:account(id);return a==null?tr("primary"):Component.literal(a.getString("Name"));}
    private long balance(UUID id) {
        return id == null ? state.getLong("Wallet") : account(id).getLong("Balance");
    }

    private void drawHeader(GuiGraphics g) {
        boolean paying = form == 0 && (tab == 1 || tab == 2);
        UUID id = paying ? source : null;
        rounded(g,12,12,596,60,6,RAISED);
        BankIcons.draw(g,id == null ? BankIcons.Icon.CARD : BankIcons.Icon.SAVINGS,25,24);
        text(g,tr(paying ? "debit" : "title"),51,22,300,ACCENT);
        text(g,accountName(id),51,42,300,TEXT);
        text(g,Component.literal(state.contains("Wallet") ? BankClient.money(balance(id))+" CR" : "— CR"),
                355,32,paying ? 122 : 236,TEXT);
        if (paying) {
            var change = new SocialHubLayout.Rect(483,28,113,27);
            button(g,change,tr("choose"),SocialHubIcons.Icon.EXPAND,()->{
                focus(null);
                clearHits();
                choosingSource = true;
            },pending==null && confirmation==null && state.contains("Wallet"),false);
            hint(new SocialHubLayout.Rect(24,18,452,46),tr("source_details",accountName(id),BankClient.money(balance(id))));
        }
    }

    private void drawSourcePicker(GuiGraphics g) {
        clearHits();
        var accounts = state.getList("Accounts",10);
        var picker = new BankSourceLayout(layout.height(),accounts.size());
        g.fill(0,0,CommunityV2Layout.WIDTH,layout.height(),0xC0090F11);
        var box = picker.panel();
        panel(g,box.x(),box.y(),box.width(),box.height());
        text(g,tr("debit"),box.x()+14,box.y()+13,box.width()-28,ACCENT);
        for (int i=0;i<=accounts.size();i++) {
            UUID id = i == 0 ? null : accounts.getCompound(i-1).getUUID("Id");
            var r = picker.option(i);
            boolean current = Objects.equals(id,source);
            var icon = current ? SocialHubIcons.Icon.CHECK : id == null ? SocialHubIcons.Icon.BANK : SocialHubIcons.Icon.SAVINGS;
            Component label = tr("source_details",accountName(id),BankClient.money(balance(id)));
            button(g,r,label,icon,()->{
                source = id;
                choosingSource = false;
                clearHits();
            },true,current);
            hint(r,label);
        }
        button(g,picker.cancel(),tr("cancel"),()->{choosingSource=false;clearHits();},true,false);
    }

    private void confirm(Component title,Runnable task){confirmRevision=state.getLong("Revision");confirmTitle=title;confirmation=task;focus(null);}
    private void confirmTransfer(){long value=value();if(value<=0){result="invalid";return;}UUID recipient=peer;String memo=note.getValue();boolean invoice=requesting;UUID debit=source;confirm(tr(invoice?"confirm_request":"confirm_transfer",peerName,BankClient.money(value),accountName(debit)),()->send(invoice?BankBook.Action.REQUEST:BankBook.Action.TRANSFER,debit,null,recipient,value,0,memo.isBlank()&&invoice?tr("payment_note").getString():memo,0));}
    private void resolve(){if(value()<=0){result="invalid";return;}UUID id=null;try{id=UUID.fromString(name.getValue());}catch(IllegalArgumentException ignored){}send(BankBook.Action.RESOLVE,null,null,id,0,0,name.getValue().strip(),0);}
    @Override protected void draw(GuiGraphics g,float partial){
        for(var f:List.of(name,amount,note))f.setVisible(false);
        drawHeader(g);
        String[] tabs = {"accounts","transfer","requests","history"};
        for (int i=0;i<tabs.length;i++) {
            int index=i;
            button(g,layout.tab(i,tabs.length),tr(tabs[i]),()->select(index),confirmation==null&&pending==null,tab==i);
        }
        clip(g);int y=0;
        if(form!=0||tab==1){drawForm(g,partial);}
        else if(tab==0){
            var r=row(y,70);card(g,r,ACCENT);BankIcons.draw(g,BankIcons.Icon.CARD,r.x()+12,r.y()+12);text(g,tr("primary"),r.x()+39,r.y()+11,330,TEXT);text(g,tr("primary_hint"),r.x()+12,r.y()+34,560,MUTED);text(g,Component.literal(BankClient.money(state.getLong("Wallet"))+" CR"),r.right()-195,r.y()+12,180,ACCENT);y+=80;
            for(Tag raw:state.getList("Accounts",10)){var t=(CompoundTag)raw;UUID id=t.getUUID("Id");r=row(y,selected!=null&&selected.equals(id)?113:68);card(g,r,id.equals(selected)?ACCENT:0xff83c8bb);BankIcons.draw(g,BankIcons.Icon.SAVINGS,r.x()+12,r.y()+10);text(g,Component.literal(t.getString("Name")),r.x()+39,r.y()+10,320,TEXT);text(g,Component.literal(BankClient.money(t.getLong("Balance"))+" CR"),r.right()-195,r.y()+11,180,ACCENT);
                boolean expanded = id.equals(selected);
                text(g,tr(t.getString("Kind").equals("TARGET")?"target":"savings"),r.x()+39,r.y()+41,142,MUTED);
                if (t.getLong("Goal")>0) {
                    int bar=r.x()+190, end=r.right()-164;
                    double ratio=Math.min(1,t.getLong("Balance")/(double)t.getLong("Goal"));
                    g.fill(bar,r.y()+44,end,r.y()+48,EDGE);
                    g.fill(bar,r.y()+44,bar+(int)((end-bar)*ratio),r.y()+48,0xff83c8bb);
                    hint(r,tr("goal",BankClient.money(t.getLong("Balance")),BankClient.money(t.getLong("Goal"))));
                }
                button(g,new SocialHubLayout.Rect(r.right()-151,r.y()+33,139,25),tr(expanded?"collapse":"manage"),
                        expanded?SocialHubIcons.Icon.COLLAPSE:SocialHubIcons.Icon.EXPAND,
                        ()->selected=expanded?null:id,pending==null,expanded);
                if(id.equals(selected)){final var a=t;button(g,new SocialHubLayout.Rect(r.x()+12,r.y()+75,130,25),tr("deposit"),()->{moveOut=false;form=3;amount.setValue("");transition();},pending==null,false);button(g,new SocialHubLayout.Rect(r.x()+153,r.y()+75,130,25),tr("withdraw"),()->{moveOut=true;form=3;amount.setValue("");transition();},pending==null,false);button(g,new SocialHubLayout.Rect(r.x()+294,r.y()+75,130,25),tr("edit"),()->{form=2;name.setValue(a.getString("Name"));amount.setValue(Long.toString(a.getLong("Goal")));transition();},pending==null,false);button(g,new SocialHubLayout.Rect(r.right()-130,r.y()+75,118,25),tr("close"),()->confirm(tr("confirm_close",a.getString("Name")),()->send(BankBook.Action.CLOSE,id,null,null,0,0,"",0)),pending==null&&a.getLong("Balance")==0,false);}
                y+=r.height()+10;
            }
            r=row(y,32);button(g,r,tr("create"),()->{form=1;name.setValue("");amount.setValue("");transition();},pending==null&&state.getList("Accounts",10).size()<8,true);y+=43;
        }else if(tab==2){
            for(Tag raw:state.getList("Requests",10)){var t=(CompoundTag)raw;boolean open=t.getString("State").equals("OPEN");var r=row(y,open?106:71);card(g,r,open?ACCENT:EDGE);text(g,Component.literal(t.getString("Name")),r.x()+12,r.y()+10,350,TEXT);text(g,Component.literal(BankClient.money(t.getLong("Amount"))+" CR"),r.right()-185,r.y()+10,173,ACCENT);text(g,Component.literal(t.getString("Note")),r.x()+12,r.y()+30,560,MUTED);text(g,tr("state."+t.getString("State").toLowerCase(Locale.ROOT)),r.x()+12,r.y()+49,400,MUTED);
                if(open){if(t.getBoolean("Incoming")){UUID debit=source;button(g,new SocialHubLayout.Rect(r.x()+12,r.y()+73,180,25),tr("decline"),()->confirm(tr("confirm_decline"),()->send(BankBook.Action.DECLINE,null,t.getUUID("Id"),null,0,0,"",0)),pending==null,false);button(g,new SocialHubLayout.Rect(r.right()-300,r.y()+73,288,25),tr("pay_from",accountName(debit)),()->confirm(tr("confirm_transfer",t.getString("Name"),BankClient.money(t.getLong("Amount")),accountName(debit)),()->send(BankBook.Action.PAY_REQUEST,debit,t.getUUID("Id"),null,0,0,"",0)),pending==null,true);}else button(g,new SocialHubLayout.Rect(r.x()+12,r.y()+73,220,25),tr("cancel_request"),()->confirm(tr("confirm_cancel"),()->send(BankBook.Action.CANCEL,null,t.getUUID("Id"),null,0,0,"",0)),pending==null,false);}y+=r.height()+10;
            }
            if(y==0){var r=row(0,60);text(g,tr("no_requests"),r.x()+12,r.y()+20,560,MUTED);}
        }else{
            for(Tag raw:state.getList("History",10)){var t=(CompoundTag)raw;var r=row(y,76);long delta=t.getLong("Amount");card(g,r,delta>0?0xff83c8bb:delta<0?ACCENT:EDGE);BankIcons.draw(g,BankIcons.Icon.RECEIPT,r.x()+12,r.y()+11);text(g,tr("entry."+t.getString("Kind")),r.x()+38,r.y()+10,330,TEXT);text(g,Component.literal(delta==0?"":(delta>0?"+":"")+BankClient.money(delta)+" CR"),r.right()-190,r.y()+10,178,delta>0?0xff83c8bb:ACCENT);text(g,Component.literal(t.getString("Name")+(t.getString("Name").isBlank()?"":" · ")+t.getString("Note")),r.x()+12,r.y()+33,560,MUTED);String date=java.time.format.DateTimeFormatter.ofPattern("dd.MM.yy HH:mm").withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(t.getLong("Time")));text(g,Component.literal(date+" · #"+t.getUUID("Id").toString().substring(0,8)),r.x()+12,r.y()+55,560,MUTED);hint(r,Component.literal(t.getString("Note")+" · "+t.getUUID("Id")));y+=84;}
            if(y==0){var r=row(0,70);text(g,tr("no_history"),r.x()+12,r.y()+22,560,MUTED);}
        }unclip(g);
        button(g,layout.footer(0,3),tr(form==0?"back":"cancel"),()->{if(form!=0){form=0;transition();focus(null);}else onClose();},confirmation==null,false);
        var status = layout.footer(1,3);
        Component message = tr("result."+result);
        text(g,message,status.x()+4,status.y()+7,status.width()-8,MUTED);
        hint(status,message);
        button(g,layout.footer(2,3),tr("refresh"),()->send(BankBook.Action.VIEW,null,null,null,0,0,"",0),
                pending==null&&confirmation==null,false);
        if (choosingSource) drawSourcePicker(g);
        if(confirmation!=null){clearHits();g.fill(0,0,620,layout.height(),0xc0090f11);int top=layout.height()/2-72;panel(g,70,top,480,144);g.drawWordWrap(font,confirmTitle,86,top+15,448,TEXT);if(peer!=null&&tab==1){var info=minecraft.getConnection().getPlayerInfo(peer);PlayerFaceRenderer.draw(g,info==null?DefaultPlayerSkin.get(peer):info.getSkin(),86,top+62,24);text(g,Component.literal(peer.toString()),120,top+70,410,MUTED);}button(g,new SocialHubLayout.Rect(86,top+105,212,25),tr("cancel"),()->confirmation=null,true,false);button(g,new SocialHubLayout.Rect(312,top+105,222,25),tr("confirm"),()->{var run=confirmation;run.run();confirmation=null;},pending==null,true);}
    }
    private void drawForm(GuiGraphics g,float partial){var b=body();int top=b.y()+8-scroll;content=form==1||form==2?165:form==3?150:240;
        if(form==1||form==2){labelField(g,name,tr("account_name"),top,partial);labelField(g,amount,tr("goal_optional"),top+51,partial);button(g,new SocialHubLayout.Rect(28,top+112,550,28),tr("save"),()->{long goal=amount.getValue().isBlank()?0:value();if(goal<0||!BankBook.text(name.getValue(),32)){result="invalid";return;}String title=name.getValue();UUID id=selected;int kind=goal>0?1:0;confirm(tr("confirm_account",title),()->send(form==1?BankBook.Action.CREATE:BankBook.Action.EDIT,id,null,null,0,goal,title,kind));},pending==null,true);}
        else if(form==3){text(g,tr("move",accountName(moveOut?selected:null),accountName(moveOut?null:selected)),28,top,550,TEXT);labelField(g,amount,tr("amount"),top+35,partial);button(g,new SocialHubLayout.Rect(28,top+100,550,28),tr("continue"),()->{long value=value();if(value<=0){result="invalid";return;}UUID from=moveOut?selected:null,to=moveOut?null:selected;confirm(tr("confirm_move",BankClient.money(value),accountName(from),accountName(to)),()->send(BankBook.Action.TRANSFER,from,to,null,value,0,"",0));},pending==null,true);}
        else {labelField(g,name,tr("recipient"),top,partial);labelField(g,amount,tr("amount"),top+51,partial);labelField(g,note,tr("note"),top+102,partial);button(g,new SocialHubLayout.Rect(28,top+160,264,27),tr("send_money"),()->{requesting=false;resolve();},pending==null,true);button(g,new SocialHubLayout.Rect(304,top+160,274,27),tr("request_money"),()->{requesting=true;resolve();},pending==null,false);text(g,tr("transfer_hint"),28,top+204,550,MUTED);}
    }
    private void labelField(GuiGraphics g,EditBox field,Component label,int y,float partial){text(g,label,28,y,550,MUTED);field.setX(28);field.setY(y+16);field.setVisible(true);field.setEditable(pending==null&&confirmation==null&&!choosingSource);field.render(g,(int)mx,(int)my,partial);}
    @Override public boolean mouseClicked(double x,double y,int button){if(choosingSource||confirmation!=null){super.mouseClicked(x,y,button);return true;}if(body().contains(layout.localX(x),layout.localY(y)))for(var f:List.of(name,amount,note))if(f.isVisible()&&f.mouseClicked(layout.localX(x),layout.localY(y),button)){focus(f);return true;}focus(null);return super.mouseClicked(x,y,button);}
    @Override public boolean keyPressed(int key,int scan,int mods){if(choosingSource){if(key==256){choosingSource=false;clearHits();}return true;}if(confirmation!=null){if(key==256)confirmation=null;return true;}for(var f:List.of(name,amount,note))if(f.isVisible()&&f.isFocused()&&key!=256&&f.keyPressed(key,scan,mods))return true;return super.keyPressed(key,scan,mods);}
    @Override public boolean charTyped(char c,int mods){if(choosingSource||confirmation!=null)return false;for(var f:List.of(name,amount,note))if(f.isVisible()&&f.isFocused()&&f.charTyped(c,mods))return true;return false;}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){return choosingSource||confirmation!=null||super.mouseScrolled(x,y,dx,dy);}
}
