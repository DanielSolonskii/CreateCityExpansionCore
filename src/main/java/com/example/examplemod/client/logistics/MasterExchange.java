package com.example.examplemod.client.logistics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import java.util.*;

import static com.example.examplemod.client.logistics.LogisticsSkin.*;
import static com.example.examplemod.client.logistics.MarketChart.label;

/** A page of the freight desk, sharing its request id, delta cache and confirmation flow. */
final class MasterExchange {
    private final LogisticsCenterScreen parent;
    private final boolean admin,settings;
    private boolean volume;
    private int x,w,y,bottom,listW,start,visible,step;
    private CompoundTag state,instrument;
    private ActionButton instrumentAction;
    private MarketChart chart;
    private List<CompoundTag> goods;
    private Component hover;
    private final List<String> facts=new ArrayList<>();

    MasterExchange(LogisticsCenterScreen parent,boolean admin,boolean settings) {
        this.parent=parent;this.admin=admin;this.settings=settings;
    }

    private ActionButton button(int left,int top,int width,int h,Component name,Runnable action) {
        var b=new ActionButton(left,top,width,h,name,action);
        parent.exchangeWidget(b);
        return b;
    }
    void init(CompoundTag snapshot) {
        instrumentAction=null;
        state=snapshot;instrument=state.getCompound("Instrument");
        w=Math.min(parent.width-24,814);x=(parent.width-w)/2;
        y=Math.max(8,(parent.height-486)/2+8);
        bottom=Math.min(parent.height-13,y+460);
        parent.exchangeWidget(new ActionButton(x,y,25,22,Component.empty(),parent::onClose,18).hint(tr("back")));
        if(settings){config();return;}
        int gap=6,bw=Math.min(110,(w-128)/2);
        button(x+w-2*bw-gap,y,bw,22,label(admin?"journal":"orders"),
                ()->{if(admin)parent.exchangePage("ARCHIVE");else parent.exchangeContract(null);});
        var action=button(x+w-bw,y,bw,22,label(admin?"config":"shop"),()->{
            if(admin)parent.exchangePage("MARKET_CONFIG");
            else Minecraft.getInstance().setScreen(new MasterStoreScreen(parent));
        });
        if(!admin){
            action.hint(label("shop_hint"));
        }
        chart=new MarketChart(instrument,volume);
        goods=state.getList("Rows",10).stream().map(t->(CompoundTag)t).toList();
        listW=Math.min(234,Math.max(83,w*28/100));
        int left=x+listW+8,right=w-listW-8;
        int top=y+32,end=bottom-32;
        visible=Math.max(1,(end-top-25)/(parent.height<300?26:34));
        step=Math.min(44,(end-top-25)/visible);
        start=Math.clamp(start,0,Math.max(0,goods.size()-visible));
        for(int i=start;i<Math.min(goods.size(),start+visible);i++){
            var item=goods.get(i);
            UUID id=item.getUUID("Id");
            boolean current=instrument.hasUUID("Id")&&instrument.getUUID("Id").equals(id);
            String key=item.getString("Direction");
            var hint=Component.literal(item.getString("Name")+" · ").append(label(key));
            if(item.contains("Bid")&&!key.equals("OFF")){
                if(!key.equals("IMPORT"))hint.append("\n").append(label("bid",item.getLong("Bid")));
                if(!key.equals("EXPORT"))hint.append("\n").append(label("ask",item.getLong("Ask")));
            }
            button(x,top+(i-start)*step,listW,step-3,Component.literal(item.getString("Name")),()->parent.exchangeItem(id))
                    .selected(current).hint(hint);
        }
        if(goods.size()>visible){
            int half=(listW-4)/2;
            button(x,end-22,half,20,Component.literal("‹"),()->shift(-visible)).active=start>0;
            button(x+listW-half,end-22,half,20,Component.literal("›"),()->shift(visible)).active=start+visible<goods.size();
        }
        int tab=(right-4)/2;
        button(left,top,tab,21,label("price"),()->setVolume(false)).tab(LogisticsGlyph.MARKET).selected(!volume).hint(label("hint"));
        button(left+right-tab,top,tab,21,label(tab<120?"volumes":"balance"),()->setVolume(true)).tab(LogisticsGlyph.LEDGER).selected(volume).hint(label("balance_hint"));
        if(admin){
            button(x,bottom-24,listW,23,label("new"),()->parent.exchangeEditor(false)).primary().active=state.contains("Held");
            instrumentAction=button(left,bottom-24,right,23,label("edit"),()->{
                if(canUseInstrument())parent.exchangeEditor(true);
            });
        }else{
            boolean contract=instrument.hasUUID("Contract")&&state.getBoolean("Enabled");
            instrumentAction=button(left,bottom-24,right,23,contract?label("deliver",instrument.getInt("Remaining"),instrument.getLong("ContractPrice")):label("orders"),
                    ()->{if(canUseInstrument())parent.exchangeContract(contract?instrument.getUUID("Contract"):null);}).primary().hint(label("terms"));
        }
        instrumentAction.active=canUseInstrument();
    }

    private boolean canUseInstrument(){return parent.exchangeReady()&&(!admin||state.contains("SelectedRow"));}

