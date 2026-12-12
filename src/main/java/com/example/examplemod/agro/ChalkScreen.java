package com.example.examplemod.agro;

import static com.example.examplemod.client.screen.LogisticsCommunityChrome.*;
import java.util.ArrayDeque;
import java.util.Arrays;
import net.minecraft.client.gui.components.Tooltip;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.example.examplemod.agro.ChalkDrawing.*;

final class ChalkScreen extends Screen {
    private static byte[] clipboard;
    private final ArrayDeque<byte[]> undo=new ArrayDeque<>(), redo=new ArrayDeque<>();
    private byte[] beforeStroke;
    private Button back, forward, paste, copy;
    private int copiedTicks;
    private final Save draft;
    private int ox,oy,cell,side,tools,toolWidth,swatch,swatchHeight,buttonHeight;
    private boolean pressing;
    private int last=-1;
    private byte dye=1;

    static void open(ChalkDrawing board) { Minecraft.getInstance().setScreen(new ChalkScreen(board)); }
    private ChalkScreen(ChalkDrawing board) {
        super(Component.translatable("block.createcityexpansioncore.chalkboard"));
        draft=new Save(board.getBlockPos(),board.version(),board.copy());
    }

    protected void init() {
        cell=Math.max(8,Math.min(16,Math.min((height-72)/SIDE,(width-188)/SIDE)));
        side=cell*SIDE;
        toolWidth=width>=side+196?156:140;
        ox=(width-side-toolWidth-16)/2;
        oy=(height-side+8)/2;
        tools=ox+side+16;
        buttonHeight=side>=192?22:18;
        swatch=toolWidth/4;
        swatchHeight=(side-32-3*buttonHeight)/4;
        int y=oy+side-3*buttonHeight-8, w=(toolWidth-4)/2;
        back=action("undo","Ctrl+Z",tools,y,w,()->restore(undo,redo));
        forward=action("redo","Ctrl+Y",tools+w+4,y,w,()->restore(redo,undo));
        y+=buttonHeight+4;
        copy=action("copy","Ctrl+C",tools,y,w,this::copyDrawing);
        paste=action("paste","Ctrl+V",tools+w+4,y,w,()->replace(clipboard));
        y+=buttonHeight+4;
        action("clear",null,tools,y,w,()->replace(new byte[SIZE]));
        action("save",null,tools+w+4,y,w,()->{
            PacketDistributor.sendToServer(draft);
            onClose();
        });
        updateButtons();
    }

    private final class Tool extends Button {
        private final Control motion=new Control();
        private final String key;

