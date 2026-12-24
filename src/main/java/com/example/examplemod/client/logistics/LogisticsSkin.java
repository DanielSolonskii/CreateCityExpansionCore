package com.example.examplemod.client.logistics;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import com.mojang.blaze3d.platform.InputConstants;
import java.time.Duration;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.FormattedCharSequence;

/** Native dispatch surfaces and controls. All visual motion honors the local presentation preference. */
public final class LogisticsSkin {
    public static final int BG = 0xff141310;
    public static final int SIDEBAR = LogisticsCommunityChrome.SIDEBAR;
    public static final int PANEL = LogisticsCommunityChrome.PANEL;
    public static final int RAISED = LogisticsCommunityChrome.RAISED;
    public static final int EDGE = LogisticsCommunityChrome.EDGE;
    public static final int TEXT = LogisticsCommunityChrome.TEXT;
    public static final int MUTED = LogisticsCommunityChrome.MUTED;
    public static final int ACCENT = LogisticsCommunityChrome.ACCENT;
    public static final int TEAL = 0xffb7d58d, BRASS = ACCENT;
    private LogisticsSkin() {}
    public static Component tr(String key){return Component.translatable("ccec.center."+key);}
    public static String text(String key){return tr(key).getString();}
    public static String name(CompoundTag row){return CenterText.name(row,key->Component.translatable(key).getString());}
    public static String summary(CompoundTag row){return CenterText.summary(row,key->Component.translatable(key).getString());}
    public static String value(String code){return CenterText.value(code,key->Component.translatable(key).getString());}
    public static java.util.List<CenterText.Field> fields(CompoundTag row){return CenterText.fields(row,key->Component.translatable(key).getString());}
    public static String result(String value) {
        return CenterText.result(value, key -> Component.translatable(key).getString());
    }
    public static boolean reducedMotion(){return CommunityFx.reduced||LogisticsTutorial.reducedMotion();}
    /** Custom choice controls share this with buttons so a held Enter cannot confirm the next step. */
    public static boolean claimActivationKey(int key){return ActionButton.ACTIVATION.press(key);}

    public static void background(GuiGraphics g,int width,int height){
        g.fillGradient(0,0,width,height,SIDEBAR,BG);
    }

    /** Shared 44-pixel header. Text stays at native GUI size even in compact windows. */
    public static void header(GuiGraphics g,int x,int y,int w,Component title,Component subtitle,int symbol){
        surface(g,x,y,w,44,PANEL);
        badge(g,x+9,y+9,symbol,ACCENT);
        var font=Minecraft.getInstance().font;
        g.drawString(font,fit(title.getString(),w-56),x+46,y+10,TEXT,false);
        g.drawString(font,fit(subtitle.getString(),w-56),x+46,y+26,MUTED,false);
    }

    public static void surface(GuiGraphics g,int x,int y,int w,int h,int color){
        if (w >= 8 && h >= 8) LogisticsCommunityChrome.badge(g,x,y,w,h,color);
        else if (w > 0 && h > 0) g.fill(x,y,x+w,y+h,color);
    }

    public static String fit(String text,int width){
        if(width<=0||text.isEmpty())return "";
        var font=Minecraft.getInstance().font;
        if(font.width(text)<=width)return text;
        int ellipsis=font.width("…");
        return width<ellipsis?font.plainSubstrByWidth(text,width):font.plainSubstrByWidth(text,width-ellipsis)+"…";
    }

    public static int blend(int from,int to,float amount){
        float t=Float.isFinite(amount)?Math.max(0,Math.min(1,amount)):0;
        int color=0;
        for(int shift=24;shift>=0;shift-=8)color|=((int)(((from>>>shift)&255)*(1-t)+((to>>>shift)&255)*t))<<shift;
        return color;
    }
    /** Caller color is retained for the existing icon API. Cargo artwork supplies its own palette. */
    public static void icon(GuiGraphics g, int x, int y, int index, int color) {
        LogisticsGlyph.of(index).draw(g, x - 1, y - 1, 0);
    }

    public static void badge(GuiGraphics g, int x, int y, int index, int accent) {
        LogisticsCommunityChrome.badge(g, x, y, 26, 26, blend(SIDEBAR, accent, .22f));
        LogisticsGlyph.of(index).draw(g, x + 5, y + 5, 0);
    }
    public static final class ActionButton extends AbstractWidget {
        private static final LogisticsActivationLatch ACTIVATION=new LogisticsActivationLatch();
        private static long latchPolledAt=-1;
        private final Runnable action;
        private final int symbol;
        private LogisticsGlyph decoration;
        private boolean tab;
        private float highlight;
        private long updated, hoverStarted;
        private final LogisticsCommunityChrome.Control chrome = new LogisticsCommunityChrome.Control();
        private long pressedAt;
        private int cachedWidth=-1;
        private boolean primary,selected;
        private Component narration;
        private String cachedLabel="",centerLabel="";
        private List<FormattedCharSequence> labelLines=List.of();
        public ActionButton(int x,int y,int w,int h,Component label,Runnable action){this(x,y,w,h,label,action,-1);}
        public ActionButton(int x,int y,int w,int h,Component label,Runnable action,int symbol){
            super(x,y,w,h,label);this.action=action;this.symbol=symbol;
            setTooltipDelay(Duration.ofMillis(280));
        }
        public ActionButton primary(){primary=true;return this;}
        ActionButton tab(){tab=true;return this;}
        ActionButton tab(LogisticsGlyph icon){decoration=icon;return tab();}