    private void config(){
        facts.clear();
        facts.add(state.getBoolean("Bound")?state.getString("CityName")+" · "+state.getString("WarehouseName"):label("bind_tip").getString());
        facts.add(state.contains("Counter")?state.getString("Store")+" · "+LogisticsCenterScreen.address(state.getCompound("Address")):label("point_tip").getString());
        facts.add(label("money",state.getLong("Budget"),state.getLong("Daily")).getString());
        facts.add(label("goods",state.getInt("Count")).getString());
        facts.add(label(state.getBoolean("Enabled")?"running":"paused").getString());
        facts.add(label("run_tip").getString());
        String[] actions={"MASTER_BIND","MASTER_STOREFRONT","MASTER_BUDGET","","MASTER_TOGGLE","MASTER_RUN"};
        String[] keys={"bind","point","budget","items",state.getBoolean("Enabled")?"pause":"enable","run"};
        step=(bottom-y-43)/3;
        int col=(w-8)/2;
        for(int i=0;i<6;i++){
            int index=i;
            var form=FreightDesk.form(state,actions[i]);
            boolean edit=i==3;
            var widget=button(x+i%2*(col+8)+4,y+34+i/2*step,col-8,Math.min(26,step-20),
                    label(keys[i]),()->{if(edit)parent.exchangePage("MARKET_BOARD");else if(form!=null)parent.openForm(form);});
            widget.active=edit||form!=null;
            if(i<2)widget.active&=!state.getCompound("Choices").getList(i==0?"MasterWarehouses":"Counters",10).isEmpty();
            if(i==5)widget.active&=state.getBoolean("Enabled");
            widget.hint(Component.literal(facts.get(index)).append("\n").append(label("setup"+i)));
        }
    }

    private void shift(int count){
        if(settings)return;
        int next=Math.clamp(start+count,0,Math.max(0,goods.size()-visible));
        if(start!=next){start=next;parent.exchangeRefresh();}
    }
    boolean scroll(double amount){shift(amount<0?2:-2);return true;}
    private void setVolume(boolean value){volume=value;parent.exchangeRefresh();}

    void draw(GuiGraphics g,int mx,int my,String result,boolean pending) {
        if(instrumentAction!=null)instrumentAction.active=canUseInstrument();
        var font=Minecraft.getInstance().font;
        hover=null;
        boolean live=state.getBoolean("Enabled");
        int bw=Math.min(110,(w-128)/2);
        int room=settings?w-35:w-2*bw-48;
        int title=x+34;
        String head=label(settings?"config_title":w<400?"short":admin?"admin":"title").getString();
        g.drawString(font,fit(head,room),title,y+7,TEXT,false);
        if(room>font.width(head)+66)g.drawString(font,fit(label(live?"running":"paused").getString(),room-font.width(head)-8),
                title+font.width(head)+8,y+7,live?TEAL:BRASS,false);
        if(settings){
            int col=(w-8)/2;
            for(int i=0;i<6;i++){
                int left=x+i%2*(col+8),top=y+30+i/2*step;
                surface(g,left,top,col,step-4,PANEL);
                int ty=top+Math.min(26,step-20)+7;
                var fact=i==0&&state.contains("Reason")?value(state.getString("Reason")):facts.get(i);
                var lines=font.split(Component.literal(fact),col-14);
                for(int n=0;n<Math.min(lines.size(),Math.max(1,(top+step-ty-4)/10));n++)
                    g.drawString(font,lines.get(n),left+7,ty+n*10,i==2?TEAL:MUTED,false);
            }
        }else{
            int left=x+listW+8,right=w-listW-8;
            int top=y+58,h=bottom-top-32;
            surface(g,left,top,right,h,PANEL);
            if(!instrument.isEmpty()){
                String name=instrument.getString("Name");
                g.drawString(font,fit(name,right-18),left+9,top+8,TEXT,false);
                if(right>font.width(name)+94){
                    String icon=label(instrument.getString("Direction")).getString();
                    if(font.width(icon)<right-font.width(name)-23)
                        g.drawString(font,icon,left+right-font.width(icon)-9,top+8,MUTED,false);
                }
                int details=admin&&h>=115&&instrument.contains("Stock")?16:0;
                hover=chart.render(g,font,left+9,top+24,right-18,h-29-details,mx,my,live);
                if(details>0){
                    var caption=label("figures",instrument.getInt("Stock"),instrument.getInt("Inbound"),instrument.getInt("Target"),
                            instrument.getInt("Used"),instrument.getInt("Quota"));
                    g.drawString(font,fit(caption.getString(),right-18),left+9,top+h-15,MUTED,false);
                    if(my>=top+h-18&&my<=top+h&&mx>=left&&mx<=left+right)hover=caption;
                }
            }else{
                g.drawWordWrap(font,pending?tr("loading"):label(admin?"start":"empty"),left+10,top+12,right-20,BRASS);
            }
            if(!admin)g.drawString(font,fit(label(live?"running":"paused").getString(),listW),x+2,bottom-17,live?TEAL:BRASS,false);
        }
        String info=!result.isEmpty()?result:pending?text("sync"):settings?label("setup_hint").getString():
                admin?label("reserve",state.getLong("Budget")).getString():label("terms").getString();
        if(admin&&!settings&&result.isEmpty()&&!pending&&instrument.contains("Signal")){
            String signal=instrument.getString("Signal");
            var message=signal.equals("open")?label("order_rate",instrument.getInt("Remaining"),instrument.getLong("ContractPrice")):label(signal);
            info=message.getString()+"   ·   "+info;
        }
        g.drawString(font,fit(info,w),x,bottom+1,MUTED,false);
        if(my>=bottom&&mx>=x&&mx<=x+w&&font.width(info)>w)hover=Component.literal(info);
    }

    void tooltip(GuiGraphics g,int mx,int my){
        if(hover!=null){
            var font=Minecraft.getInstance().font;
            g.renderTooltip(font,font.split(hover,Math.min(w-8,235)),mx,my);
        }
    }
}
