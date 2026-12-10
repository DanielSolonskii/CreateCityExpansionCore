package com.example.examplemod.client.screen;

import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.personnel.GrowthNetwork;
import net.minecraft.client.gui.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import static com.example.examplemod.client.screen.CityPylonTheme.*;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;

final class GrowthPanel {
    private final SocialHubIcons.HoverMotion motion=new SocialHubIcons.HoverMotion();
    private static final int LEFT=200, PITCH=35;
    private int scroll,material,visible,visibleRows,left,top,bottom,width;
    private String selected="";
    private long next;
    private CompoundTag card=new CompoundTag();
    private static String key(CompoundTag c){return c.getString("kind")+":"+c.getString("id");}
    private static void label(GuiGraphics g,Font f,String s,int x,int y,int w,int color){
        g.drawString(f,fit(f,Component.literal(s),Math.max(1,w)),x,y,color,false);
    }
    private void button(GuiGraphics g,Font f,Icon icon,String s,int x,int y,int w,boolean enabled,int mx,int my){
        var bounds=new WorldMapUiLayout.Rect(x,y,w,22);
        SocialHubIcons.paintButton(g,f,bounds,Component.literal(s),icon,motion,bounds.contains(mx,my),enabled,false,false);
    }
    void render(GuiGraphics g,Font f,CityPylonMenu menu,int x,int y,int w,int end,int mx,int my){
        if(net.minecraft.Util.getMillis()>=next){
            next=net.minecraft.Util.getMillis()+1500;GrowthNetwork.request(menu,"view","");
        }
        motion.beginFrame();
        var data=menu.growth;
        int level=data.getInt("level");
        end-=11;
        left=x;top=y+27;width=w;bottom=end;
        if(level==0 || level>=3){
            label(g,f,level==0?"Загрузка…":"Уровень III  ·  Максимальный уровень  ·  "+data.getInt("limit")+" участков",x,y+8,w,BRASS_TEXT);
            card=new CompoundTag();return;
        }
        label(g,f,"Уровень "+level+" → "+(level+1)+"    ·    Участки "+data.getInt("limit")+" → "+data.getInt("next")
                +"    ·    Выбрано "+data.getInt("count")+"/"+data.getInt("need"),x,y,w,BRASS_TEXT);
        label(g,f,data.getInt("advanced")>0?"★ Тир II или исследование со II уровня · требуется "+data.getInt("advanced"):
                "Выберите производство и сдавайте продукцию через шкаф специалиста",x,y+13,w,MUTED);
        var cards=data.getList("cards",10);
        visible=Math.max(1,(end-top-21)/PITCH);
        scroll=Math.clamp(scroll,0,Math.max(0,cards.size()-visible));
        card=cards.getCompound(0);
        for(int i=0;i<cards.size();i++)if(key(cards.getCompound(i)).equals(selected))card=cards.getCompound(i);
        selected=key(card);
        for(int i=0;i<visible && scroll+i<cards.size();i++){
            var c=cards.getCompound(scroll+i);
            int t=top+i*PITCH;
            boolean hover=mx>=x && mx<x+LEFT && my>=t && my<t+33;
            rounded(g,x,t,LEFT-5,33,4,c==card?BRASS_TEXT:hover?GREEN:LINE);
            rounded(g,x+1,t+1,LEFT-7,31,3,c==card?0xff393328:hover?0xff2b373b:DEEP);
            if(c.getBoolean("active"))g.fill(x+4,t+29,x+4+(LEFT-13)*c.getInt("progress")/100,t+31,GREEN);
            if(!c.getString("icon").isBlank())g.renderItem(BuiltInRegistries.ITEM.get(ResourceLocation.parse(c.getString("icon"))).getDefaultInstance(),x+4,t+8);
            var pos=BlockPos.of(c.getLong("pos"));
            String title=(c.getBoolean("advanced")?"★ ":"")+c.getString("title");
            label(g,f,title,x+24,t+5,125,c.getBoolean("active")?GREEN:TEXT);
            label(g,f,c.getInt("progress")+"%",x+155,t+5,38,BRASS_TEXT);
            String reason=c.getString("reason");
            label(g,f,reason.isEmpty()?(c.getBoolean("active")?"✓ ":"")+pos.toShortString()+" · T"+c.getInt("tier"):reason,x+24,t+18,168,reason.isEmpty()?MUTED:0xffe2a38d);
        }
        if(cards.size()>visible){
            int h=visible*PITCH;
            g.fill(x+LEFT-4,top,x+LEFT-2,top+h,0xff435257);
            int sy=top+h*scroll/cards.size();
            g.fill(x+LEFT-4,sy,x+LEFT-2,sy+Math.max(4,h*visible/cards.size()),BRASS_TEXT);
        }
        int r=x+LEFT+5,rw=w-LEFT-5;
        rounded(g,r,top,rw,end-top-52,5,LINE);
        rounded(g,r+1,top+1,rw-2,end-top-54,4,DEEP);
        r+=6;rw-=12;
        Icon.PROJECTS.draw(g,r,top+2,false,0);
        label(g,f,card.getString("title")+" · "+card.getString("profession"),r+20,top+6,rw-48,TEXT);
        var rows=card.getList("rows",10);
        boolean weighted=rows.getCompound(0).getInt("weight")>0;
        int progress=card.getInt("progress");
        String percent=progress+"%";
        g.drawString(f,percent,r+rw-f.width(percent),top+6,GREEN,false);
        g.fill(r,top+20,r+rw,top+23,LINE);
        g.fill(r,top+20,r+rw*progress/100,top+23,GREEN);
        String caption=rows.isEmpty()?card.getString("reason"):"Осталось сдать в шкаф";
        if(weighted){
            var target=rows.getCompound(0);
            caption="Любая смесь · ещё "+(target.getInt("need")-target.getInt("used"))+" оч.";
        }
        label(g,f,caption,r,top+29,rw,MUTED);
        visibleRows=Math.max(1,(end-top-97)/18);
        material=Math.clamp(material,0,Math.max(0,rows.size()-visibleRows));
        for(int i=0;i<visibleRows && i+material<rows.size();i++){
            var row=rows.getCompound(material+i);
            var stack=BuiltInRegistries.ITEM.get(ResourceLocation.parse(row.getString("item"))).getDefaultInstance();
            int t=top+42+i*18;
            g.renderItem(stack,r,t);
            int unit=Math.max(1,row.getInt("weight"));
            String amount=weighted?"+"+unit+" оч./шт.":Integer.toString(row.getInt("need")-row.getInt("used"));
            int tw=f.width(amount);
            label(g,f,(row.contains("label")?row.getString("label"):stack.getHoverName().getString()),r+19,t+4,rw-tw-30,TEXT);
            g.drawString(f,amount,r+rw-5-tw,t+4,GREEN,false);
        }
        if(rows.size()>visibleRows)g.fill(r+rw-2,top+42,r+rw,top+42+18*visibleRows,0xff435257);
        if(rows.size()>visibleRows)g.fill(r+rw-2,top+42+18*visibleRows*material/rows.size(),r+rw,top+42+18*visibleRows*(material+visibleRows)/rows.size(),BRASS_TEXT);
        if(rows.size()==1 && end-top>=160){
            var row=rows.getCompound(0);
            int need=row.getInt("need"),used=row.getInt("used");
            g.fill(r,top+66,r+rw,top+67,0xff425159);
            label(g,f,"Сдано",r,top+76,rw,MUTED);
            String total=used+" / "+need;
            g.drawString(f,total,r+rw-f.width(total),top+76,TEXT,false);
            if(!weighted){
                int size=BuiltInRegistries.ITEM.get(ResourceLocation.parse(row.getString("item"))).getDefaultInstance().getMaxStackSize();
                int rest=need-used;
                label(g,f,"Остаток в стаках",r,top+93,rw,MUTED);
                String stacks=(rest/size)+(rest%size==0?"":" + "+rest%size+" шт.");
                g.drawString(f,stacks,r+rw-f.width(stacks),top+93,TEXT,false);
            }
        }
        r-=6;rw+=12;
        boolean active=card.getBoolean("active");
        button(g,f,active?Icon.CLOSE:Icon.CHECK,active?"Отменить":"Выбрать",r,end-48,rw/2-2,data.getBoolean("admin") && (active || card.getString("reason").isEmpty()),mx,my);
        button(g,f,Icon.SEARCH,"На карте",r+rw/2+2,end-48,rw/2-2,card.getInt("tier")>0,mx,my);
        label(g,f,data.getBoolean("owner")?"Сданное сохраняется при отмене":"Завершает основатель",x,end-15,LEFT,MUTED);
        button(g,f,Icon.NEXT,"Повысить уровень",r,end-22,rw,data.getBoolean("owner") && data.getBoolean("ready"),mx,my);
    }
    boolean scroll(CityPylonMenu menu,double x,double delta){
        int n=(int)Math.signum(delta);
        if(x<left+LEFT)scroll=Math.clamp(scroll-n,0,Math.max(0,menu.growth.getList("cards",10).size()-visible));
        else material=Math.clamp(material-n,0,Math.max(0,card.getList("rows",10).size()-visibleRows));
        return true;
    }
    boolean click(CityPylonScreen root,double x,double y){
        var menu=root.getMenu();
        if(card.isEmpty() || x<left || x>=left+width || y<top || y>=bottom)return true;
        if(x<left+LEFT){
            int i=(int)(y-top)/PITCH;
            var cards=menu.growth.getList("cards",10);
            if(i<visible && i+scroll<cards.size()){selected=key(cards.getCompound(i+scroll));material=0;}
        }else if(y>=bottom-22 && menu.growth.getBoolean("ready") && menu.growth.getBoolean("owner")){
            GrowthNetwork.request(menu,"finish","");
        }else if(y>=bottom-48 && y<bottom-26){
            if(x>=left+(width+LEFT+5)/2){
                if(card.getInt("tier")>0){
                    root.getMapPanel().centerOn(BlockPos.of(card.getLong("pos")));
                    net.minecraft.client.Minecraft.getInstance().setScreen(new PolishedWorldMapScreen(root));
                }
            }else if(menu.growth.getBoolean("admin")){
                if(card.getBoolean("active"))GrowthNetwork.request(menu,"cancel",card.getString("kind"));
                else if(card.getString("reason").isEmpty())GrowthNetwork.request(menu,"select",card.getString("id"));
            }
        }
        return true;
    }
}