        Tool(String key,int x,int y,int w,Runnable run) {
            super(x,y,w,buttonHeight,Component.translatable("chalkboard."+key),b->run.run(),DEFAULT_NARRATION);
            this.key=key;
        }

        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial) {
            boolean save=key.equals("save"), clear=key.equals("clear");
            motion.draw(g,getX(),getY(),width,height,active,save,clear,false,
                    isHovered(),isHovered() && pressing,isFocused(),false);
            int tint=!active?0xff818e93:clear?0xffffac9a:save?0xfffff6e5:TEXT;
            g.drawString(font,getMessage(),getX()+(width-font.width(getMessage()))/2,
                    getY()+(height-font.lineHeight+1)/2,tint,false);
        }
    }

    private Button action(String key,String shortcut,int x,int y,int w,Runnable run) {
        Button button=new Tool(key,x,y,w,run);
        if (shortcut!=null) button.setTooltip(Tooltip.create(Component.literal(shortcut)));
        return addRenderableWidget(button);
    }

    private void updateButtons() {
        back.active=!undo.isEmpty();
        forward.active=!redo.isEmpty();
        paste.active=clipboard!=null;
    }

    private void copyDrawing() {
        clipboard=draft.data().clone();
        copy.setMessage(Component.translatable("chalkboard.copied"));
        copiedTicks=25;
        updateButtons();
    }

    public void tick() {
        if (copiedTicks>0 && --copiedTicks==0) copy.setMessage(Component.translatable("chalkboard.copy"));
    }

    private void remember(byte[] previous) {
        if (undo.size()==100) undo.removeFirst();
        undo.addLast(previous);
        redo.clear();
        updateButtons();
    }

    private void replace(byte[] pixels) {
        if (pixels==null || Arrays.equals(pixels,draft.data())) return;
        remember(draft.data().clone());
        System.arraycopy(pixels,0,draft.data(),0,SIZE);
    }

    private void restore(ArrayDeque<byte[]> from,ArrayDeque<byte[]> to) {
        if (from.isEmpty()) return;
        to.addLast(draft.data().clone());
        System.arraycopy(from.removeLast(),0,draft.data(),0,SIZE);
        updateButtons();
    }

    public boolean keyPressed(int key,int scan,int mods) {
        if (hasControlDown()) {
            switch (key) {
                case GLFW.GLFW_KEY_C -> copyDrawing();
                case GLFW.GLFW_KEY_V -> replace(clipboard);
                case GLFW.GLFW_KEY_Z -> {
                    if (hasShiftDown()) restore(redo,undo);
                    else restore(undo,redo);
                }
                case GLFW.GLFW_KEY_Y -> restore(redo,undo);
                default -> { return super.keyPressed(key,scan,mods); }
            }
            last=-1;
            return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    public boolean isPauseScreen() { return false; }

    private int palette(double x,double y) {
        x-=tools;
        y-=oy+17;
        return x>=0 && x<toolWidth && y>=0 && y<swatchHeight*4 ? (int)y/swatchHeight*4+(int)x/swatch : -1;
    }
    private int point(double x,double y) {
        x-=ox;
        y-=oy;
        return x>=0 && y>=0 && x<side && y<side ? (int)y/cell*SIDE+(int)x/cell : -1;
    }
    public void render(GuiGraphics g,int x,int y,float partial) {
        super.render(g,x,y,partial);
        int over=palette(x,y);
        if(over>=0) g.renderTooltip(font,Component.translatable("color.minecraft."+DyeColor.byId(over).getName()),x,y);
    }
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial) {
        super.renderBackground(g,x,y,partial);
        int left=ox-12,top=oy-35,right=tools+toolWidth+12;
        g.fill(0,0,width,height,0x65070d10);
        panel(g,left,top,right-left,side+62,PANEL);
        badge(g,left+5,top+5,right-left-10,20,RAISED);
        // Slanted chalk stick and a short stroke in the map accent colour.
        for(int i=0;i<8;i++) g.fill(ox+2+i,top+17-i,ox+5+i,top+20-i,TEXT);
        g.fill(ox+6,top+19,ox+14,top+20,ACCENT);
        g.drawString(font,title,ox+20,top+11,TEXT,false);
        String size=SIDE+" × "+SIDE;
        g.drawString(font,size,right-13-font.width(size),top+11,ACCENT,false);
        panel(g,ox-5,oy-5,side+10,side+10,SIDEBAR);
        g.fill(ox,oy,ox+side,oy+side,0xff1c302d);
        int hover=point(x,y);
        for(int i=0;i<SIZE;i++) {
            int px=ox+i%SIDE*cell,py=oy+i/SIDE*cell;
            if(draft.data()[i]!=0) g.fill(px,py,px+cell,py+cell,color(draft.data()[i]));
        }
        for(int i=1;i<SIDE;i++) {
            int grid=i%4==0?0x3c9bb9ae:0x199bb9ae;
            g.fill(ox+i*cell,oy,ox+i*cell+1,oy+side,grid);
            g.fill(ox,oy+i*cell,ox+side,oy+i*cell+1,grid);
        }
        if(hover>=0) {
            int px=ox+hover%SIDE*cell,py=oy+hover/SIDE*cell;
            g.renderOutline(px,py,cell,cell,0xff0e1619);
            g.renderOutline(px+1,py+1,cell-2,cell-2,0xffffe2ae);
        }
        int over=palette(x,y);
        badge(g,tools,oy,toolWidth,15,SIDEBAR);
        badge(g,tools+3,oy+3,10,9,color(dye));
        var name=Component.translatable("color.minecraft."+DyeColor.byId(dye-1).getName());
        g.drawString(font,name,tools+18,oy+4,TEXT,false);
        for(int i=0;i<16;i++) {
            int px=tools+i%4*swatch,py=oy+17+i/4*swatchHeight;
            boolean chosen=i+1==dye;
            badge(g,px,py,swatch-1,swatchHeight-1,chosen?ACCENT:i==over?TEXT:SIDEBAR);
            badge(g,px+2,py+2,swatch-5,swatchHeight-5,color(i+1));
            if(chosen) {
                int cx=px+swatch/2-1,cy=py+swatchHeight/2-1;
                for(int j=0;j<7;j++) {
                    int v=cy+2-Math.abs(j-2);
                    g.fill(cx+j-4,v-1,cx+j-1,v+2,0xff111a1c);
                    g.fill(cx+j-3,v,cx+j-2,v+1,0xffffffff);
                }
            }
        }
        g.drawString(font,Component.translatable("chalkboard.hint"),ox,oy+side+11,MUTED,false);
        if(hover>=0) {
            String pos=(hover%SIDE+1)+", "+(hover/SIDE+1);
            g.drawString(font,pos,right-12-font.width(pos),oy+side+11,ACCENT,false);
        }
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        pressing=false;
        last=-1;
        return super.mouseReleased(x,y,button);
    }
    public boolean mouseClicked(double x,double y,int button) {
        last=-1;
        int pick=palette(x,y);
        if (pick>=0 && button==0) { dye=(byte)(pick+1); return true; }
        if (button<=1 && point(x,y)>=0) { beforeStroke=draft.data().clone(); paint(point(x,y),button); return true; }
        pressing=super.mouseClicked(x,y,button);
        return pressing;
    }
    public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if (button<=1 && last>=0) { paint(point(x,y),button); return true; }
        return super.mouseDragged(x,y,button,dx,dy);
    }
    private void paint(int target,int button) {
        if(target<0) { last=-1; return; }
        if(last<0) last=target;
        int x=last%SIDE,y=last/SIDE,dx=target%SIDE-x,dy=target/SIDE-y;
        int steps=Math.max(1,Math.max(Math.abs(dx),Math.abs(dy)));
        for(int i=0;i<=steps;i++)
            draft.data()[(y+Math.round((float)dy*i/steps))*SIDE+x+Math.round((float)dx*i/steps)]=button==1?0:dye;
        if (beforeStroke!=null && !Arrays.equals(beforeStroke,draft.data())) {
            remember(beforeStroke);
            beforeStroke=null;
        }
        last=target;
    }
}
