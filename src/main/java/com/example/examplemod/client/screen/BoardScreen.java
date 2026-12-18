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
import static com.example.examplemod.client.screen.ProjectChrome.*;

public final class BoardScreen extends AbstractContainerScreen<BoardMenu> {
    private CompoundTag shown;
    private boolean team, roster, saving;
    private BoardScope selectedScope;
    private String draftTitle, draftDescription, search="";
    private EditBox nameField, searchField;
    private MultiLineEditBox details;
    private String status="";
    private enum TradePage { NONE, ORDERS, CREATE, PURSE, JOBS, POST, REASON, DEPOT, SUPPLY }
    private int jobPage;
    private String jobTitle="", jobPrice="100", jobNote="";
    private UUID reasonId;
    private BoardTrade.Action reasonAction;
    private CommunityButton publishButton;
    private Component expandedJob;
    private TradePage tradePage=TradePage.NONE;
    private String units="64", unitPrice="1", funding="100";
    private int orderPage, sampleSlot=-1;
    private net.minecraft.resources.ResourceLocation sampleItem;
    private CommunityButton deliverButton;
    private int guideStep=-1;
    private enum StagePage { BOARD, NEW, FINISH, HISTORY, TOOLS, COMPLETE, DEVELOPMENT, LARGE }
    private BoardFacility preview=BoardFacility.MAINLINE;
    private int milestones(){return shown.getCompound("Trade").getInt("Milestones");}
    private boolean built(){return facility().large() && milestones()==facility().count();}
    private boolean wide(){return width>=462 && guideStep<0 && !shown.getBoolean("Draft");}
    private boolean mixed;
    private boolean extended(){return height>=292 && guideStep<0 && !shown.getBoolean("Draft");}
    private boolean sidebar(){return wide() && width>=610;}
    private boolean publicSite(){return selectedScope!=BoardScope.PRIVATE;}
    private void exchange(){
        minecraft.player.closeContainer();
        minecraft.setScreen(new BoardExchangeScreen(null));
    }
    private void addressButton(int x,int y,int w){
        var address=shown.getString("Address");
        button(x,y,w,"copy_address",()->{
            minecraft.keyboardHandler.setClipboard(address);
            minecraft.player.displayClientMessage(Component.translatable("board.ccec.copied",address),true);
        }).setTooltip(Tooltip.create(Component.literal(address+"\n").append(tr("address_hint"))));
    }
    private void shortcuts(boolean owner){
        if(sidebar()){
            button(-138,44,119,"purse",()->openTools(TradePage.PURSE));
            boolean publish=owner && !stage().isEmpty();
            button(-138,86,119,publish?"quick_order":"orders",()->openTools(publish?TradePage.CREATE:TradePage.ORDERS));
            button(-138,127,119,publish?"quick_job":"jobs",()->openTools(publish?TradePage.POST:TradePage.JOBS));
            button(-138,178,119,"exchange_link",this::exchange).setTooltip(Tooltip.create(tr("exchange_hint")));
        }
        if(extended()){
            if(sidebar()){
                button(5,220,89,"locate_site",()->openMap(false));
                button(98,220,98,"plan.title",()->openMap(true));
            }else{
                button(5,220,89,"exchange_link",this::exchange).setTooltip(Tooltip.create(tr("exchange_hint")));
                if(owner && !stage().isEmpty())button(98,220,98,"quick_order",()->openTools(TradePage.CREATE));
                else button(98,220,98,"jobs",()->openTools(TradePage.JOBS));
            }
            addressButton(200,220,95);
        }else{
            if(!sidebar() && (wide() || tradePage!=TradePage.JOBS))
                button(wide()?319:238,wide()?143:195,wide()?116:56,"exchange_link",this::exchange);
            if(stagePage==StagePage.TOOLS && (tradePage==TradePage.DEPOT || tradePage==TradePage.CREATE))addressButton(111,0,108);
        }
    }
    private void openMap(boolean plan){
        var dimension=minecraft.level.dimension().location();
        minecraft.player.closeContainer();
        PolishedWorldMapScreen.showCommunityBoard(dimension,menu.pos,plan);
    }
    private void openProfile(UUID id){
        minecraft.player.closeContainer();
        PlayerProfileScreen.open(null,id);
    }
    private BoardFacility facility(){return BoardFacility.read(shown.getCompound("Trade").getString("Facility"));}
    private boolean ready(){return shown.getCompound("Trade").getBoolean("ReadyToComplete");}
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
            button(5,105,71,"orders",()->openTools(TradePage.ORDERS)).active=!shown.getBoolean("Draft");
            button(78,105,71,"jobs",()->openTools(TradePage.JOBS)).active=!shown.getBoolean("Draft");
            button(151,105,71,"depot",()->openTools(TradePage.DEPOT)).active=!shown.getBoolean("Draft");
            button(224,105,71,"purse",()->openTools(TradePage.PURSE)).active=!shown.getBoolean("Draft");
            if(shown.getBoolean("Completed")){
                return;
            }
            if(owner && shown.getBoolean("Draft"))button(10,78,111,"publish",()->openTools(TradePage.NONE));
            else if(owner && built())button(10,78,111,"complete",()->stagePage(StagePage.COMPLETE));
            else if(owner && stage().isEmpty())button(10,78,111,"stage.create",()->stagePage(StagePage.NEW));
            if(owner && !stage().isEmpty())button(10,78,111,"stage.finish",()->stagePage(StagePage.FINISH));
            var rows=currentOrders();
            boardPage=Math.clamp(boardPage,0,Math.max(0,rows.size()-1));
            if(!rows.isEmpty()){
                var row=rows.get(boardPage);
                for(int i=0;i<orders().size();i++)if(orders().getCompound(i).getUUID("Id").equals(row.getUUID("Id")))orderPage=i;
                if(!row.getBoolean("Supply"))deliverButton=button(144,65,102,"deliver",()->trade(BoardTrade.Action.DELIVER));
                button(247,65,21,"previous",()->{boardPage--;rebuildWidgets();}).active=boardPage>0;
                button(270,65,21,"next",()->{boardPage++;rebuildWidgets();}).active=boardPage+1<rows.size();
                updateQuote();
            }
            if(owner && !stage().isEmpty())button(144,rows.isEmpty()?78:85,147,"new_order",()->openTools(TradePage.CREATE));
            return;
        }
        button(6,104,75,"stage.back",()->stagePage(StagePage.BOARD));
        if(stagePage==StagePage.DEVELOPMENT){
            for(var f:BoardFacility.values()){
                if(f.large())continue;
                String key=f.label().substring("board.ccec.".length());
                var choice=button(5+73*f.ordinal(),21,71,key,()->send(Action.DESIGN,f.name(),"",shown.getInt("Revision"),null));
                choice.active=owner && f!=facility() && milestones()==0;
                choice.setTooltip(Tooltip.create(Component.translatable(f.effectKey())));
            }
            button(84,104,102,"large",()->{preview=facility().large()?facility():BoardFacility.MAINLINE;stagePage(StagePage.LARGE);});
            if(owner && !history().isEmpty() && stage().isEmpty() && (!facility().large() || built()))
                button(189,104,105,"complete",()->stagePage(StagePage.COMPLETE));
            else button(189,104,105,"depot",()->openTools(TradePage.DEPOT));
        }else if(stagePage==StagePage.LARGE){
            int x=5;
            for(var f:BoardFacility.values())if(f.large()){
                var choice=addRenderableWidget(new ProjectChrome.Control(leftPos+x,topPos+20,95,Component.translatable(f.label()),
                        ()->{preview=f;rebuildWidgets();},false,preview==f));
                choice.setTooltip(Tooltip.create(Component.translatable(f.effectKey())));
                x+=97;
            }
            button(84,104,98,"development",()->stagePage(StagePage.DEVELOPMENT));
            var select=button(185,104,109,preview==facility()?"selected":"choose",()->send(Action.DESIGN,preview.name(),"",shown.getInt("Revision"),null));
            select.active=owner && milestones()==0 && preview!=facility();
            select.setTooltip(Tooltip.create(tr("large_lock")));
        }else if(stagePage==StagePage.NEW){
            var field=new EditBox(font,leftPos+14,topPos+34,270,16,tr("title"));
            field.setMaxLength(48);field.setValue(stageName);field.setResponder(v->stageName=v);addRenderableWidget(field);
            var body=new MultiLineEditBox(font,leftPos+14,topPos+64,270,33,tr("description"),tr("description"));
            body.setCharacterLimit(600);body.setValue(stageDetails);body.setValueListener(v->stageDetails=v);addRenderableWidget(body);
            button(175,104,117,"stage.create",()->{if(!stageName.isBlank())send(Action.START_STAGE,stageName,stageDetails,shown.getInt("Revision"),null);});
        }else if(stagePage==StagePage.COMPLETE){
            button(153,104,139,"complete",()->send(Action.COMPLETE,"","",shown.getInt("Revision"),null))
                    .active=owner && ready();
        }else if(stagePage==StagePage.FINISH){
            button(175,104,117,"stage.finish",()->send(Action.FINISH_STAGE,"","",shown.getInt("Revision"),null))
                    .active=shown.getCompound("Trade").getLong("JobReserve")==0 && (!facility().large()
                            || !built() && shown.getCompound("Trade").getLong("Supplied")>=facility().step(milestones()).amount());
        }else if(stagePage==StagePage.HISTORY){
            if(owner && !history().isEmpty() && stage().isEmpty())
                button(84,104,140,"complete",()->stagePage(StagePage.COMPLETE));
            button(228,104,30,"previous",()->{historyPage--;rebuildWidgets();}).active=historyPage>0;
            button(261,104,30,"next",()->{historyPage++;rebuildWidgets();}).active=(historyPage+1)*4<history().size();
        }
    }
    private void drawPlan(GuiGraphics g,BoardFacility plan){
        boolean selected=plan==facility();
        for(int i=0;i<plan.count();i++){
            var goal=plan.step(i);
            int y=40+17*i;
            boolean done=selected && i<milestones();
            long stock=done?goal.amount():selected && i==milestones()?shown.getCompound("Trade").getLong("Supplied"):0;
            int color=done?MINT:selected && i==milestones()?GOLD:SOFT;
            g.drawString(font,done?"✓":Integer.toString(i+1),10,y+4,color,false);
            var stack=new ItemStack(goal.item());
            g.renderItem(stack,23,y);
            g.drawString(font,fit(font,stack.getHoverName(),128),44,y+4,PAPER,false);
            meter(g,175,y+6,53,stock,goal.amount());
            String cost=stock+" / "+goal.amount();
            g.drawString(font,cost,288-font.width(cost),y+4,color,false);
        }
        g.drawString(font,fit(font,Component.translatable(plan.effectKey()),275),10,93,MINT,false);
    }
    private void drawDevelopment(GuiGraphics g){
        var type=facility();
        if(type.large()){drawPlan(g,type);return;}
        var trade=shown.getCompound("Trade");
        long stored=trade.getLong("Supplied");
        g.renderItem(new ItemStack(type.material),12,45);
        g.drawString(font,fit(font,Component.translatable(type.effectKey()),253),34,48,MINT,false);
        if(type!=BoardFacility.NONE){
            var cost=Component.translatable("board.ccec.needed",new ItemStack(type.material).getHoverName(),stored,type.amount);
            g.drawString(font,fit(font,cost,268),12,63,PAPER,false);
            meter(g,12,74,275,stored,type.amount);
        }
        String hint=type==BoardFacility.NONE?"no_service":shown.getBoolean("Completed")?"service_live"
                :stored>type.amount?"extra_stock":stored<type.amount?"development_help":"service_ready";
        int y=type==BoardFacility.NONE?66:82;
        for(var line:font.split(tr(hint),274)){g.drawString(font,line,12,y,SOFT,false);y+=10;}
    }

    private void drawStage(GuiGraphics g){
        if(stagePage==StagePage.LARGE){drawPlan(g,preview);return;}
        if(stagePage==StagePage.DEVELOPMENT){drawDevelopment(g);return;}
        if(stagePage==StagePage.BOARD){
            var row=stage();
            if(shown.getBoolean("Completed")){
                g.drawString(font,tr("done"),11,26,MINT,false);
                g.drawString(font,Component.translatable("board.ccec.finished",history().size()),11,43,PAPER,false);
                if(!history().isEmpty())g.drawString(font,date(history().getCompound(history().size()-1),"End"),11,59,SOFT,false);
                g.renderItem(new ItemStack(facility().material),148,24);
                g.drawString(font,Component.translatable(facility().label()),170,28,GOLD,false);
                var description=facility()==BoardFacility.NONE?Component.literal(shown.getString("Description")):Component.translatable(facility().effectKey());
                int y=47;
                for(var line:font.split(description,137)){if(y>68)break;g.drawString(font,line,150,y,TEXT,false);y+=10;}
                return;
            }
            if(facility().large()){
                var trade=shown.getCompound("Trade");
                String progress=milestones()+"/"+facility().count()+" · "+trade.getInt("Progress")+"%";
                g.drawString(font,progress,10,23,MINT,false);
                meter(g,78,25,48,trade.getInt("Progress"),100);
                g.drawString(font,fit(font,built()?tr("built"):row.isEmpty()?tr("stage.none"):Component.literal(stageTitle(row)),118),10,36,PAPER,false);
                if(!built()){
                    var goal=facility().step(milestones());
                    var item=new ItemStack(goal.item());
                    g.renderItem(item,10,51);
                    g.drawString(font,fit(font,item.getHoverName(),96),30,50,SOFT,false);
                    g.drawString(font,trade.getLong("Supplied")+" / "+goal.amount(),30,62,GOLD,false);
                }else g.drawString(font,fit(font,tr(ready()?"ready_open":"clear_stock"),118),10,54,GOLD,false);
            }else{
                g.drawString(font,row.isEmpty()?tr("stage.now"):Component.translatable("board.ccec.stage_number",history().size()+1),10,23,MINT,false);
                g.drawString(font,font.plainSubstrByWidth(row.isEmpty()?tr("stage.none").getString():stageTitle(row),119),10,36,PAPER,false);
                var lines=font.split(Component.literal(row.getString("Details")),117);
                for(int i=0;i<Math.min(lines.size(),3);i++)g.drawString(font,lines.get(i),10,48+9*i,SOFT,false);
                if(lines.isEmpty() && !row.isEmpty())g.drawString(font,date(row,"Start"),10,51,SOFT,false);
            }
            g.drawString(font,tr("stage.orders"),145,23,GOLD,false);
            var rows=currentOrders();
            if(rows.isEmpty()){
                g.drawString(font,tr("no_orders"),145,41,SOFT,false);
                g.drawString(font,fit(font,Component.translatable("board.ccec.free",free()),143),145,57,MINT,false);
            }
            else{
                var r=rows.get(boardPage);var item=new ItemStack(orderItem(r));
                String position=(boardPage+1)+"/"+rows.size();
                g.drawString(font,position,290-font.width(position),23,SOFT,false);
                g.renderItem(item,144,34);
                g.drawString(font,fit(font,item.getHoverName(),123),164,35,PAPER,false);
                g.drawString(font,fit(font,progress(r),147),145,54,SOFT,false);
                if(r.getBoolean("Supply"))
                    g.drawString(font,fit(font,Component.translatable("board.ccec.stock",r.getInt("Stock")),100),145,71,MINT,false);
                meter(g,164,46,126,r.getInt("Delivered"),r.getInt("Quantity"));
            }
        }else if(stagePage==StagePage.COMPLETE){
            g.drawString(font,tr("complete"),14,25,ACCENT,false);
            int y=43;
            Component message=facility().large()?tr(ready()?"large_open":"large_blocked"):
                    facility()==BoardFacility.NONE?tr(ready()?"complete_confirm":"complete_blocked"):
                    Component.translatable(ready()?"board.ccec.open_confirm":"board.ccec.open_blocked",
                            new ItemStack(facility().material).getHoverName(),facility().amount);
            for(var line:font.split(message,264)){
                g.drawString(font,line,14,y,TEXT,false);y+=10;
            }
        }else if(stagePage==StagePage.NEW){
            g.drawString(font,tr("stage.now"),14,21,TEXT,false);g.drawString(font,tr("description"),14,54,TEXT,false);
        }else if(stagePage==StagePage.FINISH){
            g.drawString(font,tr("stage.finish"),14,23,ACCENT,false);
            g.drawString(font,font.plainSubstrByWidth(stageTitle(stage()),270),14,38,TEXT,false);
            int y=54;
            Component confirmation=tr("stage.confirm");
            if(facility().large() && !built()){
                var goal=facility().step(milestones());
                confirmation=Component.translatable("board.ccec.consume",new ItemStack(goal.item()).getHoverName(),
                        shown.getCompound("Trade").getLong("Supplied"),goal.amount());
            }
            if(shown.getCompound("Trade").getLong("JobReserve")>0)confirmation=tr("jobs_pending");
            for(var line:font.split(confirmation,268)){g.drawString(font,line,14,y,TEXT,false);y+=10;}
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
        selectedScope=BoardScope.read(menu.state.getString("Scope"));
        if(menu.state.getBoolean("Draft") && menu.state.getBoolean("Owner"))stagePage=StagePage.TOOLS;
        if(menu.state.getBoolean("DepotView") && !menu.state.getBoolean("Draft")){
            stagePage=StagePage.TOOLS;
            tradePage=TradePage.DEPOT;
        }
        if(menu.state.getBoolean("FirstVisit"))guideStep=0;
    }
    private static Component tr(String key){return Component.translatable("board.ccec."+key);}
    private void send(Action action,String text,String description,int page,UUID target){
        PacketDistributor.sendToServer(new BoardNetwork.Request(menu.containerId,action,text,description,page,target));
    }
    private void search(int page){send(roster?Action.ROSTER:Action.SEARCH,search,"",page,null);}
    private CommunityButton button(int x,int y,int w,String key,Runnable action){
        boolean primary=switch(key){
            case "publish","stage.create","save","deliver","pay","claim","submit","on_market","split","exchange_link","complete","fund","request","guide.finish","guide.next" -> true;
            default -> false;
        };
        boolean selected=key.startsWith("facility.") && facility().label().equals("board.ccec."+key)
                || key.startsWith("scope.") && selectedScope.label().equals("board.ccec."+key)
                || key.equals("development") && stagePage==StagePage.DEVELOPMENT
                || key.equals("stage.history") && stagePage==StagePage.HISTORY;
        if(stagePage==StagePage.TOOLS && x==4 && (y<125 || key.equals("projects")))
            selected=switch(tradePage){
                case NONE -> key.equals(team?"friends":"projects");
                case PURSE -> key.equals("purse");
                case CREATE,ORDERS -> key.equals("orders");
                case POST,JOBS,REASON -> key.equals("jobs");
                case SUPPLY,DEPOT -> key.equals("depot");
            };
        return addRenderableWidget(new ProjectChrome.Control(leftPos+x,topPos+y,w,tr(key),action,primary,selected));
    }
    @Override protected void init(){
        super.init();
        // Centre the whole panel (including the skyline), keeping room for the hotbar at minimum GUI size.
        shown=menu.state;
        topPos=(height-imageHeight)/2+(height>=270?17:0)-(extended()?13:0);
        if(wide())leftPos=(width-444+(sidebar()?150:0))/2;
        publishButton=null;
        boolean owner=shown.getBoolean("Owner");
        if(guideStep>=0){
            nameField=null;details=null;searchField=null;deliverButton=null;
            button(8,101,83,"guide.skip",()->guide(-1));
            if(guideStep>0)button(104,101,77,"guide.back",()->guide(guideStep-1));
            button(184,101,108,guideStep==4?"guide.finish":"guide.next",()->{
                if(guideStep<4)guide(guideStep+1);
                else guide(-1);
            });
            return;
        }
        if(!shown.getBoolean("Draft")){
            shortcuts(owner);
            int x=wide()?319:238,w=wide()?116:56;
            if(!extended() || !sidebar()){
                button(x,wide()?170:138,56,"locate",()->openMap(false));
                button(wide()?379:x,wide()?170:157,56,"plan.title",()->openMap(true))
                        .setTooltip(Tooltip.create(tr("plan.hint")));
            }
            if(shown.hasUUID("Author"))button(x,wide()?192:176,w,"author",()->openProfile(shown.getUUID("Author")))
                    .setTooltip(Tooltip.create(Component.literal(shown.getString("OwnerName"))));
            button(4,137,61,"projects",()->openTools(TradePage.NONE));
            button(4,157,61,"stage.history",()->{historyPage=0;stagePage(StagePage.HISTORY);});
            if(selectedScope!=BoardScope.PRIVATE)
                button(4,177,61,"development",()->stagePage(StagePage.DEVELOPMENT));
            else if(stagePage!=StagePage.TOOLS)button(4,177,61,"friends",()->{team=true;stagePage=StagePage.TOOLS;showTrade(TradePage.NONE);if(owner)search(0);});
            else button(4,177,61,"stage.back",()->stagePage(StagePage.BOARD));
            button(4,197,61,"guide.help",()->guide(0));
        }
        if(stagePage!=StagePage.TOOLS){stageWidgets(owner);return;}
        boolean draft=shown.getBoolean("Draft");
        if(draft)button(226,0,70,"guide.help",()->guide(0));
        else{
            if(selectedScope!=BoardScope.PRIVATE)button(226,0,70,"stage.back",()->stagePage(StagePage.BOARD));
            button(4,23,66,"depot",()->showTrade(TradePage.DEPOT));
            button(4,44,66,"friends",()->{team=true;showTrade(TradePage.NONE);if(owner)search(0);});
            button(4,65,66,"orders",()->showTrade(TradePage.ORDERS));
            button(4,86,66,"purse",()->showTrade(TradePage.PURSE));
            button(4,107,66,"jobs",()->showTrade(TradePage.JOBS));
        }
        nameField=null;details=null;searchField=null;
        deliverButton=null;
        if(tradePage!=TradePage.NONE){tradeWidgets(owner);return;}
        if(!team && owner){
            int formX=draft?10:78;
            nameField=new EditBox(font,leftPos+formX,topPos+31,217-formX,17,tr("title"));
            nameField.setMaxLength(48);nameField.setValue(draftTitle);
            nameField.setResponder(v->{draftTitle=v;status="";});
            addRenderableWidget(nameField);
            details=new MultiLineEditBox(font,leftPos+formX,topPos+62,217-formX,37,Component.empty(),tr("description"));
            details.setCharacterLimit(600);details.setValue(draftDescription);
            details.setValueListener(v->{draftDescription=v;status="";});addRenderableWidget(details);
            if(shown.getBoolean("Draft")){
                for(var scope:BoardScope.values()){
                    boolean allowed=switch(scope){
                        case PRIVATE -> true;
                        case CITY -> shown.contains("AvailableCity");
                        case SERVER -> shown.getBoolean("CanServer");
                    };
                    var choice=button(222,31+scope.ordinal()*21,72,"scope."+scope.name().toLowerCase(java.util.Locale.ROOT),
                            ()->{selectedScope=scope;rebuildWidgets();});
                    choice.active=allowed && scope!=selectedScope;
                    choice.setTooltip(Tooltip.create(scope==BoardScope.CITY && allowed
                            ? Component.literal(shown.getString("AvailableCity")) : tr("hint."+scope.name().toLowerCase(java.util.Locale.ROOT))));
                }
            }
            button(formX,102,94,draft?"publish":"save",()->{
                if(draftTitle.isBlank()){status="short_title";return;}
                var action=switch(selectedScope){
                    case PRIVATE -> Action.SAVE;
                    case CITY -> Action.SAVE_CITY;
                    case SERVER -> Action.SAVE_SERVER;
                };
                saving=true;send(action,draftTitle,draftDescription,shown.getInt("Revision"),null);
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
            // A running conveyor can update counts several times while the user is typing.
            var oldPage=tradePage;
            var oldStage=stagePage;
            var editing=getFocused() instanceof EditBox field?field:null;
            int fieldIndex=editing==null?-1:children().indexOf(editing);
            var newStage=menu.state.getCompound("Trade").getCompound("Stage");
            if(stagePage==StagePage.NEW && !newStage.isEmpty() || stagePage==StagePage.FINISH && newStage.isEmpty()){
                stagePage=StagePage.BOARD;stageName="";stageDetails="";boardPage=0;
            }
            var updated=menu.state.getCompound("Trade").getList("Orders",10);
            var nextJobs=menu.state.getCompound("Trade").getList("Jobs",10);
            if(tradePage==TradePage.POST && nextJobs.size()>jobs().size()){
                tradePage=TradePage.JOBS;jobPage=nextJobs.size()-1;jobTitle="";
            }
            if(tradePage==TradePage.REASON && nextJobs.stream().map(t->(CompoundTag)t)
                    .noneMatch(j->j.getUUID("Id").equals(reasonId) && j.getString("Status").equals(reasonAction==BoardTrade.Action.RETURN?"REVIEW":"WORKING")))
                tradePage=TradePage.JOBS;
            if((tradePage==TradePage.CREATE || tradePage==TradePage.SUPPLY) && updated.size()>orders().size()){
                tradePage=tradePage==TradePage.SUPPLY?TradePage.DEPOT:TradePage.ORDERS;
                orderPage=updated.size()-1;
            }
            if(menu.state.getBoolean("Completed")){stagePage=StagePage.BOARD;tradePage=TradePage.NONE;}
            if(saving){
                saving=false;
                boolean saved=menu.state.getString("Title").equals(draftTitle.strip())
                        && menu.state.getString("Description").equals(draftDescription.strip())
                        && menu.state.getString("Scope").equals(selectedScope.name());
                status=saved?"saved":"retry";
                if(saved && shown.getBoolean("Draft"))stagePage=StagePage.BOARD;
            }
            if(!menu.state.getBoolean("Draft"))selectedScope=BoardScope.read(menu.state.getString("Scope"));
            rebuildWidgets();
            if(oldPage==tradePage && oldStage==stagePage && fieldIndex>=0 && fieldIndex<children().size()
                    && children().get(fieldIndex) instanceof EditBox field && field.getValue().equals(editing.getValue())){
                setFocused(field);
                field.moveCursorTo(editing.getCursorPosition(),false);
            }
        }
        if(publishButton!=null)publishButton.active=canPublish();
        updateQuote();
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mouseX,int mouseY){
        int x=leftPos,y=topPos;
        int extra=y>=40?34:0;
        frame(g,x-5,y-5-extra,310,228+extra+(extended()?26:0));
        if(sidebar())frame(g,x-148,y-5,139,228);
        if(wide())frame(g,x+310,y-5,134,228);
        if(extra>0)skyline(g,x,y-extra,300);
        if(guideStep<0 && stagePage==StagePage.BOARD){
            rounded(g,x+4,y+17,130,85,3,CommunityStyle.RAISED);
            rounded(g,x+138,y+17,158,85,3,DARK);
            g.fill(x+5,y+17,x+133,y+18,MINT);
            g.fill(x+139,y+17,x+295,y+18,GOLD);
        }else if(guideStep<0 && stagePage==StagePage.TOOLS && !shown.getBoolean("Draft")){
            rounded(g,x+74,y+18,222,105,3,DARK);
        }else rounded(g,x+4,y+17,292,106,3,DARK);
        g.fill(x+5,y+130,x+65,y+131,LINE);
        g.fill(x+161,y+130,x+295,y+131,LINE);
        rounded(g,x+236,y+137,60,78,3,DARK);
        if(shown.getBoolean("Draft") || guideStep>=0)rounded(g,x+4,y+137,61,78,3,DARK);
        for(var slot:menu.slots) {
            g.fill(x+slot.x-1,y+slot.y-1,x+slot.x+17,y+slot.y+17,LINE);
            g.fill(x+slot.x,y+slot.y,x+slot.x+16,y+slot.y+16,slot.y>190?CommunityStyle.RAISED:DARK);
        }
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my){
        if(topPos>=40){
            String titleText=shown.getBoolean("Draft")?tr("board").getString():shown.getString("Title");
            g.drawString(font,fit(font,Component.literal(titleText),155),8,-28,PAPER,false);
            String subtitle=shown.getBoolean("Draft")?tr("draft").getString():Component.translatable(selectedScope.label()).getString();
            if(!shown.getString("CityName").isBlank())subtitle+=" · "+shown.getString("CityName");
            g.drawString(font,fit(font,Component.literal(subtitle),150),8,-15,MINT,false);
        }
        if(shown.getBoolean("Draft") || guideStep>=0){
            g.renderItem(new ItemStack(ProjectBoards.BLOCK.get()),26,151);
            g.drawCenteredString(font,tr("projects"),34,179,SOFT);
        }
        if(wide()){
            if(sidebar()){
                g.drawString(font,tr("actions"),-137,9,GOLD,false);
                var t=shown.getCompound("Trade");
                g.drawString(font,fit(font,Component.translatable("board.ccec.free_line",free()),118),-137,29,MINT,false);
                g.drawString(font,fit(font,t.getInt("Unrequested")>0?Component.translatable("board.ccec.gap",t.getInt("Unrequested")):tr("materials"),118),-137,72,PAPER,false);
                g.drawString(font,fit(font,Component.translatable("board.ccec.jobs_line",t.getLong("JobReserve")),118),-137,113,PAPER,false);
                g.fill(-137,154,-20,155,LINE);
                g.drawString(font,tr("trade_label"),-137,163,SOFT,false);
            }
            g.drawString(font,tr("site"),320,9,GOLD,false);
            g.drawString(font,fit(font,Component.literal(menu.pos.toShortString()),115),320,24,PAPER,false);
            g.fill(320,39,434,40,LINE);
            g.drawString(font,fit(font,Component.translatable(facility().label()),115),320,49,MINT,false);
            var trade=shown.getCompound("Trade");
            int percent=trade.getInt("Progress");
            if(facility().large()){
                g.drawString(font,milestones()+" / "+facility().count()+"  ·  "+percent+"%",320,63,PAPER,false);
                meter(g,320,77,114,percent,100);
            }else g.drawString(font,fit(font,Component.translatable("board.ccec.finished",history().size()),114),320,65,SOFT,false);
            String details=stage().getString("Details");
            if(details.isBlank())details=shown.getString("Description");
            int y=89;
            Component help=details.isBlank()?Component.translatable(facility().effectKey()):Component.literal(details);
            if(stagePage==StagePage.BOARD && !shown.getBoolean("Completed") && shown.getBoolean("Owner")){
                if(built())help=tr(ready()?"ready_open":"next.clear");
                else if(stage().isEmpty() && history().isEmpty())help=tr("next.start");
                else if(stage().isEmpty() && facility().large())help=tr("next.phase");
                else if(!stage().isEmpty() && trade.getInt("Unrequested")>0)help=tr("next.buy");
                else if(!stage().isEmpty() && trade.getLong("JobReserve")>0)help=tr("next.jobs");
            }
            for(var line:font.split(help,114)){
                if(y>(tradePage==TradePage.JOBS?109:126))break;
                g.drawString(font,line,320,y,SOFT,false);y+=10;
            }
            g.fill(320,140,434,141,LINE);
            if(extended() || sidebar())g.drawString(font,fit(font,Component.literal(shown.getString("OwnerName")),114),320,151,PAPER,false);
        }
        if(wide() || guideStep>=0 || shown.getBoolean("Draft")){
            g.drawCenteredString(font,tr("purse"),266,144,SOFT);
            g.drawCenteredString(font,fit(font,Component.literal(balance()+" CR"),55),266,156,GOLD);
            g.fill(242,171,290,172,LINE);
            int open=0;
            for(var t:jobs())if("OPEN".equals(((CompoundTag)t).getString("Status")))open++;
            g.drawCenteredString(font,tr("jobs"),266,179,SOFT);
            g.drawCenteredString(font,Component.translatable("board.ccec.vacant",open),266,192,MINT);
        }
        if(guideStep<0 && stagePage!=StagePage.TOOLS){
            String name=shown.getString("Title");
            String kind=Component.translatable(BoardScope.read(shown.getString("Scope")).label()).getString();
            if(shown.getBoolean("Completed"))kind=tr("done").getString();
            else if(shown.getBoolean("Draft"))kind=tr("draft").getString();
            else if(!shown.getString("CityName").isBlank())kind+=" · "+shown.getString("CityName");
            if(topPos>=40){
                Component heading=switch(stagePage){
                    case DEVELOPMENT -> tr("development");
                    case LARGE -> tr("large");
                    default -> Component.translatable(facility().label());
                };
                g.drawString(font,heading,7,4,GOLD,false);
                String caption=menu.pos.toShortString();
                if(wide()){
                    if(shown.getBoolean("Completed"))caption=tr("done").getString();
                    else if(stagePage==StagePage.LARGE || facility().large() && stagePage==StagePage.DEVELOPMENT)
                        caption=tr(milestones()==0?"plan_compare":"plan_locked").getString();
                    else if(built())caption=tr(ready()?"ready_open":"clear_stock").getString();
                    else caption=stage().isEmpty()?tr("stage.none").getString():stageTitle(stage());
                }
                caption=font.plainSubstrByWidth(caption,175);
                g.drawString(font,caption,292-font.width(caption),4,SOFT,false);
            }else g.drawCenteredString(font,font.plainSubstrByWidth(kind+" · "+(name.isBlank()?title.getString():name),285),150,4,PAPER);
            drawStage(g);
            g.drawString(font,playerInventoryTitle,BoardMenu.INVENTORY_X,126,MUTED,false);
            return;
        }
        String heading=guideStep>=0?"guide.help":shown.getBoolean("Draft")?"publish":switch(tradePage){
            case NONE -> team?"friends":"projects";
            case CREATE,ORDERS -> "orders";
            case POST,REASON,JOBS -> "jobs";
            case PURSE -> "purse";
            case DEPOT,SUPPLY -> "depot";
        };
        g.drawString(font,tr(heading),5,6,GOLD,false);
        g.drawString(font,playerInventoryTitle,BoardMenu.INVENTORY_X,126,MUTED,false);
        if(guideStep>=0){drawGuide(g);return;}
        boolean owner=shown.getBoolean("Owner");
        if(tradePage!=TradePage.NONE){drawTrade(g);return;}
        if(!team && owner){
            int formX=shown.getBoolean("Draft")?10:78;
            g.drawString(font,tr("title"),formX,21,MUTED,false);
            g.drawString(font,tr("description"),formX,52,MUTED,false);
            if(shown.getBoolean("Draft")){
                g.drawString(font,tr("type"),223,21,MUTED,false);
                g.fill(219,topForScope(),221,topForScope()+18,ACCENT);
            }else{
                g.pose().pushPose();g.pose().translate(232,33,0);g.pose().scale(3,3,1);
                g.renderItem(new ItemStack(ProjectBoards.BLOCK.get()),0,0);g.pose().popPose();
            }
            g.drawCenteredString(font,fit(font,Component.translatable(selectedScope.label()),74),257,94,ACCENT);
            if(!status.isEmpty())g.drawCenteredString(font,fit(font,tr(status),74),257,107,MUTED);
        }else if(team && owner){
            var rows=shown.getList("Rows",10);
            for(int i=0;i<rows.size();i++)g.drawString(font,font.plainSubstrByWidth(ClientPlayerNames.display(rows.getCompound(i).getUUID("Id"),rows.getCompound(i).getString("Name")),130),78,46+i*20,TEXT,false);
            if(rows.isEmpty())g.drawString(font,tr("empty"),78,52,MUTED,false);
        }else{
            var name=shown.getString("Title");
            g.drawString(font,font.plainSubstrByWidth(name.isBlank()?title.getString():name,210),78,21,ACCENT,false);
            if(team){
                g.drawString(font,tr("owner").copy().append(": "+ClientPlayerNames.display(null,shown.getString("OwnerName"))),78,40,TEXT,false);
                if(shown.getBoolean("Member"))g.drawString(font,tr("member"),78,56,MUTED,false);
            }else{
                var lines=font.split(Component.literal(shown.getString("Description")),210);
                int maxLines=shown.getBoolean("Invited")?7:9;
                descriptionScroll=Math.min(descriptionScroll,Math.max(0,lines.size()-maxLines));
                for(int i=0;i<Math.min(lines.size(),maxLines);i++)g.drawString(font,lines.get(descriptionScroll+i),78,35+i*9,TEXT,false);
            }
        }
    }
    private int topForScope(){return 31+selectedScope.ordinal()*21;}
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
            case 3->net.minecraft.world.item.Items.WRITABLE_BOOK;
            default->net.minecraft.world.item.Items.RAIL;
        };
        rounded(g,8,27,48,48,4,RAISED);
        g.pose().pushPose();g.pose().translate(16,35,0);g.pose().scale(2,2,1);
        g.renderItem(new ItemStack(icon),0,0);g.pose().popPose();
        for(int i=0;i<5;i++)g.fill(9+i*10,83,16+i*10,86,i<=guideStep?GOLD:LINE);
        g.drawString(font,(guideStep+1)+" / 5",263,6,MUTED,false);
        g.drawString(font,tr("guide.title"+guideStep),80,24,ACCENT,false);
        int y=43;
        for(var line:font.split(tr("guide.text"+guideStep),207)){
            g.drawString(font,line,80,y,TEXT,false);y+=10;
        }
    }
    private void showTrade(TradePage page){
        mixed=false;
        if(page==TradePage.CREATE || page==TradePage.SUPPLY){
            int needed=shown.getCompound("Trade").getInt("Unrequested");
            if(needed>0){
                sampleSlot=-1;
                sampleItem=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(facility().large()?facility().step(milestones()).item():facility().material);
                units=Integer.toString(needed);
            }else if(sampleSlot==-1)sampleItem=null;
        }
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
        if(action==BoardTrade.Action.SUPPLY)price=0;
        PacketDistributor.sendToServer(new BoardTrade.Request(menu.containerId,shown.getInt("Revision"),action,
                row.hasUUID("Id")?row.getUUID("Id"):null,amount,price,sampleSlot,sampleItem));
    }
    private long free(){return shown.getCompound("Trade").getLong("Free");}
    private net.minecraft.nbt.ListTag jobs(){return shown.getCompound("Trade").getList("Jobs",10);}
    private boolean canPublish(){
        if(!shown.getBoolean("Owner") || stage().isEmpty() || shown.getCompound("Trade").getBoolean("LegacyRefund"))return false;
        long n=tradePage==TradePage.POST?1:number(units);
        if(tradePage!=TradePage.POST && sampleSlot==-1 && (n>shown.getCompound("Trade").getInt("Unrequested")
                || facility()==BoardFacility.NONE || built() || !net.minecraft.core.registries.BuiltInRegistries.ITEM
                        .getKey(facility().large()?facility().step(milestones()).item():facility().material).equals(sampleItem)))return false;
        if(tradePage==TradePage.SUPPLY)return n>0 && n<=Integer.MAX_VALUE && sampleItem!=null && shown.getBoolean("Depot");
        long price=number(tradePage==TradePage.POST?jobPrice:unitPrice);
        if(mixed && tradePage==TradePage.CREATE)return shown.getBoolean("Depot") && n>0 && n<=4096 && price>0 && price<=shown.getLong("MaxPayment") && sampleItem!=null;
        return n>0 && n<=Integer.MAX_VALUE && price>0 && price<=Math.min(shown.getLong("MaxPayment"),free()/n)
                && (tradePage==TradePage.POST?!jobTitle.isBlank():sampleItem!=null);
    }
    private void line(GuiGraphics g,int y,int color,String key,Object... values){
        g.drawString(font,fit(font,Component.translatable("board.ccec."+key,values),212),79,y,color,false);
    }
    private void sendJob(BoardTrade.Action action,UUID id){
        boolean post=action==BoardTrade.Action.POST;
        String text=post?jobTitle:tradePage==TradePage.REASON?jobNote:"";
        PacketDistributor.sendToServer(new BoardTrade.Request(menu.containerId,shown.getInt("Revision"),action,
                id,0,post?number(jobPrice):0,-1,null,text));
    }
    private void reason(UUID id,BoardTrade.Action action){
        reasonId=id;reasonAction=action;jobNote="";showTrade(TradePage.REASON);
    }
    private void jobWidgets(boolean owner){
        if(tradePage!=TradePage.JOBS){
            boolean post=tradePage==TradePage.POST;
            var field=new EditBox(font,leftPos+79,topPos+35,211,16,tr(post?"task":"reason"));
            field.setMaxLength(96);field.setValue(post?jobTitle:jobNote);
            field.setResponder(v->{if(post)jobTitle=v;else jobNote=v;});
            addRenderableWidget(field);
            if(post){
                numeric(152,72,138,"wage",jobPrice,v->jobPrice=v);
                publishButton=button(79,99,109,publicSite()?"on_market":"publish",()->sendJob(BoardTrade.Action.POST,null));
                publishButton.active=canPublish();
            }else{
                button(79,99,109,reasonAction==BoardTrade.Action.RETURN?"revise":"cancel_job",
                        ()->{if(!jobNote.isBlank())sendJob(reasonAction,reasonId);});
            }
            button(192,99,98,"guide.back",()->showTrade(TradePage.JOBS));
            return;
        }
        var rows=jobs();
        if(owner && !stage().isEmpty())
            button(185,19,106,"post",()->showTrade(TradePage.POST)).active=!shown.getCompound("Trade").getBoolean("LegacyRefund");
        if(rows.isEmpty())return;
        jobPage=Math.clamp(jobPage,0,rows.size()-1);
        button(78,19,25,"previous",()->{jobPage--;rebuildWidgets();}).active=jobPage>0;
        button(105,19,25,"next",()->{jobPage++;rebuildWidgets();}).active=jobPage+1<rows.size();
        var row=rows.getCompound(jobPage);
        var id=row.getUUID("Id");
        boolean mine=row.hasUUID("Worker") && row.getUUID("Worker").equals(shown.getUUID("Viewer"));
        if(row.hasUUID("Worker") && !mine){
            boolean ownerActions=owner && "REVIEW".equals(row.getString("Status"));
            int x=wide()?319:238;
            if(ownerActions)button(x,wide()?119:195,wide()?116:56,"worker",()->openProfile(row.getUUID("Worker")));
            else button(192,101,99,"worker",()->openProfile(row.getUUID("Worker")));
        }
        switch(row.getString("Status")){
            case "OPEN" -> {
                if(owner)button(79,101,110,"cancel_job",()->sendJob(BoardTrade.Action.CANCEL,id));
                else button(79,101,110,"claim",()->sendJob(BoardTrade.Action.CLAIM,id));
            }
            case "WORKING" -> {
                if(mine){
                    button(79,101,108,"submit",()->sendJob(BoardTrade.Action.SUBMIT,id));
                    button(190,101,101,"release",()->sendJob(BoardTrade.Action.RELEASE,id));
                }else if(owner)button(79,101,110,"cancel_job",()->reason(id,BoardTrade.Action.CANCEL));
            }
            case "REVIEW" -> {
                if(owner && !mine){
                    button(79,101,108,"pay",()->sendJob(BoardTrade.Action.PAY,id));
                    button(190,101,101,"revise",()->reason(id,BoardTrade.Action.RETURN));
                }
            }
        }
    }
    private void drawJob(GuiGraphics g){
        if(tradePage==TradePage.POST){
            line(g,22,TEXT,"task");
            line(g,57,number(jobPrice)>free()?0xffff9977:ACCENT,"free",free());
            line(g,76,TEXT,"wage");
        }else if(tradePage==TradePage.REASON){
            line(g,22,TEXT,"reason");
            line(g,62,MUTED,"reason_hint");
        }else if(jobs().isEmpty()){
            line(g,52,TEXT,"no_jobs");
            line(g,68,MUTED,stage().isEmpty()?"stage.none":"jobs_hint");
        }else{
            var row=jobs().getCompound(jobPage);
            g.drawString(font,(jobPage+1)+"/"+jobs().size(),135,24,MUTED,false);
            var state=tr("job."+row.getString("Status").toLowerCase(java.util.Locale.ROOT));
            line(g,41,ACCENT,"job_summary",row.getInt("Stage")+1,state,row.getLong("Wage"));
            String name=row.hasUUID("Worker")?ClientPlayerNames.display(row.getUUID("Worker"),row.getString("Name")):"";
            var body=Component.literal(row.getString("Title"));
            if(!name.isEmpty())body.append(" · "+name);
            if(!row.getString("Note").isBlank())body.append("\n").append(Component.literal(row.getString("Note")).withColor(0xffc48a));
            var lines=font.split(body,211);
            for(int i=0;i<Math.min(lines.size(),5);i++)g.drawString(font,lines.get(i),79,53+i*9,TEXT,false);
            if(lines.size()>5)expandedJob=body;
        }
    }
    private Component progress(CompoundTag row){
        return Component.translatable(row.getBoolean("Supply")?"board.ccec.supply_progress":"board.ccec.progress",
                row.getInt("Delivered"),row.getInt("Quantity"),row.getLong("Price"));
    }

    private void depotWidgets(boolean owner){
        var rows=orders();
        if(!shown.getBoolean("Depot")){
            button(79,99,113,"back_orders",()->showTrade(TradePage.ORDERS));
            return;
        }
        if(owner){
            var request=button(187,19,105,"supply",()->showTrade(TradePage.SUPPLY));
            request.active=!stage().isEmpty() && !shown.getCompound("Trade").getBoolean("LegacyRefund");
            request.setTooltip(Tooltip.create(tr(stage().isEmpty()?"stage.none":"supply_hint")));
            button(187,100,105,shown.getBoolean("Output")?"output_on":"output_off",()->trade(BoardTrade.Action.OUTPUT))
                    .setTooltip(Tooltip.create(tr("output_hint")));
        }
        if(rows.isEmpty())return;
        var row=order();
        button(78,19,25,"previous",()->{orderPage--;rebuildWidgets();}).active=orderPage>0;
        button(105,19,25,"next",()->{orderPage++;rebuildWidgets();}).active=orderPage+1<rows.size();
        if(owner){
            boolean live=!row.getBoolean("Closed") && row.getInt("Delivered")<row.getInt("Quantity");
            var enable=button(79,100,105,live && row.getBoolean("Intake")?"intake_on":"intake_off",()->trade(BoardTrade.Action.INTAKE));
            enable.active=live;
            enable.setTooltip(Tooltip.create(tr(row.getBoolean("Supply")?"supply_hint":"intake_hint")));
        }
        if(owner || shown.getBoolean("Member")){
            numeric(79,80,54,"quantity",units,v->units=v);
            button(136,79,75,"take",()->trade(BoardTrade.Action.TAKE)).active=row.getInt("Stock")>0;
            button(214,79,78,"orders",()->showTrade(TradePage.ORDERS));
        }
    }

    private void drawDepot(GuiGraphics g){
        if(!shown.getBoolean("Depot") || orders().isEmpty()){
            boolean present=shown.getBoolean("Depot");
            g.renderItem(new ItemStack(ProjectDepot.BLOCK.get()),79,21);
            g.drawString(font,tr(present?"depot_ready":"depot_missing"),99,25,ACCENT,false);
            int y=43;
            for(var line:font.split(tr(!present?"depot_help":stage().isEmpty()?"depot_stage":"depot_empty"),209)){
                g.drawString(font,line,79,y,TEXT,false);y+=10;
            }
            return;
        }
        var row=order();
        g.drawString(font,(orderPage+1)+"/"+orders().size(),135,24,MUTED,false);
        var stack=new ItemStack(orderItem(row));
        g.renderItem(stack,79,39);
        g.drawString(font,fit(font,stack.getHoverName(),189),100,39,TEXT,false);
        int n=row.getInt("Delivered"),total=row.getInt("Quantity");
        g.fill(100,50,290,53,EDGE);
        g.fill(100,50,100+(int)(190L*n/total),53,ACCENT);
        line(g,57,ACCENT,"depot_counts",row.getInt("Stock"),row.getBoolean("Closed")?0:total-n);
        line(g,68,MUTED,"depot_received",n,row.getInt("Automated"));
        if(!shown.getBoolean("Owner")){
            line(g,103,MUTED,row.getBoolean("Intake") && !row.getBoolean("Closed") && n<total?"depot_receiving":"depot_idle");
        }
    }

    private void tradeWidgets(boolean owner){
        if(tradePage==TradePage.DEPOT){depotWidgets(owner);return;}
        if(tradePage==TradePage.JOBS || tradePage==TradePage.POST || tradePage==TradePage.REASON){
            jobWidgets(owner);return;
        }
        if(tradePage==TradePage.PURSE){
            if(shown.getBoolean("Purse")){
                numeric(149,76,141,"amount",funding,v->funding=v);
                button(79,99,96,"fund",()->trade(BoardTrade.Action.FUND)).active=!shown.getCompound("Trade").getBoolean("LegacyRefund");
                button(179,99,111,"refund",()->trade(BoardTrade.Action.REFUND)).active=free()>0;
            }
            return;
        }
        if(tradePage==TradePage.CREATE || tradePage==TradePage.SUPPLY){
            boolean supply=tradePage==TradePage.SUPPLY;
            numeric(79,68,85,"quantity",units,v->units=v);
            if(!supply)numeric(176,68,110,"unit_price",unitPrice,v->unitPrice=v);
            if(!supply && publicSite()){
                var mode=button(202,33,88,mixed?"mixed_on":"mixed_off",()->{mixed=!mixed;rebuildWidgets();});
                mode.active=shown.getBoolean("Depot");
                mode.setTooltip(Tooltip.create(tr(mode.active?"mixed_help":"mixed_setup")));
            }
            publishButton=button(79,96,109,supply?"request":mixed?"split":publicSite()?"on_market":"publish",
                    ()->trade(supply?BoardTrade.Action.SUPPLY:mixed?BoardTrade.Action.MIXED:BoardTrade.Action.CREATE));
            if(!supply && publicSite())publishButton.setTooltip(Tooltip.create(tr(mixed?"mixed_help":"publish_help")));
            publishButton.active=canPublish();
            button(192,96,95,supply?"depot":"back_orders",()->showTrade(supply?TradePage.DEPOT:TradePage.ORDERS));
            return;
        }
        var rows=orders();
        if(owner && !stage().isEmpty())button(197,19,96,"new_order",()->showTrade(TradePage.CREATE));
        if(rows.isEmpty())return;
        var row=order();
        button(78,19,25,"previous",()->{orderPage--;rebuildWidgets();}).active=orderPage>0;
        button(105,19,25,"next",()->{orderPage++;rebuildWidgets();}).active=orderPage+1<rows.size();
        numeric(79,99,47,"quantity",units,v->units=v);
        if(row.getBoolean("Supply"))button(128,98,93,"depot",()->showTrade(TradePage.DEPOT));
        else deliverButton=button(128,98,93,"deliver",()->trade(BoardTrade.Action.DELIVER));
        if(owner || shown.getBoolean("Member"))button(223,98,69,"take",()->trade(BoardTrade.Action.TAKE)).active=row.getInt("Stock")>0;
        if(owner && !row.getBoolean("Closed") && row.getInt("Delivered")<row.getInt("Quantity"))
            button(231,66,61,"close_order",()->trade(BoardTrade.Action.CLOSE));
        updateQuote();
    }
    private static net.minecraft.world.item.Item orderItem(CompoundTag row){
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(row.getString("Item")));
    }
    private int quotedCount(CompoundTag row){
        if(row.getBoolean("Closed") || shown.getBoolean("Owner") && selectedScope!=BoardScope.PRIVATE)return 0;
        var item=orderItem(row);
        int available=0;
        for(var stack:minecraft.player.getInventory().items)if(BoardOrders.matches(stack,item))available+=stack.getCount();
        long desired=number(units);
        return BoardOrders.affordable(desired>Integer.MAX_VALUE?0:(int)desired,available,row.getInt("Quantity")-row.getInt("Delivered"),
                Math.min(row.getLong("PayableCR"),shown.getLong("MaxPayment")),row.getLong("Price"));
    }
    private void updateQuote(){
        if(deliverButton==null)return;
        var row=order();
        int count=quotedCount(row);
        deliverButton.active=count>0;
        if(shown.getBoolean("Owner") && selectedScope!=BoardScope.PRIVATE)
            deliverButton.setTooltip(Tooltip.create(tr("outside_supplier")));
        deliverButton.setMessage(Component.translatable("board.ccec.deliver_count",count,count*row.getLong("Price")));
    }
    private void drawTrade(GuiGraphics g){
        if(tradePage==TradePage.DEPOT){drawDepot(g);return;}
        if(tradePage==TradePage.JOBS || tradePage==TradePage.POST || tradePage==TradePage.REASON){
            drawJob(g);return;
        }
        if(tradePage==TradePage.PURSE){
            var data=shown.getCompound("Trade");
            var source=tr("source."+shown.getString("Scope").toLowerCase(java.util.Locale.ROOT)).copy();
            if(shown.getBoolean("Purse"))source.append(" · "+shown.getLong("AvailableBudget")+" CR");
            g.drawString(font,fit(font,data.getBoolean("LegacyRefund")?tr("legacy_refund"):source,212),79,21,ACCENT,false);
            line(g,35,TEXT,"funds",free(),data.getLong("Reserved"));
            line(g,48,TEXT,"held",data.getLong("Reserved")-data.getLong("JobReserve"),data.getLong("JobReserve"));
            line(g,61,MUTED,"spent",data.getLong("Materials"),data.getLong("Wages"));
            if(shown.getBoolean("Purse"))g.drawString(font,tr("amount"),79,80,MUTED,false);
            else line(g,85,MUTED,"balance",balance());
        }else if(tradePage==TradePage.CREATE || tradePage==TradePage.SUPPLY){
            long n=number(units),price=number(unitPrice);
            if(tradePage==TradePage.SUPPLY)line(g,20,ACCENT,"supply_hint");
            else line(g,20,canPublish()?ACCENT:TEXT,mixed?"ceiling":"cost",n>0 && price<=Long.MAX_VALUE/n?n*price:"—",free());
            if(sampleItem!=null){
                var stack=new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(sampleItem));
                g.renderItem(stack,79,34);
                g.drawString(font,fit(font,stack.getHoverName(),tradePage==TradePage.CREATE && publicSite()?100:185),100,39,ACCENT,false);
            }else g.drawString(font,fit(font,tr("pick_sample"),tradePage==TradePage.CREATE && publicSite()?120:212),79,39,MUTED,false);
            g.drawString(font,tr("quantity"),79,56,MUTED,false);
            if(tradePage==TradePage.CREATE)g.drawString(font,tr("unit_price"),176,56,MUTED,false);
            else g.renderItem(new ItemStack(ProjectDepot.BLOCK.get()),176,68);
        }else if(orders().isEmpty()){
            g.drawString(font,tr("no_orders"),79,52,MUTED,false);
        }else{
            var row=order();var stack=new ItemStack(orderItem(row));
            g.drawString(font,(orderPage+1)+"/"+orders().size(),135,24,MUTED,false);
            g.renderItem(stack,79,39);
            g.drawString(font,font.plainSubstrByWidth(stack.getHoverName().getString(),188),99,43,TEXT,false);
            g.drawString(font,fit(font,progress(row),212),79,57,ACCENT,false);
            g.drawString(font,Component.translatable("board.ccec.stock",row.getInt("Stock")),79,71,MUTED,false);
            g.drawString(font,Component.translatable("board.ccec.balance",balance()),79,85,MUTED,false);
        }
    }
    @Override protected void slotClicked(net.minecraft.world.inventory.Slot slot,int index,int button,net.minecraft.world.inventory.ClickType type){
        if(stagePage==StagePage.TOOLS && (tradePage==TradePage.CREATE || tradePage==TradePage.SUPPLY) && slot!=null){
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
    @Override public void render(GuiGraphics g,int x,int y,float partial){
        expandedJob=null;
        super.render(g,x,y,partial);
        renderTooltip(g,x,y);
        if(expandedJob!=null && x>=leftPos+79 && x<leftPos+291 && y>=topPos+53 && y<topPos+100)
            g.renderTooltip(font,font.split(expandedJob,210),x,y);
    }
}