        // Keep the hit box stationary, including for cards drawn by the parent screen.
        float emphasis(boolean over, long now, boolean reduced) {
            long elapsed = updated == 0 ? 0 : Math.clamp(now - updated, 0L, 50L);
            updated = now;
            if (!over) hoverStarted = 0;
            else if (hoverStarted == 0) hoverStarted = now;
            float target = active && over ? 1 : 0;
            highlight = reduced ? target : highlight + (target - highlight) * (1 - (float)Math.exp(-elapsed / 55.0));
            return highlight;
        }
        boolean showHint(long now){return hoverStarted != 0 && now - hoverStarted >= 320;}
        public ActionButton selected(boolean value){selected=value;return this;}
        public ActionButton hint(Component value){setTooltip(Tooltip.create(value));return this;}
        public ActionButton narration(Component value){narration=value;return this;}

        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
            long now=net.minecraft.Util.getMillis();
            if(latchPolledAt!=now){latchPolledAt=now;ACTIVATION.reconcile(ActionButton::physicallyDown);}
            boolean reduced=reducedMotion();
            String label=getMessage().getString();
            LogisticsGlyph artwork=decoration!=null?decoration:symbol>=0?LogisticsGlyph.of(symbol):LogisticsGlyph.forButton(getMessage());
            boolean iconOnly=artwork!=null&&(label.isBlank()||label.length()==1);
            var font=Minecraft.getInstance().font;
            int labelWidth=font.width(label);
            boolean wrapWithIcon = !tab && labelWidth > width-10 && height >= 2*font.lineHeight+5
                    && label.contains(" ");
            boolean glyph=artwork!=null && (iconOnly || width>=52 && (labelWidth<=width-30 || wrapWithIcon));
            boolean pressed=pressedAt!=0&&now-pressedAt<100;
            float hover;
            if (primary || artwork==LogisticsGlyph.REMOVE) {
                hover=chrome.draw(g,getX(),getY(),width,height,active,primary,artwork==LogisticsGlyph.REMOVE,
                        selected,isHoveredOrFocused(),pressed,isFocused(),reduced);
            } else {
                float amount=emphasis(isHoveredOrFocused(),now,reduced);
                hover=reduced?0:amount;
                int base=selected?blend(PANEL,ACCENT,.12f):active?RAISED:SIDEBAR;
                if (!tab || selected || amount>.01f)
                    surface(g,getX(),getY(),width,height,blend(base,ACCENT,amount*(pressed?.25f:.10f)));
                if (selected || active && isFocused() || tab && amount>.01f) {
                    int span=Math.max(1,(int)((width-8)*(selected||isFocused()?1:amount)));
                    int start=getX()+(width-span)/2;
                    g.fill(start,getY()+height-2,start+span,getY()+height,selected||isFocused()?ACCENT:MUTED);
                }
            }
            int color=!active?MUTED:primary?0xfffff6e5:selected?ACCENT:tab&&!isHoveredOrFocused()?MUTED:TEXT;
            int dy=pressed&&!reduced?1:0;
            int textWidth=Math.max(1,width-(glyph?30:10));
            if(!label.equals(cachedLabel)||cachedWidth!=textWidth){
                cachedLabel=label;cachedWidth=textWidth;
                centerLabel=fit(label,textWidth);
                labelLines=font.split(getMessage(),textWidth);
            }
            if(glyph){
                int ix=iconOnly?getX()+(width-16)/2:tab?getX()+(width-labelWidth-21)/2:getX()+5;
                artwork.draw(g,ix,getY()+(height-16)/2+dy,hover);
                if(!iconOnly){
                    int count=Math.min(labelLines.size(),Math.min(2,Math.max(1,(height-5)/font.lineHeight)));
                    int textY=getY()+(height-count*font.lineHeight)/2+dy;
                    if(count==1)g.drawString(font,centerLabel,ix+21,textY,color,false);
                    else for(int i=0;i<count;i++)g.drawString(font,labelLines.get(i),ix+21,textY+i*font.lineHeight,color,false);
                }
            }else g.drawString(font,centerLabel,getX()+(width-font.width(centerLabel))/2,getY()+(height-font.lineHeight)/2+dy,color,false);
        }
        private void activate(){if(active&&visible){pressedAt=net.minecraft.Util.getMillis();action.run();}}
        private static boolean physicallyDown(int key){return InputConstants.isKeyDown(Minecraft.getInstance().getWindow().getWindow(),key);}
        @Override public void onClick(double x,double y){activate();}
        @Override public boolean keyPressed(int key,int scan,int mods){
            if(active&&visible&&isFocused()&&(key==257||key==335||key==32)){
                if(claimActivationKey(key)){playDownSound(Minecraft.getInstance().getSoundManager());activate();}
                return true;
            }
            return super.keyPressed(key,scan,mods);
        }
        @Override public boolean keyReleased(int key,int scan,int mods){return ACTIVATION.release(key)||super.keyReleased(key,scan,mods);}
        @Override protected MutableComponent createNarrationMessage(){return wrapDefaultNarrationMessage(narration==null?getMessage():narration);}
        @Override protected void updateWidgetNarration(NarrationElementOutput out){defaultButtonNarrationText(out);}
    }
}
