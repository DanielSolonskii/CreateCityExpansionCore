package com.example.examplemod.client.screen;
import com.example.examplemod.client.CommunityFx;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.*;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;
/** Shared visual rhythm and one geometry for scrolling/clicks. No gameplay or networking policy. */
abstract class CommunityPage extends Screen {
    protected CommunityV2Layout layout;protected int scroll,content;protected double mx,my;protected long changed;protected final Screen parent;
    private record Hit(SocialHubLayout.Rect rect,Runnable action,boolean body){}
    private final List<Hit> hits=new ArrayList<>();private boolean clipped;private Component tooltip;
    protected int reservedBottom(){return 0;}
    protected SocialHubLayout.Rect body(){var r=layout.body();return new SocialHubLayout.Rect(r.x(),r.y(),r.width(),Math.max(1,r.height()-reservedBottom()));}
    protected void clearHits(){hits.clear();tooltip=null;}
    protected void buttonArea(SocialHubLayout.Rect rect,Runnable action){hits.add(new Hit(rect,action,clipped));}
    protected CommunityPage(Screen parent,String title){super(tr(title));this.parent=parent;}
    public static Component tr(String key,Object...args){return Component.translatable("gui.createcityexpansioncore.community2."+key,args);}
    @Override protected void init(){layout=CommunityV2Layout.calculate(width,height,SocialHubScreen.geometry(this));if(changed==0)changed=net.minecraft.Util.getMillis();CommunityFx.load();}
    protected void transition(){scroll=0;changed=net.minecraft.Util.getMillis();CommunityFx.sound("click");}
    private final CommunityUnderline underline = new CommunityUnderline();
    private final SocialHubIcons.HoverMotion hoverMotion = new SocialHubIcons.HoverMotion();
    protected void tabButton(GuiGraphics g, int index, int count, Component label, SocialHubScreen.Section section,
                             Runnable action, boolean enabled, boolean active) {
        tabButton(g, index, count, label, SocialHubIcons.navigationIcon(section), action, enabled, active);
    }

    protected void tabButton(GuiGraphics g, int index, int count, Component label, SocialHubIcons.Icon icon,
                             Runnable action, boolean enabled, boolean active) {
        var tab = layout.tab(index, count);
        var bounds = new WorldMapUiLayout.Rect(tab.x(), tab.y(), tab.width(), tab.height());
        boolean over = enabled && tab.contains(mx, my);
        float hover = hoverMotion.amount(bounds, over);
        if (over || active) rounded(g, tab.x(), tab.y(), tab.width(), tab.height(), 4, active ? 0xff393328 : RAISED);
        var caption = fit(font, label, tab.width() - 34);
        int start = tab.x() + (tab.width() - font.width(caption) - 22) / 2;
        icon.draw(g, start, tab.y() + 5, active || over, hover);
        g.drawString(font, caption, start + 22, tab.y() + 9, active ? ACCENT : over ? TEXT : MUTED, false);
        if (active) underline.draw(g, tab.x() + 8, tab.bottom() - 1, tab.width() - 16);
        else if (enabled) buttonArea(tab, action);
    }

    protected void text(GuiGraphics g,Component text,int x,int y,int width,int color){g.drawString(font,fit(font,text,Math.max(1,width)),x,y,color,false);}
    protected void button(GuiGraphics g,SocialHubLayout.Rect r,Component label,Runnable action,
            boolean enabled,boolean selected) {
        button(g,r,SocialHubIcons.buttonCaption(label),SocialHubIcons.buttonIcon(label),action,enabled,selected);
    }
    protected void button(GuiGraphics g,SocialHubLayout.Rect r,Component label,SocialHubIcons.Icon icon,Runnable action,
            boolean enabled,boolean selected) {
        var bounds = new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height());
        boolean hovered = r.contains(mx,my) && (!clipped || body().contains(mx,my));
        SocialHubIcons.paintButton(g,font,bounds,label,icon,hoverMotion,hovered,enabled,selected,false);
        if(enabled&&action!=null)hits.add(new Hit(r,action,clipped));
    }
    protected void hint(SocialHubLayout.Rect r,Component text){if(r.contains(mx,my)&&(!clipped||body().contains(mx,my)))tooltip=text;}
    protected SocialHubLayout.Rect row(int y,int height){var b=body();content=Math.max(content,y+height);return new SocialHubLayout.Rect(b.x()+4,b.y()+y-scroll,b.width()-8,height);}
    protected void card(GuiGraphics g,SocialHubLayout.Rect r,int accent){rounded(g,r.x(),r.y(),r.width(),r.height(),5,r.contains(mx,my)?RAISED:INSET);g.fill(r.x()+1,r.y()+10,r.x()+3,r.bottom()-10,accent);}
    protected void clip(GuiGraphics g){g.flush();var s=layout.screen(body());g.enableScissor(s.x(),s.y(),s.right(),s.bottom());clipped=true;content=0;}
    protected void unclip(GuiGraphics g) {
        g.flush();
        g.disableScissor();
        clipped = false;
        var viewport = body();
        scroll = Math.clamp(scroll, 0, Math.max(0, content - viewport.height()));
        scrollIndicator(g, viewport, content, scroll);
    }

    static void scrollIndicator(GuiGraphics g, SocialHubLayout.Rect viewport, int total, int offset) {
        if (total <= viewport.height()) return;
        int track = viewport.height();
        int thumb = Math.min(track, Math.max(14, track * track / total));
        int top = viewport.y() + Math.round((track - thumb) * (float) offset / (total - track));
        g.fill(viewport.right() - 2, viewport.y(), viewport.right(), viewport.bottom(), EDGE);
        g.fill(viewport.right() - 2, top, viewport.right(), top + thumb, ACCENT);
    }

    protected abstract void draw(GuiGraphics g,float partial);
    @Override public final void render(GuiGraphics g,int x,int y,float partial){mx=layout.localX(x);my=layout.localY(y);hits.clear();tooltip=null;hoverMotion.beginFrame();if(!SocialHubScreen.embedded(this))g.fill(0,0,width,height,0x99090E10);g.pose().pushPose();g.pose().translate(layout.x(),layout.y(),0);g.pose().scale(layout.scale(),layout.scale(),1);panel(g,0,0,CommunityV2Layout.WIDTH,layout.height());draw(g,partial);float fade=CommunityFx.reduced?0:1-CommunityFx.ease((net.minecraft.Util.getMillis()-changed)/160d);if(fade>0){var r=body();g.fill(r.x(),r.y(),r.right(),r.bottom(),((int)(85*fade)<<24)|(SURFACE&0xffffff));}g.flush();g.pose().popPose();if(tooltip!=null)g.renderTooltip(font,font.split(tooltip,240),x,y);}
    @Override public boolean mouseClicked(double x,double y,int b){if(b!=0)return false;double lx=layout.localX(x),ly=layout.localY(y);for(int i=hits.size()-1;i>=0;i--){var hit=hits.get(i);if(hit.rect.contains(lx,ly)&&(!hit.body||body().contains(lx,ly))){CommunityFx.sound("click");hit.action.run();return true;}}return false;}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){if(body().contains(layout.localX(x),layout.localY(y))){scroll=Math.max(0,scroll-(int)(dy*30));return true;}return false;}
    @Override public void onClose(){if(!SocialHubScreen.back(this))minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
