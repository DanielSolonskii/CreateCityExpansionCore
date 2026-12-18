package com.example.examplemod.client.screen;

import com.example.examplemod.projectboard.BoardExchange;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.example.examplemod.client.screen.ProjectChrome.*;
import static com.example.examplemod.client.screen.WorldMapChrome.*;

public final class BoardExchangeScreen extends Screen {
    private final Screen parent;
    private ListTag rows=new ListTag();
    private UUID pending;
    private long sent;
    private int tab,page,size,total,x,y,w,h;
    private String status="";
    private static Component tr(String key,Object... values){
        return Component.translatable("board.ccec.exchange."+key,values);
    }

    public BoardExchangeScreen(Screen parent){
        super(tr("title"));
        this.parent=parent;
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override protected void init(){
        w=Math.min(width-16,586);
        size=Math.clamp((height-129)/41,1,8);
        h=115+Math.min(size,4)*41;
        x=(width-w)/2;
        y=(height-h)/2;
        request(tab,page,null);
    }
    private void request(int next,int index,CompoundTag job){
        pending=UUID.randomUUID();
        tab=next;
        page=index;
        sent=Util.getMillis();
        rows=new ListTag();
        status="loading";
        controls();
        PacketDistributor.sendToServer(new BoardExchange.Query(pending,tab,page,size,
                job==null?null:job.getUUID("Site"),job==null?null:job.getUUID("Id")));
    }
    @Override public void tick(){
        if(pending!=null && Util.getMillis()-sent>3500){
            pending=null;
            status="retry";
            controls();
        }
    }
    public static void receive(BoardExchange.Reply reply){
        if(!(Minecraft.getInstance().screen instanceof BoardExchangeScreen screen)
                || !reply.nonce().equals(screen.pending))return;
        screen.pending=null;
        var data=reply.data();
        screen.tab=data.getInt("Tab");
        screen.rows=data.getList("Rows",10);
        screen.total=data.getInt("Total");
        screen.h=115+Math.min(screen.size,Math.max(4,screen.rows.size()))*41;
        screen.y=(screen.height-screen.h)/2;
        screen.status=data.getString("Result");
        if(screen.rows.isEmpty() && screen.page>0)screen.request(screen.tab,0,null);
        else screen.controls();
    }
    private CommunityButton button(int dx,int dy,int width,Component text,Runnable run,boolean primary,boolean activeTab){
        var b=addRenderableWidget(new Control(x+dx,y+dy,width,text,run,primary,activeTab));
        b.active=pending==null;
        return b;
    }
    private void controls(){
        clearWidgets();
        button(w-88,9,78,tr("refresh"),()->request(tab,page,null),false,false);
        int part=(w-20)/3;
        for(int i=0;i<3;i++){
            int t=i;
            button(10+i*part,35,part-2,tr("tab"+i),()->request(t,0,null),false,tab==i);
        }
        for(int i=0;i<rows.size();i++){
            var row=rows.getCompound(i);
            int top=79+41*i;
            var pos=BlockPos.of(row.getLong("Pos"));
            var dim=ResourceLocation.parse(row.getString("Dimension"));
            button(w-76,top,60,tr("map"),()->PolishedWorldMapScreen.showCommunityBoard(dim,pos),false,false)
                    .setTooltip(Tooltip.create(Component.literal(pos.toShortString()+" · "+dim)));
            if(tab==1){
                boolean own=row.getBoolean("Managed"),travel=row.getBoolean("Travel");
                var claim=button(w-145,top,65,tr(own?"owner":travel?"at_site":"claim"),()->request(1,0,row),true,false);
                claim.active=!own && !travel;
                claim.setTooltip(Tooltip.create(tr(own?"own":travel?"travel":"claim_hint")));
            }
        }
        button(10,h-31,72,tr("back"),this::onClose,false,false).active=true;
        button(w-130,h-31,30,Component.literal("‹"),()->request(tab,page-1,null),false,false).active=pending==null && page>0;
        button(w-40,h-31,30,Component.literal("›"),()->request(tab,page+1,null),false,false).active=pending==null && (page+1)*size<total;
    }
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        renderBackground(g,mx,my,dt);
        frame(g,x,y,w,h);
        g.drawString(font,fit(font,title.copy().append(pending==null?"  ·  "+total:""),w-112),x+13,y+15,GOLD,false);
        var hint=tr(status.isEmpty()?"hint"+tab:status);
        g.drawString(font,fit(font,hint,w-24),x+12,y+58,status.isEmpty()?SOFT:GOLD,false);
        Component hover=null;
        if(my>=y+56 && my<=y+68)hover=hint;
        if(rows.isEmpty() && pending==null)g.drawCenteredString(font,fit(font,tr("empty"+tab),w-22),width/2,y+81,SOFT);
        for(int i=0;i<rows.size();i++){
            var row=rows.getCompound(i);
            int top=y+70+41*i;
            boolean over=mx>=x+10 && mx<x+w-10 && my>=top && my<top+37;
            rounded(g,x+10,top,w-20,37,3,over?CommunityStyle.RAISED:DARK);
            g.fill(x+11,top+4,x+13,top+33,tab==0?MINT:GOLD);
            int left=x+19,space=w-(tab==1?169:100);
            String city=row.getString("City");
            if(city.isBlank())city=tr("server").getString();
            String where=city+" · "+row.getString("Project")+" · "+row.getString("Stage");
            String name=row.getString("Title");
            if(tab==0){
                var item=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(row.getString("Item"))));
                g.renderItem(item,left,top+10);
                left+=22;
                space-=22;
                name=item.getHoverName().getString()+" × "+row.getInt("Remaining");
            }
            String price=tr(tab==0?"unit":"pay",row.getLong("Price")).getString();
            if(tab==2)price+=" · "+tr(row.getString("Status")).getString();
            g.drawString(font,fit(font,Component.literal(name),space),left,top+4,PAPER,false);
            g.drawString(font,fit(font,Component.literal(where),space),left,top+15,SOFT,false);
            g.drawString(font,fit(font,Component.literal(price),space),left,top+26,MINT,false);
            if(over && mx<left+space)hover=Component.literal(name+"\n"+where+"\n"+price);
        }
        g.drawCenteredString(font,(page+1)+" / "+Math.max(1,(total+size-1)/size),x+w-70,y+h-26,PAPER);
        // Screen.render would draw the dim background again over the finished board.
        for(var widget:renderables)widget.render(g,mx,my,dt);
        if(hover!=null)g.renderComponentTooltip(font,java.util.List.of(hover),mx,my);
    }
}
