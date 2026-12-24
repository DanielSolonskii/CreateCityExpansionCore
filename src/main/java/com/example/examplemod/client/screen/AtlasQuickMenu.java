package com.example.examplemod.client.screen;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;

/** One transient menu for point actions, display preferences and layer presets. */
final class AtlasQuickMenu {
    private record Choice(Component text, SocialHubIcons.Icon icon, Runnable action) {}
    private final List<Choice> choices=new ArrayList<>();
    private final int anchorX,anchorY;
    private final Component title;
    private int focus=-1,offset;

    AtlasQuickMenu(int x,int y,Component heading) {
        anchorX=x;
        anchorY=y;
        title=heading;
    }

    void add(Component label,SocialHubIcons.Icon icon,Runnable action) {
        choices.add(new Choice(label,icon,action));
    }

    private int count(int h) { return Math.min(choices.size(),Math.max(1,(h-40)/22)); }
    private Rect bounds(int w,int h) {
        int width=Math.min(w-8,222),height=count(h)*22+30;
        return new Rect(Math.clamp(anchorX,4,Math.max(4,w-width-4)),Math.clamp(anchorY,4,Math.max(4,h-height-4)),width,height);
    }
    private Rect row(Rect b,int i) { return new Rect(b.x()+5,b.y()+23+22*i,b.width()-10,20); }

    void render(GuiGraphics g,Font f,int w,int h,int mx,int my) {
        var b=bounds(w,h);
        WorldMapChrome.rounded(g,b.x()+2,b.y()+3,b.width(),b.height(),5,0x77000000);
        panel(g,b.x(),b.y(),b.width(),b.height());
        g.drawString(f,WorldMapChrome.fit(f,title,b.width()-26),b.x()+9,b.y()+8,ACCENT,false);
        g.drawString(f,"×",b.right()-15,b.y()+8,MUTED,false);
        int n=count(h);
        offset=Math.clamp(offset,0,choices.size()-n);
        for(int i=0;i<n;i++) {
            Choice choice=choices.get(offset+i);
            var r=row(b,i);
            boolean hot=r.contains(mx,my)||focus==offset+i;
            control(g,r,false,hot,true,false);
            choice.icon.draw(g,r.x()+4,r.y()+2,hot,0);
            g.drawString(f,WorldMapChrome.fit(f,choice.text,r.width()-29),r.x()+24,r.y()+6,hot?ACCENT:TEXT,false);
        }
        if(n<choices.size())g.fill(b.right()-4,b.y()+23+offset*22*n/choices.size(),
                b.right()-2,b.y()+23+(offset+n)*22*n/choices.size(),ACCENT);
    }
    Runnable click(int w,int h,double x,double y) {
        var b=bounds(w,h);
        for(int i=0;i<count(h);i++) if(row(b,i).contains(x,y) && offset+i<choices.size())return choices.get(offset+i).action;
        return null;
    }
    void scroll(double delta,int h) {
        offset=Math.clamp(offset+(delta>0?-1:1),0,choices.size()-count(h));
        focus=-1;
    }
    Runnable key(int code,int h,boolean reverse) {
        if(code==GLFW.GLFW_KEY_UP || code==GLFW.GLFW_KEY_DOWN || code==GLFW.GLFW_KEY_TAB) {
            boolean up=code==GLFW.GLFW_KEY_UP || code==GLFW.GLFW_KEY_TAB && reverse;
            focus=Math.floorMod((focus<0 && up?0:focus)+(up?-1:1),choices.size());
            offset=Math.clamp(offset,Math.max(0,focus-count(h)+1),focus);
            net.minecraft.client.Minecraft.getInstance().getNarrator().sayNow(choices.get(focus).text);
        }
        return focus>=0 && (code==GLFW.GLFW_KEY_ENTER || code==GLFW.GLFW_KEY_KP_ENTER || code==GLFW.GLFW_KEY_SPACE)
                ?choices.get(focus).action:null;
    }
}
