package com.example.examplemod.client.screen;

import java.util.UUID;
import com.example.examplemod.projectboard.*;
import com.example.examplemod.projectboard.BoardNetwork.Action;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.example.examplemod.client.screen.WorldMapChrome.*;

public final class BoardScreen extends AbstractContainerScreen<BoardMenu> {
    private CompoundTag shown;
    private boolean team, roster, saving;
    private String draftTitle, draftDescription, search="";
    private EditBox nameField, searchField;
    private MultiLineEditBox details;
    private String status="";
    private enum TradePage { NONE, ORDERS, CREATE, PURSE }
    private TradePage tradePage=TradePage.NONE;
    private String units="64", unitPrice="1", funding="100";
    private int orderPage, sampleSlot=-1;
    private net.minecraft.resources.ResourceLocation sampleItem;
    private CommunityButton deliverButton;
    private int guideStep=-1;
    private enum StagePage { BOARD, NEW, FINISH, HISTORY, TOOLS }
    private StagePage stagePage=StagePage.BOARD;
    private int historyPage, boardPage;
    private String stageName="",stageDetails="";
    private void stagePage(StagePage page){
        stagePage=page;
        deliverButton=null;
        rebuildWidgets();
    }
    private CompoundTag stage(){return shown.getCompound("Trade").getCompound("Stage");}
    private net.minecraft.nbt.ListTag history(){return shown.getCompound("Trade").getList("History",10);}
    private String stageTitle(CompoundTag row){
        return row.getBoolean("Legacy")?tr("stage.legacy").getString():row.getString("Name");
    }
    private String date(CompoundTag row,String key){
        String value=row.getString(key);
        return value.isEmpty()?"—":java.time.LocalDate.parse(value).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));
    }
    private java.util.List<CompoundTag> currentOrders(){
        return orders().stream().map(t->(CompoundTag)t).filter(t->t.getInt("StageIndex")==history().size()).toList();
    }
    private void openTools(TradePage page){
        stagePage=StagePage.TOOLS;
        team=false;
        showTrade(page);
    }
    private void stageWidgets(boolean owner){
        deliverButton=null;
        if(stagePage==StagePage.BOARD){
            button(4,105,66,"stage.history",()->{historyPage=0;stagePage(StagePage.HISTORY);});
            button(72,105,64,"projects",()->openTools(TradePage.NONE));
            button(138,105,73,"orders",()->openTools(TradePage.ORDERS));
            if(owner)button(213,105,82,"purse",()->openTools(TradePage.PURSE));
            if(owner && stage().isEmpty())button(10,78,111,"stage.create",()->stagePage(StagePage.NEW));
            if(owner && !stage().isEmpty())button(10,78,111,"stage.finish",()->stagePage(StagePage.FINISH));
            var rows=currentOrders();
            boardPage=Math.clamp(boardPage,0,Math.max(0,rows.size()-1));
            if(!rows.isEmpty()){
                var row=rows.get(boardPage);
                for(int i=0;i<orders().size();i++)if(orders().getCompound(i).getUUID("Id").equals(row.getUUID("Id")))orderPage=i;
                deliverButton=button(144,70,102,"deliver",()->trade(BoardTrade.Action.DELIVER));
                button(247,70,21,"previous",()->{boardPage--;rebuildWidgets();}).active=boardPage>0;
                button(270,70,21,"next",()->{boardPage++;rebuildWidgets();}).active=boardPage+1<rows.size();
                updateQuote();
            }
            if(owner && !stage().isEmpty())button(144,rows.isEmpty()?56:87,108,"new_order",()->openTools(TradePage.CREATE));
            return;
        }
        button(6,104,75,"stage.back",()->stagePage(StagePage.BOARD));
        if(stagePage==StagePage.NEW){
            var field=new EditBox(font,leftPos+14,topPos+34,270,16,tr("title"));
            field.setMaxLength(48);field.setValue(stageName);field.setResponder(v->stageName=v);addRenderableWidget(field);
            var body=new MultiLineEditBox(font,leftPos+14,topPos+64,270,33,tr("description"),tr("description"));
            body.setCharacterLimit(600);body.setValue(stageDetails);body.setValueListener(v->stageDetails=v);addRenderableWidget(body);
            button(175,104,117,"stage.create",()->{if(!stageName.isBlank())send(Action.START_STAGE,stageName,stageDetails,shown.getInt("Revision"),null);});
        }else if(stagePage==StagePage.FINISH){
            button(175,104,117,"stage.finish",()->send(Action.FINISH_STAGE,"","",shown.getInt("Revision"),null));
        }else if(stagePage==StagePage.HISTORY){
            button(228,104,30,"previous",()->{historyPage--;rebuildWidgets();}).active=historyPage>0;
            button(261,104,30,"next",()->{historyPage++;rebuildWidgets();}).active=(historyPage+1)*4<history().size();
        }
    }
    private void drawStage(GuiGraphics g){
        if(stagePage==StagePage.BOARD){
            var row=stage();
            g.drawString(font,tr("stage.now"),10,21,0xffd5e4d7,false);
            g.drawString(font,font.plainSubstrByWidth(row.isEmpty()?tr("stage.none").getString():stageTitle(row),119),10,34,0xffffedc5,false);
            var lines=font.split(Component.literal(row.getString("Details")),117);
            for(int i=0;i<Math.min(lines.size(),3);i++)g.drawString(font,lines.get(i),10,46+9*i,0xffd1e4dc,false);
            if(!row.isEmpty())g.drawString(font,date(row,"Start"),10,96,0xffc3d9d4,false);
            g.drawString(font,tr("stage.orders"),144,20,0xff483724,false);
            g.drawString(font,Component.translatable("board.ccec.balance",balance()),144,32,0xff594730,false);
            var rows=currentOrders();
            if(rows.isEmpty())g.drawString(font,tr("no_orders"),144,43,0xff493723,false);
            else{
                var r=rows.get(boardPage);var item=new ItemStack(orderItem(r));
                g.renderItem(item,144,45);
                g.drawString(font,font.plainSubstrByWidth(item.getHoverName().getString(),123),163,44,0xff372a1f,false);
                g.drawString(font,Component.translatable("board.ccec.progress",r.getInt("Delivered"),r.getInt("Quantity"),r.getLong("Price")),144,60,0xff493723,false);
                g.fill(144,56,291,58,0xffb29e75);
                g.fill(144,56,144+(int)(147L*r.getInt("Delivered")/Math.max(1,r.getInt("Quantity"))),58,0xff59857c);
            }
        }else if(stagePage==StagePage.NEW){
            g.drawString(font,tr("stage.now"),14,21,TEXT,false);g.drawString(font,tr("description"),14,54,TEXT,false);
        }else if(stagePage==StagePage.FINISH){
            g.drawString(font,tr("stage.finish"),14,23,ACCENT,false);
            g.drawString(font,font.plainSubstrByWidth(stageTitle(stage()),270),14,38,TEXT,false);
            int y=54;
            for(var line:font.split(tr("stage.confirm"),268)){g.drawString(font,line,14,y,TEXT,false);y+=10;}
        }else{
            g.drawString(font,tr("stage.history"),12,21,ACCENT,false);
            if(history().isEmpty())g.drawString(font,tr("stage.empty_history"),12,40,TEXT,false);
            for(int i=0;i<4;i++){
                int index=history().size()-1-historyPage*4-i;if(index<0)break;
                var row=history().getCompound(index);
                g.drawString(font,font.plainSubstrByWidth(stageTitle(row),152),12,39+i*16,TEXT,false);
                g.drawString(font,date(row,"Start")+" – "+date(row,"End"),166,39+i*16,MUTED,false);
            }
        }
    }

    BoardScreen(BoardMenu menu, Inventory inv, Component title){
        super(menu,inv,title);
        imageWidth=BoardMenu.WIDTH;
        imageHeight=BoardMenu.HEIGHT;
        draftTitle=menu.state.getString("Title");
        draftDescription=menu.state.getString("Description");
        if(menu.state.getBoolean("FirstVisit"))guideStep=0;
    }
    private static Component tr(String key){return Component.translatable("board.ccec."+key);}
    private void send(Action action,String text,String description,int page,UUID target){
        PacketDistributor.sendToServer(new BoardNetwork.Request(menu.containerId,action,text,description,page,target));
    }
    private void search(int page){send(roster?Action.ROSTER:Action.SEARCH,search,"",page,null);}
    private CommunityButton button(int x,int y,int w,String key,Runnable action){
        return addRenderableWidget(new CommunityButton(leftPos+x,topPos+y,w,18,tr(key),b->action.run()));
    }
    @Override protected void init(){
        super.init();
        shown=menu.state;
        boolean owner=shown.getBoolean("Owner");
        if(guideStep>=0){
            nameField=null;details=null;searchField=null;deliverButton=null;
            button(8,101,83,"guide.skip",()->guide(-1));
            if(guideStep>0)button(104,101,77,"guide.back",()->guide(guideStep-1));
            button(184,101,108,guideStep==3?"guide.finish":"guide.next",()->{
                if(guideStep<3)guide(guideStep+1);
                else{stagePage=StagePage.BOARD;guide(-1); }
            });
            return;
        }
        if(stagePage!=StagePage.TOOLS){stageWidgets(owner);return;}
        button(226,0,70,"stage.back",()->stagePage(StagePage.BOARD));
        button(4,107,66,"guide.help",()->guide(0));
        button(4,23,66,"projects",()->{team=false;showTrade(TradePage.NONE);});
        button(4,44,66,"friends",()->{team=true;showTrade(TradePage.NONE);if(owner)search(0);});
        button(4,65,66,"orders",()->showTrade(TradePage.ORDERS));
        if(owner)button(4,86,66,"purse",()->showTrade(TradePage.PURSE));
        nameField=null;details=null;searchField=null;
        deliverButton=null;
        if(tradePage!=TradePage.NONE){tradeWidgets(owner);return;}
        if(!team && owner){
            nameField=new EditBox(font,leftPos+78,topPos+31,139,17,tr("title"));
            nameField.setMaxLength(48);nameField.setValue(draftTitle);
            nameField.setResponder(v->{draftTitle=v;status="";});
            addRenderableWidget(nameField);
            details=new MultiLineEditBox(font,leftPos+78,topPos+62,139,37,tr("description"),tr("description"));
            details.setCharacterLimit(600);details.setValue(draftDescription);
            details.setValueListener(v->{draftDescription=v;status="";});addRenderableWidget(details);
            button(78,102,83,"save",()->{
                if(draftTitle.isBlank()){status="need_title";return;}
                saving=true;send(Action.SAVE,draftTitle,draftDescription,0,null);
            });
        }else if(team && owner){
            searchField=new EditBox(font,leftPos+78,topPos+21,105,17,tr("search"));
            searchField.setHint(tr("name_hint"));searchField.setMaxLength(48);searchField.setValue(search);
            searchField.setResponder(v->search=v);addRenderableWidget(searchField);
            button(186,20,52,"search",()->search(0));
            button(240,20,56,roster?"all":"roster",()->{roster=!roster;search(0);});
            var rows=shown.getList("Rows",10);
            for(int i=0;i<rows.size();i++){
                var row=rows.getCompound(i);String role=row.getString("Role");
                button(214,41+i*20,82,role,()->send(Action.INVITE,"","",0,row.getUUID("Id"))).active=role.equals("invite");
            }
            int page=shown.getInt("Page");
            button(78,102,38,"previous",()->search(page-1)).active=page>0;
            button(119,102,38,"next",()->search(page+1)).active=shown.getBoolean("More");
        }else if(shown.getBoolean("Invited")){
            button(78,102,95,"accept",()->send(Action.ACCEPT,"","",0,null));
            button(177,102,95,"decline",()->send(Action.DECLINE,"","",0,null));
        }
    }
    @Override protected void containerTick(){
        if(shown!=menu.state){
            var newStage=menu.state.getCompound("Trade").getCompound("Stage");
            if(stagePage==StagePage.NEW && !newStage.isEmpty() || stagePage==StagePage.FINISH && newStage.isEmpty()){
                stagePage=StagePage.BOARD;stageName="";stageDetails="";boardPage=0;
            }
            var updated=menu.state.getCompound("Trade").getList("Orders",10);
            if(tradePage==TradePage.CREATE && updated.size()>orders().size()){
                tradePage=TradePage.ORDERS;
                orderPage=updated.size()-1;
            }
            if(saving && menu.state.getString("Title").equals(draftTitle.strip())){
                saving=false;status="saved";
            }
            rebuildWidgets();
        }
        updateQuote();
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mouseX,int mouseY){
        int x=leftPos,y=topPos;
        panel(g,x,y,imageWidth,imageHeight);
        rounded(g,x+74,y+16,222,107,4,INSET);
        if(guideStep<0 && stagePage!=StagePage.TOOLS){
            var wood=net.minecraft.resources.ResourceLocation.withDefaultNamespace("textures/block/dark_oak_planks.png");
            for(int dy=0;dy<126;dy+=16)for(int dx=0;dx<300;dx+=16)
                g.blit(wood,x+dx,y+dy,0,0,Math.min(16,300-dx),Math.min(16,126-dy),16,16);
            g.fill(x+3,y+1,x+297,y+15,0xff283532);
            g.fill(x+3,y+14,x+297,y+15,0xffbe9856);
            if(stagePage==StagePage.BOARD){
                g.fill(x+5,y+18,x+135,y+104,0xff284f59);
                for(int dx=6;dx<135;dx+=9)g.vLine(x+dx,y+19,y+103,0xff315961);
                for(int dy=19;dy<104;dy+=9)g.hLine(x+6,x+134,y+dy,0xff315961);
                g.fill(x+139,y+18,x+295,y+104,0xffe6d4ad);
                for(int clip:new int[]{58,203})g.fill(x+clip,y+16,x+clip+20,y+20,0xffb99857);
            }else g.fill(x+4,y+17,x+296,y+123,INSET);
        }
        for(var slot:menu.slots) {
            g.fill(x+slot.x-1,y+slot.y-1,x+slot.x+17,y+slot.y+17,EDGE);
            g.fill(x+slot.x,y+slot.y,x+slot.x+16,y+slot.y+16,INSET);
        }
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my){
        if(guideStep<0 && stagePage!=StagePage.TOOLS){
            String name=shown.getString("Title");
            g.drawCenteredString(font,font.plainSubstrByWidth(name.isBlank()?title.getString():name,285),150,4,0xffffe2a4);
            drawStage(g);
            g.drawString(font,playerInventoryTitle,BoardMenu.INVENTORY_X,126,MUTED,false);
            return;
        }
        g.drawString(font,tr("board"),5,6,ACCENT,false);
        g.drawString(font,playerInventoryTitle,BoardMenu.INVENTORY_X,126,MUTED,false);
        if(guideStep>=0){drawGuide(g);return;}
        boolean owner=shown.getBoolean("Owner");
        if(tradePage!=TradePage.NONE){drawTrade(g);return;}
        if(!team && owner){
            g.drawString(font,tr("title"),78,21,MUTED,false);
            g.drawString(font,tr("description"),78,52,MUTED,false);
            g.pose().pushPose();g.pose().translate(221,30,0);g.pose().scale(4,4,1);
            g.renderItem(new ItemStack(ProjectBoards.BLOCK.get()),0,0);g.pose().popPose();
            g.drawCenteredString(font,font.plainSubstrByWidth(draftTitle,74),256,94,ACCENT);
            if(!status.isEmpty())g.drawString(font,tr(status),164,107,MUTED,false);
        }else if(team && owner){
            var rows=shown.getList("Rows",10);
            for(int i=0;i<rows.size();i++)g.drawString(font,font.plainSubstrByWidth(rows.getCompound(i).getString("Name"),130),78,46+i*20,TEXT,false);
            if(rows.isEmpty())g.drawString(font,tr("empty"),78,52,MUTED,false);
        }else{
            var name=shown.getString("Title");
            g.drawString(font,font.plainSubstrByWidth(name.isBlank()?title.getString():name,210),78,21,ACCENT,false);
            if(team){
                g.drawString(font,tr("owner").copy().append(": "+shown.getString("OwnerName")),78,40,TEXT,false);
                if(shown.getBoolean("Member"))g.drawString(font,tr("member"),78,56,MUTED,false);
            }else{
                var lines=font.split(Component.literal(shown.getString("Description")),210);
                int maxLines=shown.getBoolean("Invited")?7:9;
                descriptionScroll=Math.min(descriptionScroll,Math.max(0,lines.size()-maxLines));
                for(int i=0;i<Math.min(lines.size(),maxLines);i++)g.drawString(font,lines.get(descriptionScroll+i),78,35+i*9,TEXT,false);
            }
        }
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key!=256 && (getFocused() instanceof EditBox || getFocused() instanceof MultiLineEditBox)){
            if(key==257 && searchField!=null && searchField.isFocused()){search(0);return true;}
            return getFocused().keyPressed(key,scan,mods) || minecraft.options.keyInventory.matches(key,scan);
        }
        return super.keyPressed(key,scan,mods);
    }
    private void guide(int step){guideStep=step;rebuildWidgets();}
    private void drawGuide(GuiGraphics g){
        var icon=switch(guideStep){
            case 0->ProjectBoards.BLOCK.get().asItem();
            case 1->net.minecraft.world.item.Items.EMERALD;
            case 2->net.minecraft.world.item.Items.GLASS;
            default->net.minecraft.world.item.Items.CHEST;
        };
        rounded(g,8,27,48,48,4,RAISED);
        g.pose().pushPose();g.pose().translate(16,35,0);g.pose().scale(2,2,1);
        g.renderItem(new ItemStack(icon),0,0);g.pose().popPose();
        for(int i=0;i<4;i++)g.fill(9+i*12,83,18+i*12,86,i<=guideStep?ACCENT:EDGE);
        g.drawString(font,(guideStep+1)+" / 4",263,6,MUTED,false);
        g.drawString(font,tr("guide.title"+guideStep),80,24,ACCENT,false);
        int y=43;
        for(var line:font.split(tr("guide.text"+guideStep),207)){
            g.drawString(font,line,80,y,TEXT,false);y+=10;
        }
    }
    private void showTrade(TradePage page){
        tradePage=page;
        rebuildWidgets();
    }
    private net.minecraft.nbt.ListTag orders(){return shown.getCompound("Trade").getList("Orders",10);}
    private long balance(){return shown.getCompound("Trade").getLong("Balance");}
    private CompoundTag order(){
        var rows=orders();
        if(rows.isEmpty())return new CompoundTag();
        orderPage=Math.clamp(orderPage,0,rows.size()-1);
        return rows.getCompound(orderPage);
    }
    private static long number(String value){
        try{return Long.parseLong(value);}catch(NumberFormatException ignored){return 0;}
    }
    private void numeric(int x,int y,int w,String key,String value,java.util.function.Consumer<String> change){
        var field=new EditBox(font,leftPos+x,topPos+y,w,16,tr(key));
        field.setMaxLength(19);
        field.setFilter(s->s.chars().allMatch(c->c>='0'&&c<='9'));
        field.setValue(value);field.setResponder(change);
        addRenderableWidget(field);
    }
    private void trade(BoardTrade.Action action){
        var row=order();
        int amount=number(units)>Integer.MAX_VALUE?0:(int)number(units);
        if(action==BoardTrade.Action.DELIVER)amount=quotedCount(row);
        long price=number(tradePage==TradePage.PURSE?funding:unitPrice);
        PacketDistributor.sendToServer(new BoardTrade.Request(menu.containerId,shown.getInt("Revision"),action,
                row.hasUUID("Id")?row.getUUID("Id"):null,amount,price,sampleSlot,sampleItem));
    }
    private void tradeWidgets(boolean owner){
        if(tradePage==TradePage.PURSE){
            numeric(79,57,147,"amount",funding,v->funding=v);
            button(79,85,96,"fund",()->trade(BoardTrade.Action.FUND));
            button(179,85,109,"refund",()->trade(BoardTrade.Action.REFUND));
            return;
        }
        if(tradePage==TradePage.CREATE){
            numeric(79,68,85,"quantity",units,v->units=v);
            numeric(176,68,110,"unit_price",unitPrice,v->unitPrice=v);
            button(79,96,109,"publish",()->trade(BoardTrade.Action.CREATE));
            button(192,96,95,"back_orders",()->showTrade(TradePage.ORDERS));
            return;
        }
        var rows=orders();
        if(owner && !stage().isEmpty())button(197,19,96,"new_order",()->showTrade(TradePage.CREATE));
        if(rows.isEmpty())return;
        var row=order();
        button(78,19,25,"previous",()->{orderPage--;rebuildWidgets();}).active=orderPage>0;
        button(105,19,25,"next",()->{orderPage++;rebuildWidgets();}).active=orderPage+1<rows.size();
        numeric(79,99,47,"quantity",units,v->units=v);
        deliverButton=button(128,98,93,"deliver",()->trade(BoardTrade.Action.DELIVER));
        if(owner || shown.getBoolean("Member"))button(223,98,69,"take",()->trade(BoardTrade.Action.TAKE)).active=row.getInt("Stock")>0;
        if(owner && !row.getBoolean("Closed") && row.getInt("Delivered")<row.getInt("Quantity"))
            button(231,66,61,"close_order",()->trade(BoardTrade.Action.CLOSE));
        updateQuote();
    }
    private static net.minecraft.world.item.Item orderItem(CompoundTag row){
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(row.getString("Item")));
    }
    private int quotedCount(CompoundTag row){
        if(row.getBoolean("Closed"))return 0;
        var item=orderItem(row);
        int available=0;
        for(var stack:minecraft.player.getInventory().items)if(BoardOrders.matches(stack,item))available+=stack.getCount();
        long desired=number(units);
        return BoardOrders.affordable(desired>Integer.MAX_VALUE?0:(int)desired,available,row.getInt("Quantity")-row.getInt("Delivered"),
                Math.min(balance(),shown.getLong("MaxPayment")),row.getLong("Price"));
    }
    private void updateQuote(){
        if(deliverButton==null)return;
        var row=order();
        int count=quotedCount(row);
        deliverButton.active=count>0;
        deliverButton.setMessage(Component.translatable("board.ccec.deliver_count",count,count*row.getLong("Price")));
    }
    private void drawTrade(GuiGraphics g){
        if(tradePage==TradePage.PURSE){
            g.drawString(font,Component.translatable("board.ccec.balance",balance()),79,25,ACCENT,false);
            g.drawString(font,tr("amount"),79,44,MUTED,false);
        }else if(tradePage==TradePage.CREATE){
            g.drawString(font,tr("pick_sample"),79,20,TEXT,false);
            if(sampleItem!=null){
                var stack=new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(sampleItem));
                g.renderItem(stack,79,34);
                g.drawString(font,font.plainSubstrByWidth(stack.getHoverName().getString(),185),100,39,ACCENT,false);
            }
            g.drawString(font,tr("quantity"),79,56,MUTED,false);
            g.drawString(font,tr("unit_price"),176,56,MUTED,false);
        }else if(orders().isEmpty()){
            g.drawString(font,tr("no_orders"),79,52,MUTED,false);
        }else{
            var row=order();var stack=new ItemStack(orderItem(row));
            g.drawString(font,(orderPage+1)+"/"+orders().size(),135,24,MUTED,false);
            g.renderItem(stack,79,39);
            g.drawString(font,font.plainSubstrByWidth(stack.getHoverName().getString(),188),99,43,TEXT,false);
            g.drawString(font,Component.translatable("board.ccec.progress",row.getInt("Delivered"),row.getInt("Quantity"),row.getLong("Price")),79,57,ACCENT,false);
            g.drawString(font,Component.translatable("board.ccec.stock",row.getInt("Stock")),79,71,MUTED,false);
            g.drawString(font,Component.translatable("board.ccec.balance",balance()),79,85,MUTED,false);
        }
    }
    @Override protected void slotClicked(net.minecraft.world.inventory.Slot slot,int index,int button,net.minecraft.world.inventory.ClickType type){
        if(stagePage==StagePage.TOOLS && tradePage==TradePage.CREATE && slot!=null){
            var stack=slot.getItem();
            if(!stack.isEmpty() && BoardOrders.matches(stack,stack.getItem())){
                sampleSlot=slot.getContainerSlot();sampleItem=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
            }else{
                sampleSlot=-1;sampleItem=null;
                minecraft.player.displayClientMessage(tr("plain_sample"),true);
            }
            return;
        }
        super.slotClicked(slot,index,button,type);
    }
    private int descriptionScroll;
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(tradePage==TradePage.NONE && !team && !shown.getBoolean("Owner") && x>=leftPos+74 && x<leftPos+296 && y>=topPos+31 && y<topPos+121){
            int visible=shown.getBoolean("Invited")?7:9;
            int count=font.split(Component.literal(shown.getString("Description")),210).size();
            descriptionScroll=Math.clamp(descriptionScroll-(int)Math.signum(vertical),0,Math.max(0,count-visible));
            return true;
        }
        return super.mouseScrolled(x,y,horizontal,vertical);
    }
    @Override public void render(GuiGraphics g,int x,int y,float partial){super.render(g,x,y,partial);renderTooltip(g,x,y);}
}
