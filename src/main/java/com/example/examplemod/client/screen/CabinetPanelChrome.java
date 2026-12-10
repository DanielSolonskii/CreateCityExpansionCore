package com.example.examplemod.client.screen;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import static com.example.examplemod.client.screen.CityPylonTheme.*;

/** The cabinet uses the same icons, motion and button painter as the city overview. */
public final class CabinetPanelChrome {
    private final SocialHubIcons.HoverMotion motion=new SocialHubIcons.HoverMotion();

    public void header(GuiGraphics g,Font font,int x,int y,int w,int h,String title,String status,boolean delivery){
        motion.beginFrame();
        panel(g,x,y,w,h);
        rounded(g,x+3,y+3,w-6,18,4,DEEP);
        (delivery?Icon.PROJECTS:Icon.SEARCH).draw(g,x+6,y+4,false,0);
        int right=x+w-7-font.width(status);
        g.drawString(font,fit(font,Component.literal(title),right-x-29),x+25,y+8,TEXT,false);
        g.drawString(font,status,right,y+8,BRASS_TEXT,false);
    }

    private void button(GuiGraphics g,Font f,int x,int y,int w,String text,Icon icon,boolean enabled,boolean selected,int mx,int my){
        var bounds=new WorldMapUiLayout.Rect(x,y,w,22);
        SocialHubIcons.paintButton(g,f,bounds,Component.literal(text),icon,motion,bounds.contains(mx,my),enabled,selected,false);
    }

    public void controls(GuiGraphics g,Font f,int x,int y,int w,int page,int total,boolean research,
                         boolean valid,boolean admin,boolean auto,int mx,int my){
        boolean multiple=total+(research?1:0)>1;
        String label=page==0?"Исследование":"Развитие"+(total>1?" "+page+"/"+total:"");
        if(multiple){
            button(g,f,x,y,22,"",Icon.CHAT_BACK,true,false,mx,my);
            button(g,f,x+w-22,y,22,"",Icon.NEXT,true,false,mx,my);
        }
        int inset=multiple?25:0;
        rounded(g,x+inset,y,w-2*inset,22,4,DEEP);
        var text=fit(f,Component.literal(label),w-2*inset-6);
        g.drawString(f,text,x+(w-f.width(text))/2,y+7,BRASS_TEXT,false);
        if(page==0)return;
        button(g,f,x,y+26,w,valid?"Сдать из шкафа":"Проверьте сборку",Icon.CHECK,valid,false,mx,my);
        button(g,f,x,y+52,w,"Автосдача: "+(auto?"вкл":"выкл"),Icon.REFRESH,admin,auto,mx,my);
    }
}
