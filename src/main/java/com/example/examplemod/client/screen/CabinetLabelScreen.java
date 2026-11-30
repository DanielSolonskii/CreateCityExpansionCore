package com.example.examplemod.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;
import java.util.function.Consumer;
import static com.example.examplemod.client.screen.WorldMapChrome.*;

public final class CabinetLabelScreen extends Screen {
    private final String profession, original;
    private final int limit;
    private final Consumer<String> save;
    private EditBox input;
    private int left,top,panelWidth;

    public CabinetLabelScreen(String profession,String original,int limit,Consumer<String> save) {
        super(Component.literal(switch(profession){
            case "Инженер" -> "Имя инженера";
            case "Ботаник" -> "Имя ботаника";
            case "Животновод" -> "Имя животновода";
            case "Повар" -> "Имя повара";
            case "Оружейник" -> "Имя оружейника";
            default -> "Имя NPC";
        }));
        this.profession=profession;
        this.original=original;
        this.limit=limit;
        this.save=save;
    }

    @Override protected void init() {
        panelWidth=Math.min(248,width-12);
        left=(width-panelWidth)/2;
        top=(height-108)/2;
        String value=input==null?original:input.getValue();
        input=new EditBox(font,left+20,top+46,panelWidth-40,16,title);
        input.setBordered(false);
        input.setTextColor(TEXT);
        input.setMaxLength(limit);
        input.setHint(Component.literal(profession));
        input.setValue(value);
        addRenderableWidget(input);
        setInitialFocus(input);

        int half=(panelWidth-30)/2;
        action(left+12,half,"По профессии",false,()->submit(""));
        action(left+18+half,panelWidth-30-half,"Сохранить",true,()->submit(input.getValue()));
    }
    private void action(int x,int w,String label,boolean primary,Runnable action) {
        addRenderableWidget(new Button(x,top+76,w,21,Component.literal(label),button->action.run(),narration->narration.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial) {
                control(g,new WorldMapUiLayout.Rect(getX(),getY(),getWidth(),getHeight()),isFocused(),isHoveredOrFocused(),active,primary);
                if(isFocused())g.hLine(getX()+6,getX()+getWidth()-7,getY()+getHeight()-3,ACCENT);
                g.drawCenteredString(font,getMessage(),getX()+getWidth()/2,getY()+7,TEXT);
            }
        });
    }
    private void submit(String label) {
        save.accept(label);
        onClose();
    }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if(input.isFocused() && (key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER)){
            submit(input.getValue());return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) {
        g.fill(0,0,width,height,0xa012191c);
        panel(g,left,top,panelWidth,108);
        rounded(g,left+12,top+9,23,22,4,INSET);
        g.renderItem((switch (profession) { case "Ботаник" -> Items.OAK_SAPLING; case "Животновод" -> Items.MILK_BUCKET; case "Повар" -> Items.BREAD; case "Оружейник" -> Items.IRON_HELMET; default -> Items.IRON_PICKAXE; }).getDefaultInstance(),left+16,top+12);
        g.drawString(font,title,left+43,top+16,TEXT,false);
        rounded(g,left+12,top+38,panelWidth-24,25,4,input.isFocused()?ACCENT:EDGE);
        rounded(g,left+13,top+39,panelWidth-26,23,3,INSET);
    }
    @Override public boolean isPauseScreen(){ return false; }
}
