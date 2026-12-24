package com.example.examplemod.client.logistics;

import com.example.examplemod.client.screen.AtlasFormStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import java.util.*;

import static com.example.examplemod.client.logistics.LogisticsSkin.*;
import static com.example.examplemod.client.logistics.MarketChart.label;

/** Draft stays local across tabs. Only one explicit Save sends the full validated policy. */
final class MarketPolicyScreen extends Screen implements CenterResponseScreen {
    private static final String[][] GROUPS={
            {"Name","Item","Direction","Automatic"},
            {"Target","Maximum","Batch","Quota"},
            {"Price","SellPrice","Sensitivity","DispatchFee"},
            {"Partner","DelayMinutes","DurationHours"}};
    private static final List<String> MODES=List.of("EXPORT","BOTH","IMPORT","OFF");
    private final LogisticsCenterScreen parent;
    private final UUID policy;
    private final long limit;
    private final boolean fromHand;
    private final Map<String,String> values=new LinkedHashMap<>();
    private final Map<String,AbstractWidget> controls=new LinkedHashMap<>();
    private int tab,x,y,w,step,foot;
    private UUID request;
    private long sent;
    private boolean uncertain;
    private String error="";

    MarketPolicyScreen(LogisticsCenterScreen parent,CompoundTag row,String held,long limit) {
        super(label(row.isEmpty()?"new":"edit"));this.parent=parent;
        this.limit=limit>0?limit:Long.MAX_VALUE;
        fromHand=row.isEmpty()&&!held.isBlank();
        policy=row.hasUUID("Id")?row.getUUID("Id"):null;
        String[][] defaults={{held,"","EXPORT","false"},{"512","2048","64","512"},
                {"10","16","20","100"},{"Моржеград","60","24"}};
        for(int i=0;i<GROUPS.length;i++)for(int k=0;k<GROUPS[i].length;k++){
            String key=GROUPS[i][k];
            values.put(key,policy==null?defaults[i][k]:row.getString(key));
        }
        if(row.contains("Revision"))values.put("Revision",row.getString("Revision"));
    }

    private boolean busy(){return request!=null||uncertain;}
    private String get(String key){return values.get(key).strip();}
    private static Component field(String id){return tr("master.field."+id);}
    private static Component hint(String id){return tr("master.hint."+id);}
    @Override protected void init(){
        controls.clear();
        w=Math.min(602,width-24);x=(width-w)/2;
        y=Math.max(9,(height-322)/2);
        foot=Math.min(y+298,height-32);
        int part=(w-12)/4;
        var symbols = new LogisticsGlyph[]{LogisticsGlyph.PARCEL, LogisticsGlyph.WAREHOUSE,
                LogisticsGlyph.MARKET, LogisticsGlyph.SETTINGS};
        for(int i=0;i<4;i++){
            int index=i;
            var tabButton=new ActionButton(x+i*(part+4),y+22,part,21,label("group"+i),()->{
                error="";tab=index;rebuildWidgets();
            }).tab(symbols[i]).selected(i==tab);
            addRenderableWidget(tabButton).active=!busy();
        }
        int cell=(w-12)/2;
        step=Math.min(60,(foot-y-75)/2);
        for(int i=0;i<GROUPS[tab].length;i++){
            String key=GROUPS[tab][i];
            int left=x+i%2*(cell+12),top=y+65+i/2*step;
            AbstractWidget widget;
            if(key.equals("Direction")||key.equals("Automatic")){
                var options=key.equals("Direction")?MODES:List.of("false","true");
                widget=new ActionButton(left,top,cell,21,label(get(key)),()->{
                    values.put(key,options.get((options.indexOf(get(key))+1)%options.size()));
                    error="";rebuildWidgets();
                }).hint(hint(key));
            }else{
                var edit=AtlasFormStyle.field(font,left,top,cell,21,field(key));
                edit.setMaxLength(96);edit.setValue(values.get(key));
                if(key.equals("Item"))edit.setHint(fromHand?label("sample"):Component.literal("minecraft:iron_ingot"));
                if(!Set.of("Item","Name","Partner").contains(key))edit.setFilter(s->s.matches("[0-9]{0,19}"));
                edit.setResponder(v->{values.put(key,v);error="";});
                edit.setTooltip(Tooltip.create(hint(key)));
                edit.setEditable(!busy());
                widget=edit;
            }
            controls.put(key,addRenderableWidget(widget));widget.active=!busy();
        }
        int third=(w-12)/3;
        addRenderableWidget(new ActionButton(x,foot,third,23,tr(uncertain?"back":"cancel"),this::onClose)).active=request==null||uncertain;
        addRenderableWidget(new ActionButton(x+third+6,foot,third,23,label(tab<3?"next":"review"),()->{
            tab=(tab+1)%4;error="";rebuildWidgets();
        })).active=!busy();
        addRenderableWidget(new ActionButton(x+2*third+12,foot,w-2*third-12,23,label("save"),this::submit).primary()).active=!busy();
    }

    private void invalid(int group,String message){
        tab=group;error=message;rebuildWidgets();
    }
    private long number(String key){return Long.parseLong(get(key));}
    private void submit(){
        if(busy())return;
        if(get("Name").isEmpty()||get("Item").isEmpty()&&!fromHand){invalid(0,label("identity").getString());return;}
        if(get("Partner").isEmpty()){invalid(3,hint("Partner").getString());return;}
        for(int i=1;i<4;i++)for(String key:GROUPS[i]){
            if(key.equals("Partner"))continue;
            int minimum=Set.of("Target","DispatchFee","DelayMinutes","Sensitivity").contains(key)?0:1;
            long maximum=switch(key){
                case "Target","Maximum","Quota"->1_000_000;
                case "Batch"->4096;case "DelayMinutes"->10080;case "DurationHours"->720;case "Sensitivity"->50;
                default->limit;
            };
            long value;
            try{value=number(key);}catch(NumberFormatException ex){value=-1;}
            if(value<minimum||value>maximum){
                invalid(i,field(key).getString()+" · "+minimum+" – "+(maximum==Long.MAX_VALUE?"∞":maximum));return;
            }
        }
        if(number("Target")>number("Maximum")){invalid(1,label("cap").getString());return;}
        if(get("Direction").equals("BOTH")&&number("Price")>=number("SellPrice")){
            invalid(2,label("spread").getString());return;
        }
        var data=new CompoundTag();
        values.forEach((key,v)->data.putString(key,v.strip()));
        if(fromHand&&get("Item").isEmpty())data.putString("Item","hand");
        data.putString("Editing",Boolean.toString(policy!=null));
        request=parent.savePolicy(policy,data);
        sent=net.minecraft.Util.getMillis();rebuildWidgets();
    }

    @Override public void accept(CompoundTag data){
        if(request==null||!data.hasUUID("Request")||!request.equals(data.getUUID("Request")))return;
        parent.accept(data);request=null;uncertain=false;
        if("ok".equals(data.getString("Result"))){
            parent.afterForm("MASTER_POLICY");minecraft.setScreen(parent);
        }else{error=result(data.getString("Result"));rebuildWidgets();}
    }
    @Override public void tick(){
        if(request!=null&&!uncertain&&CenterPresentation.timedOut(sent,net.minecraft.Util.getMillis())){
            // Keep the receipt id so a late confirmation can still resolve the save.
            uncertain=true;error=text("uncertain");rebuildWidgets();
        }
    }
    @Override public void onClose(){if(request==null||uncertain)minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}

    private Component pricePreview(){
        try{
            var direction=get("Direction");
            var range=com.example.examplemod.cargo.center.MasterCityRates.preview(
                    number("Price"),number("SellPrice"),Math.toIntExact(number("Sensitivity")),direction.equals("BOTH"),limit);
            if(direction.equals("OFF"))return label("OFF");
            var bid=label("bid",range.minBid()+"–"+range.maxBid());
            var ask=label("ask",range.minAsk()+"–"+range.maxAsk());
            if(direction.equals("BOTH"))return Component.empty().append(bid).append("   ·   ").append(ask);
            return direction.equals("IMPORT")?ask:bid;
        }catch(IllegalArgumentException|ArithmeticException invalid){return tr("error.master_policy_invalid");}
    }

    @Override public void render(GuiGraphics g,int mx,int my,float delta){
        background(g,width,height);
        g.drawString(font,fit(title.getString()+" · "+get("Name"),w),x,y+3,TEXT,false);
        Component guide=label("tip"+tab);
        for(var entry:controls.entrySet()){
            var widget=entry.getValue();
            g.drawString(font,fit(field(entry.getKey()).getString(),widget.getWidth()),widget.getX(),widget.getY()-13,MUTED,false);
            if(widget.isFocused()||widget.isMouseOver(mx,my))guide=hint(entry.getKey());
        }
        int ty=y+53+2*step;
        if(tab==2&&ty+20<foot&&error.isBlank()&&!busy()) {
            g.drawString(font,fit(pricePreview().getString(),w),x,ty,TEAL,false);
            ty+=12;
            if(ty+21>=foot&&guide.equals(label("tip2")))guide=label("short_tip");
        }
        var lines=font.split(error.isEmpty()?request==null?guide:tr("sync"):Component.literal(error),w);
        for(int n=0;n<Math.min(lines.size(),Math.max(1,(foot-ty-3)/10));n++)
            g.drawString(font,lines.get(n),x,ty+n*10,error.isEmpty()?BRASS:0xffffa490,false);
        super.render(g,mx,my,delta);
    }
}
