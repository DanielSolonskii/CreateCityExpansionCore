package com.example.examplemod.personnel;

import com.example.examplemod.client.screen.CommunityPalette;
import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import java.util.*;
import org.joml.Vector3f;

/** Preview and world use the same posed geometry, including attachment visibility. */
final class PersonnelScreen extends Screen {
    private static final int BG=CommunityPalette.INSET, PANEL=CommunityPalette.SURFACE;
    private static final int EDGE=CommunityPalette.EDGE, TEXT=CommunityPalette.TEXT;
    private static final int MUTED=CommunityPalette.MUTED, GOLD=CommunityPalette.ACCENT;
    private static final int[] AXIS={0xffef857e,0xff83cd9f,0xff8fbafd};
    private final StaffNpc npc;
    private final boolean off;
    private final CompoundTag pose,style,offsets;
    private String job,model,bone="",tab;
    private boolean tracking,confirm,dragging,orbiting,translate;
    private int facing,x,y,w,h,split,listOffset,axis=-1,hoverAxis=-1;
    private float orbit=155,zoom=1;
    private boolean topView;
    private Button cameraButton;
    private double startX,startY,startAngle;
    private double hoverPhase,grabPhase;
    private int[] initial;
    private long previewStart,pausedAt,lastFrame;
    private boolean pickingCenter;
    private Boolean heldLoopMode;
    private boolean previewLoop(){return heldLoopMode!=null?heldLoopMode:tab.equals("Физика");}
    private String cameraBone="";
    private StaffModel framedModel;
    private Set<String> framedHidden=Set.of();
    private Map<String,String> framedMounts=Map.of();
    private Set<StaffModel> framedWear=Set.of();
    private final Vector3f frameMin=new Vector3f(),frameMax=new Vector3f();
    private long previewNow(){return pausedAt==0?System.nanoTime():pausedAt;}
    private void togglePause(){
        long now=System.nanoTime();
        if(pausedAt==0){heldLoopMode=previewLoop();pausedAt=Math.max(previewStart,lastFrame==0?now:lastFrame);}
        else{previewStart+=now-pausedAt;pausedAt=0;lastFrame=now;}
        refresh();
    }
    private final StaffChainPhysics previewPhysics=new StaffChainPhysics();
    private StaffScene.Picker picker;
    private StaffScene.Picker dragFrame;
    private String previewHit="";
    private int rowCount;
    private StaffModel shown;
    private int shownClips;
    private enum Choice {
        ACCESSORY("Поиск аксессуара","Назад"), MODEL("Поиск модели","По умолчанию"), POSE("Поиск позы","Выкл"), ANIMATION("Поиск анимации","Выкл"),
        COSTUME("Поиск костюма","По умолчанию"), SKIN("Поиск скина","Исходный"), WEAR("Поиск украшения","Снять все"), MATERIAL("Поиск материала","Назад"), CHAIN("Поиск цепочки","Назад"), ROOT("Выберите основание","Назад"), TIP("Выберите кончик","Назад"),
        PART("Какую часть привязать?","Назад"), ANCHOR("К какой кости?","Отвязать");
        final String hint, reset;
        Choice(String hint,String reset){this.hint=hint;this.reset=reset;}
    }
    private Choice choice;
    private String costumeGroup="";
    private String materialPack="";
    private String fitPack="",fitSlot="";
    private int fitMode;
    private boolean pickingFit;
    private boolean fitHandles(){return tab.equals("Посадка") && choice==null && !pickingFit && !pickingCenter;}
    private StaffScene.Picker wearPick;
    private final StaffWearOutline wearOutline=new StaffWearOutline();
    private final StaffWearOutline accessoryOutline=new StaffWearOutline(true);
    private final StaffWearMenu layerMenu=new StaffWearMenu();
    private int lastMenuX,lastMenuY;
    private String layerKey;
    private final Map<String,String> hiddenPreviewWear=new LinkedHashMap<>();
    private boolean layerAlt;
    private int layerX,layerY;
    private boolean altLayers(){return layerAlt || hasAltDown();}
    private StaffScene.Worn wearUnderHandle;
    private boolean canPickWear(){
        return npc!=null && choice==null && !selectingOnModel() && (fitHandles() || tab.equals("Образ") || tab.equals("Поза"));
    }
    static String wearName(String pack){return pack.substring(pack.lastIndexOf('/')+1).replaceFirst("^attached_","");}
    private void selectWear(StaffScene.Worn worn){
        fitPack=worn.pack();fitSlot=worn.slot();wearPick=null;layerKey=null;layerMenu.close();
        changeTab("Посадка");
    }
    private String fitKey(){return StaffWearFit.key(StaffAttachment.key(fitPack),fitSlot);}
    private int attachmentRevision;
    private StaffModel materialModel(){return materialPack.isEmpty()?shown:PersonnelClient.wearable(materialPack);}
    private int wornCount(){return (int)style.getAllKeys().stream().filter(k->k.startsWith(StaffAttachment.PREFIX)).count();}
    private static boolean skinGroup(com.google.gson.JsonObject options){
        String target=null;
        int variants=0;
        for(var entry:options.entrySet()){
            var effect=entry.getValue().getAsJsonObject();
            if(effect.isEmpty())continue;
            if(!"texture".equals(StaffModel.string(effect,"field","")))return false;
            String part=StaffModel.string(effect,"target","");
            if(target!=null && !target.equals(part))return false;
            target=part;variants++;
        }
        return variants>1;
    }
    private int materialIndex;
    private boolean paletteUpper;
    private EditBox sampleField;
    private Button sampleButton;
    private final StaffColorLoupe loupe=new StaffColorLoupe();
    private int sampleX=-1,sampleY;
    private int framebufferX(double x){
        var window=minecraft.getWindow();
        return Math.clamp((int)Math.floor(x*window.getGuiScale()),0,window.getWidth()-1);
    }
    private int framebufferY(double y){
        var window=minecraft.getWindow();
        return Math.clamp(window.getHeight()-1-(int)Math.floor(y*window.getGuiScale()),0,window.getHeight()-1);
    }
    private void applySample(int rgb){
        sampleField.setValue(String.format(Locale.ROOT,"%06X",rgb));
        cancelColorSample();
    }
    private void cancelColorSample(){
        sampleField=null;sampleX=-1;loupe.clear();
        if(sampleButton!=null)sampleButton.setMessage(Component.literal("Пипетка"));
    }
    private String mountSource="",chainRoot="",pendingRoot="";
    private final String originalName;
    private String draftName;
    private EditBox searchBox;
    private final List<Button> resultButtons=new ArrayList<>();
    private int pageIndex,pageCount;
    private String selectedAccessory="";
    private StaffScene.Picker modelAccessoryPick;
    private boolean emptyResults;
    private com.google.gson.JsonObject catalog;
    private final CompoundTag quotas;
    private MerchantEditor merchantEditor;
    PersonnelScreen(StaffNpc npc,boolean off) {this(npc,off,new CompoundTag());}
    PersonnelScreen(StaffNpc npc,boolean off,CompoundTag quotas) {
        super(Component.literal("Управление персоналом"));
        this.npc=npc; this.off=off; this.quotas=quotas;
        var state=npc==null?new CompoundTag():npc.settings();
        if(npc==null){
            var held=Minecraft.getInstance().player.getItemInHand(off?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND);
            job=Terminal.profession(held);model=Terminal.model(held);
            var catalogModels=PersonnelClient.jobs.getAsJsonObject(job);
            if(catalogModels!=null && !catalogModels.has(model))model="";
        }else{job=state.getString("profession");model=state.getString("model");}
        originalName=npc!=null && npc.hasCustomName()?npc.getCustomName().getString():"";
        draftName=originalName;
        tracking=state.getBoolean("tracking");
        pose=state.getCompound("pose"); style=state.getCompound("style");offsets=state.getCompound("offsets"); facing=npc==null?0:Math.round(npc.getYRot());
        tab=npc==null?"Профессия":"Поза";previewStart=previewNow();
        if (npc != null && Merchant.JOB.equals(job)) merchantEditor = new MerchantEditor(this, state);
    }
    private StaffModel asset(){return PersonnelClient.model(job,model);}
    private final class Control extends Button {
        final boolean selected;
        boolean quotaFull;
        String accessoryId;
        Control(int xx,int yy,int ww,String label,boolean active,Runnable run) {
            super(xx,yy,ww,18,Component.literal(label),b->run.run(),DEFAULT_NARRATION); selected=active;
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float pt) {
            int l=getX(),t=getY();
            int edge=accessoryId!=null && accessoryId.equals(selectedAccessory)?StaffWearOutline.HOVER:
                    quotaFull?0xffa46459:selected || isHoveredOrFocused()?GOLD:EDGE;
            surface(g,l,t,width,height,edge);
            surface(g,l+1,t+1,width-2,height-2,selected?CommunityPalette.SELECTED:isHoveredOrFocused()?CommunityPalette.RAISED:PANEL);
            if(selected || isFocused())g.fill(l+1,t+4,l+3,t+height-4,selected?GOLD:MUTED);
            String full=getMessage().getString();g.drawString(font,font.plainSubstrByWidth(full,width-9),l+5,t+5,quotaFull?0xffffac9a:selected?0xffffdfad:TEXT,false);
            if(isHovered() && font.width(full)>width-9)g.renderTooltip(font,getMessage(),mx,my);
        }
    }
    private void button(int l,int t,int width,String label,boolean selected,Runnable action) {
        addRenderableWidget(new Control(l,t,width,label,selected,action));
    }
    private final class ModelTile extends Button {
        private final String key;
        private final CompoundTag neutralPose=new CompoundTag();
        private final CompoundTag previewStyle;
        private final boolean modelTile, animationTile;
        private final net.minecraft.client.gui.components.Tooltip fullName;
        private long hoverStart;
        private StaffChainPhysics hoverPhysics;
        private StaffModel thumbnail;
        private StaffScene scene;
        private Vector3f costumeMin,costumeMax;

        ModelTile(int left,int top,int size,String key,String label){
            super(left,top,size,size,Component.literal(label),button->selectKey(key),DEFAULT_NARRATION);
            this.key=key;
            modelTile=choice==Choice.MODEL;
            animationTile=choice==Choice.ANIMATION;
            previewStyle=modelTile?new CompoundTag():style.copy();
            if(animationTile){
                previewStyle.putString("$clip",key);
                previewStyle.putString("$playback","loop");
            }else if(choice==Choice.WEAR){
                previewStyle.remove("$clip");
                previewStyle.putString(StaffAttachment.key(key),key);
                active=PersonnelClient.wearable(key)!=null && (style.contains(StaffAttachment.key(key)) || wornCount()<StaffAttachment.LIMIT);
            }else if(choice==Choice.COSTUME || choice==Choice.SKIN){
                previewStyle.remove("$clip");
                previewStyle.putString(costumeGroup,key);
            }else if(choice==Choice.POSE){
                previewStyle.remove("$clip");
                previewStyle.putString("$pose",key);
            }
            fullName=net.minecraft.client.gui.components.Tooltip.create(getMessage());
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial){
            int left=getX(),top=getY(),caption=top+height-16;
            setTooltip(!animationTile || my>=caption || isFocused()?fullName:null);
            boolean selected=choice==Choice.WEAR?style.contains(StaffAttachment.key(key)):key.equals(modelTile && model.isEmpty()?PersonnelClient.defaultName(job):selectedKey());
            surface(g,left,top,width,height,selected?GOLD:isHoveredOrFocused()?MUTED:EDGE);
            surface(g,left+1,top+1,width-2,height-2,isHoveredOrFocused()?PANEL:BG);
            var asset=modelTile?PersonnelClient.catalogModel(job,key):shown;
            boolean playing=animationTile && isHovered();
            long now=System.nanoTime();
            if(playing && hoverStart==0)hoverStart=now;
            if(asset!=thumbnail || playing || hoverStart!=0){
                thumbnail=asset;
                scene=asset==null?null:new StaffScene(asset,previewStyle,playing?(now-hoverStart)/1e9f:0);
                if(scene!=null && !modelTile)scene.offsets=offsets;
                if(scene!=null && (choice==Choice.COSTUME || choice==Choice.SKIN || choice==Choice.WEAR)){
                    costumeMin=new Vector3f();costumeMax=new Vector3f();
                    thumbnail.measure(scene,costumeMin,costumeMax);
                }
            }
            if(playing && thumbnail!=null && scene.hasPhysics()){
                if(hoverPhysics==null)hoverPhysics=new StaffChainPhysics();
                scene.physics=hoverPhysics;scene.clock=(now-hoverStart)/1e9;
            }
            if(!playing){hoverStart=0;hoverPhysics=null;}
            if(thumbnail!=null){
                g.enableScissor(left+2,top+2,left+width-2,caption);
                var stack=g.pose();stack.pushPose();
                stack.translate(left+width/2f,(top+caption+2)/2f,80);
                float scale=Math.min((width-8)/112f,(caption-top-6)/120f);
                stack.scale(scale,scale,scale);
                if(costumeMin!=null)thumbnail.preview(stack,155,costumeMin,costumeMax,null);
                else thumbnail.preview(stack,155);
                Lighting.setupForEntityInInventory();
                thumbnail.draw(stack,minecraft.renderBuffers().bufferSource(),0xf000f0,modelTile?neutralPose:pose,0,0,scene);
                minecraft.renderBuffers().bufferSource().endBatch();stack.popPose();
                Lighting.setupFor3DItems();g.disableScissor();
            }else g.drawCenteredString(font,"…",left+width/2,(top+caption)/2-4,MUTED);
            g.fill(left+2,caption,left+width-2,top+height-2,selected?CommunityPalette.SELECTED:PANEL);
            String label=getMessage().getString();
            int source=label.indexOf(" · ");
            if(!modelTile && source>=0)label=label.substring(0,source);
            String name=label.substring(label.lastIndexOf('/')+1).strip();
            g.drawCenteredString(font,font.plainSubstrByWidth(name,width-6),left+width/2,caption+3,selected?0xffffdfad:TEXT);
        }
    }
    private static final String[] PHYSICS_LABELS={"Жёсткость","Тяжесть","Предел изгиба"};
    private String physicsPack="";
    private StaffModel physicsModel(){return physicsPack.isEmpty()?shown:PersonnelClient.wearable(physicsPack);}
    private String physicsPrefix(){
        return physicsPack.isEmpty()?StaffPhysicsEditor.PREFIX:StaffScene.wearPhysicsPrefix(StaffAttachment.key(physicsPack));
    }
    private StaffPhysicsEditor.Rig physicsRig(){
        return physicsModel().physicsEditor.resolve(physicsPack.isEmpty()?style:StaffScene.wearPhysicsStyle(style,physicsPrefix()));
    }
    private String wearableBranch(String bone){
        var asset=physicsModel();
        for(String id=bone;id!=null;id=asset.parents.get(id))if(asset.wearableRoots.contains(id))return id;
        return "";
    }
    private boolean editablePath(List<String> path){
        if(path.isEmpty())return false;
        if(physicsPack.isEmpty())return true;
        String root=wearableBranch(path.getFirst());
        return !root.isEmpty() && root.equals(wearableBranch(path.getLast()));
    }
    private String chainLabel(StaffPhysicsEditor.Chain chain){
        String root=physicsModel().bones.getOrDefault(chain.root(),chain.root()),tip=physicsModel().bones.getOrDefault(chain.tip(),chain.tip());
        return chain.bones().size()==1?root:root+" → "+tip;
    }
    private void addPhysicsSlider(int left,int top,int width,StaffPhysicsEditor.Chain chain,int index){
        int max=index==2?85:200;
        float initial=switch(index){case 0->chain.stiffness();case 1->chain.gravity();default->chain.angle();};
        addRenderableWidget(new AbstractSliderButton(left,top,width,18,Component.empty(),initial/max){
            {updateMessage();}
            private int amount(){return (int)Math.round(value*max);}
            @Override protected void updateMessage(){
                setMessage(Component.literal(PHYSICS_LABELS[index]+" · "+amount()+(index==2?"°":"")));
            }
            @Override protected void applyValue(){
                var current=physicsRig().chains().get(chain.root());
                if(current!=null)style.putString(physicsPrefix()+chain.root(),current.with(index,amount()).encode());
            }
        });
    }
    private void addSpeedSlider(int left,int top,int width){
        int steps=StaffMotion.speedSteps(style);
        addRenderableWidget(new AbstractSliderButton(left,top,width,18,speedLabel(steps),
                (double)(steps-1)/(StaffMotion.MAX_SPEED-1)){
            private int speed(){return 1+(int)Math.round(value*(StaffMotion.MAX_SPEED-1));}
            @Override protected void updateMessage(){setMessage(speedLabel(speed()));}
            @Override protected void applyValue(){
                int selected=speed();
                if(selected!=StaffMotion.speedSteps(style)){
                    style.putString("$speed",Integer.toString(selected));
                    previewStart=previewNow();
                }
            }
        });
    }
    private static Component speedLabel(int steps){
        String factor=java.math.BigDecimal.valueOf(steps*25L,2).stripTrailingZeros().toPlainString().replace('.',',');
        return Component.literal("Скорость · "+factor+"×");
    }
    private static void surface(GuiGraphics g,int x,int y,int w,int h,int color){
        g.fill(x+2,y,x+w-2,y+h,color);g.fill(x,y+2,x+w,y+h-2,color);
        g.fill(x+1,y+1,x+w-1,y+h-1,color);
    }
    private void refresh(){rebuildWidgets();}
    private void changeTab(String next){cancelColorSample();if(pausedAt==0)heldLoopMode=null;pickingCenter=false;pickingFit=false;choice=null;if(!next.equals("Физика"))physicsPack="";tab=next;listOffset=0;confirm=false;refresh();}
    private void openChoices(Choice next){
        selectedAccessory="";modelAccessoryPick=null;
        pickingCenter=false;choice=next;searchBox=null;pageIndex=0;refresh();
    }
    private void closeChoices(){choice=null;searchBox=null;refresh();}
    private String selectedKey(){
        return switch(choice){case MODEL->model;case POSE->style.getString("$pose");case ANIMATION->style.getString("$clip");
            case COSTUME,SKIN->style.getString(costumeGroup);case WEAR->wornCount()==0?"":"*";
            case MATERIAL->Integer.toString(materialIndex);case CHAIN->chainRoot;case ROOT,TIP,ACCESSORY->"";case PART->mountSource;case ANCHOR->style.getString(StaffScene.MOUNT+mountSource);};
    }
    private void selectKey(String key){
        if(choice==Choice.ACCESSORY){
            if(key.isEmpty()){closeChoices();return;}
            boolean hidden=new StaffScene(shown,style,0).hidden.contains(key);
            style.putString("@"+key,hidden?"show":"hide");
            updateResults();return;
        }
        if(choice==Choice.WEAR){
            if(key.isEmpty())hiddenPreviewWear.clear();
            else hiddenPreviewWear.remove(key);
            if(key.isEmpty()){
                for(String k:List.copyOf(style.getAllKeys()))if(k.startsWith(StaffAttachment.PREFIX))style.remove(k);
            }else if(style.contains(StaffAttachment.key(key)))style.remove(StaffAttachment.key(key));
            else if(wornCount()<StaffAttachment.LIMIT)style.putString(StaffAttachment.key(key),key);
            closeChoices();return;
        }
        if(choice==Choice.COSTUME || choice==Choice.SKIN){
            if(key.isEmpty())style.remove(costumeGroup);
            else style.putString(costumeGroup,key);
            closeChoices();return;
        }
        if(choice==Choice.MATERIAL){
            if(!key.isEmpty())materialIndex=Integer.parseInt(key);
            closeChoices();return;
        }
        if(choice==Choice.CHAIN || choice==Choice.ROOT || choice==Choice.TIP){
            if(key.isEmpty()){closeChoices();return;}
            if(choice==Choice.ROOT){pendingRoot=key;openChoices(Choice.TIP);return;}
            if(choice==Choice.TIP){
                var path=physicsModel().physicsEditor.path(pendingRoot,key);
                if(!editablePath(path) || !StaffPhysicsEditor.available(physicsRig().chains().values(),path))return;
                var chain=new StaffPhysicsEditor.Chain(path,"",45,28,45);
                style.putString(physicsPrefix()+pendingRoot,chain.encode());
                chainRoot=pendingRoot;
            }else chainRoot=key;
            closeChoices();return;
        }
        if(choice==Choice.PART){
            if(key.isEmpty()){closeChoices();return;}
            mountSource=key;openChoices(Choice.ANCHOR);return;
        }
        if(choice==Choice.ANCHOR){
            if(key.isEmpty())style.remove(StaffScene.MOUNT+mountSource);
            else style.putString(StaffScene.MOUNT+mountSource,key);
            closeChoices();return;
        }
        if(choice==Choice.MODEL){
            if(!model.equals(key)){
                hiddenPreviewWear.clear();
                model=key;bone="";cameraBone="";pickingCenter=false;
                for(var tag:List.of(offsets,style,pose))for(String k:List.copyOf(tag.getAllKeys()))tag.remove(k);
            }
        }else style.putString(choice==Choice.POSE?"$pose":"$clip",key);
        previewStart=previewNow();
        closeChoices();
    }
    private static String modelCaption(String key,String fallback){
        String folder=key.substring(key.lastIndexOf('/')+1);
        if(key.startsWith("builtin/"))return net.minecraft.network.chat.Component.translatableWithFallback("personnel.createcityexpansioncore.model."+folder,fallback).getString();
        if(!folder.startsWith("model_") || !folder.endsWith(")"))return fallback;
        int depth=1;
        for(int i=folder.length()-2;i>="model_".length();i--){
            char c=folder.charAt(i);
            if(c==')')depth++;
            if(c=='(' && --depth==0){
                String caption=folder.substring(i+1,folder.length()-1).strip();
                return caption.isEmpty()?fallback:caption;
            }
        }
        return fallback;
    }
    private void initChoices(int side,int sw){
        String query=searchBox==null?"":searchBox.getValue();
        resultButtons.clear();
        button(side,y+54,23,"‹",false,()->{if(choice==Choice.ANCHOR)openChoices(Choice.PART);else if(choice==Choice.TIP)openChoices(Choice.ROOT);else closeChoices();});
        searchBox=new EditBox(font,side+28,y+54,sw-28,18,Component.literal(choice.hint));
        searchBox.setHint(Component.literal(choice.hint));
        searchBox.setMaxLength(160);
        searchBox.setValue(query);
        addRenderableWidget(searchBox);
        button(side,y+h-24,sw-56,choice.reset,selectedKey().isEmpty(),()->selectKey(""));
        searchBox.setResponder(value->{pageIndex=0;updateResults();});
        updateResults();setFocused(searchBox);
    }
    private void updateResults(){updateResults("");}
    private void updateResults(String reveal){
        for(var row:resultButtons)removeWidget(row);
        resultButtons.clear();
        String query=searchBox.getValue().strip().toLowerCase(Locale.ROOT);
        Map<String,String> labels=new LinkedHashMap<>();
        boolean chains=choice==Choice.CHAIN || choice==Choice.ROOT || choice==Choice.TIP;
        boolean binding=choice==Choice.ACCESSORY || choice==Choice.MATERIAL || chains || choice==Choice.PART || choice==Choice.ANCHOR;
        StaffScene appearance=null;
        if(choice==Choice.ACCESSORY){
            appearance=new StaffScene(shown,style,0);
            labels.putAll(shown.accessories);
        }else if(choice==Choice.MATERIAL){
            var source=materialModel();
            if(source!=null)for(int index:source.usedMaterials)labels.put(Integer.toString(index),source.materials.get(index).name());
        }else if(chains){
            var rig=physicsRig();
            var source=physicsModel();
            if(choice==Choice.CHAIN){
                rig.chains().forEach((id,c)->{if(editablePath(c.bones()))labels.put(id,chainLabel(c)+" · "+source.displayPaths.getOrDefault(id,id));});
            }else source.displayPaths.forEach((id,path)->{
                var bones=choice==Choice.ROOT?List.of(id):physicsModel().physicsEditor.path(pendingRoot,id);
                if(editablePath(bones) && StaffPhysicsEditor.available(rig.chains().values(),bones))labels.put(id,source.bones.get(id)+" · "+path);
            });
        }else if(binding){
            var scene=new StaffScene(shown,style,0);
            shown.displayPaths.forEach((id,path)->{
                if(choice==Choice.ANCHOR && !shown.canAttach(mountSource,id,scene.mounts))return;
                String name=shown.bones.get(id),target=scene.mounts.get(id);
                String link=choice==Choice.PART && target!=null?" → "+shown.bones.get(target):"";
                labels.put(id,name+link+" · "+path);
            });
        }else if(choice==Choice.WEAR){
            for(String key:PersonnelClient.attachmentFiles.keySet())if(StaffAttachment.available(job,key))
                labels.put(key,key.substring(key.lastIndexOf('/')+1+"attached_".length()));
        }else if(choice==Choice.COSTUME || choice==Choice.SKIN){
            var costumes=shown.controls.getAsJsonObject(costumeGroup);
            if(costumes!=null)for(String key:costumes.keySet())labels.put(key,key);
        }else if(choice==Choice.MODEL){
            var models=PersonnelClient.jobs.getAsJsonObject(job);
            if(models!=null)for(String key:models.keySet())labels.put(key,modelCaption(key,key));
        }else shown.clips.forEach((key,clip)->{
            if((choice==Choice.POSE)==(clip.length()<=0))labels.put(key,shown.clipLabels.getOrDefault(key,key));
        });
        var matches=labels.entrySet().stream().filter(e->e.getValue().toLowerCase(Locale.ROOT).contains(query)
                        || choice==Choice.MODEL && e.getKey().toLowerCase(Locale.ROOT).contains(query))
                .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER)).toList();
        int side=split+8,sw=x+w-8-side;
        int available=h-103,gap=4;
        int tileSize=Math.max(1,Math.min((sw-gap)/2,available>=116?(available-gap)/2:available));
        int capacity=binding?Math.max(1,available/21):2*Math.max(1,(available+gap)/(tileSize+gap));
        pageCount=Math.max(1,Math.ceilDiv(matches.size(),capacity));
        if(!reveal.isEmpty()){
            for(int i=0;i<matches.size();i++)if(matches.get(i).getKey().equals(reveal)){
                pageIndex=i/capacity;
                break;
            }
        }
        pageIndex=Math.clamp(pageIndex,0,pageCount-1);
        emptyResults=matches.isEmpty();
        int start=pageIndex*capacity;
        for(int i=start;i<Math.min(start+capacity,matches.size());i++){
            var entry=matches.get(i);
            int slot=i-start;
            if(binding){
                String key=entry.getKey(),label=entry.getValue();
                boolean selected=key.equals(selectedKey());
                if(appearance!=null){
                    selected=!appearance.hidden.contains(key);
                    label+=selected?" · вкл":" · выкл";
                    for(String parent=shown.parents.get(key);selected && parent!=null;parent=shown.parents.get(parent)){
                        if(appearance.hidden.contains(parent)){label+=" · родитель скрыт";break;}
                    }
                }
                var row=new Control(side,y+77+slot*21,sw,label,selected,()->selectKey(key));
                if(choice==Choice.ACCESSORY)row.accessoryId=key;
                resultButtons.add(addRenderableWidget(row));continue;
            }
            int left=side+(sw-2*tileSize-gap)/2+(slot%2)*(tileSize+gap);
            resultButtons.add(addRenderableWidget(new ModelTile(left,y+77+(slot/2)*(tileSize+gap),tileSize,entry.getKey(),entry.getValue())));
        }
        for(int direction:new int[]{-1,1}){
            int page=pageIndex+direction;
            var arrow=new Control(side+sw+(direction<0?-52:-25),y+h-24,25,direction<0?"‹":"›",false,()->{
                pageIndex=page;updateResults();
            });
            arrow.active=page>=0 && page<pageCount;
            resultButtons.add(addRenderableWidget(arrow));
        }
    }
    @Override protected void init() {
        cameraButton=null;
        shown=asset();
        attachmentRevision=PersonnelClient.attachmentRevision;
        shownClips=shown.clips.size();
        catalog=PersonnelClient.jobs;
        w=Math.min(660,width-10);h=Math.min(382,height-10);x=(width-w)/2;y=(height-h)/2;
        split=x+Math.round(w*.54f);int side=split+8,end=x+w-8,sw=end-side;
        if(npc==null){
            if(choice==Choice.MODEL){initChoices(side,sw);return;}
            int row=0;
            int visibleJobs=StaffCatalog.PROFESSIONS.size()-(quotas.getBoolean("mayPlaceMerchant")?0:1);
            int step=Math.min(22,(h-100)/(visibleJobs+1));
            int listTop=y+Math.min(64,h-28-(visibleJobs+1)*Math.max(20,step));
            step=Math.max(20,step);
            for(String profession:StaffCatalog.PROFESSIONS){
                if (Merchant.JOB.equals(profession) && !quotas.getBoolean("mayPlaceMerchant")) continue;
                var quota=quotas.getCompound(profession);
                int used=quota.getInt("used"),limit=quota.getInt("limit");
                boolean full=limit>0 && used>=limit;
                String label=profession;
                if(limit>0)label+=" "+used+"/"+limit+(full?" · лимит":"");
                var control=new Control(side,listTop+step*row++,sw,label,job.equals(profession),()->{if(!job.equals(profession))model="";job=profession;openChoices(Choice.MODEL);});
                control.quotaFull=full;
                addRenderableWidget(control);
            }
            button(side,listTop+step*row,sw,"Модель · "+(model.isEmpty()?"По умолчанию":modelCaption(model,model.substring(model.lastIndexOf('/')+1))),false,()->openChoices(Choice.MODEL));
            button(side,y+h-25,sw,"Применить выбор",true,()->submit("select"));return;
        }
        String[] tabs = merchantEditor == null ? new String[]{"Поза","Образ","Модель","Физика"}
                : new String[]{"Поза","Образ","Модель","Физика","Торговля"};
        int labelWidth=Arrays.stream(tabs).mapToInt(font::width).sum(),tabLeft=side;
        for(int i=0;i<tabs.length;i++){
            String t=tabs[i];
            int tabWidth=i==tabs.length-1?end-tabLeft:font.width(t)+(sw-labelWidth)/tabs.length;
            button(tabLeft,y+29,tabWidth-1,t,(t.equals(tab) || t.equals("Образ") && (tab.equals("Материалы") || tab.equals("Палитра") || tab.equals("Посадка"))),()->changeTab(t));tabLeft+=tabWidth;
        }
        button(x+8,y+h-24,22,"‹",false,()->facing-=hasShiftDown()?1:5);
        button(split-28,y+h-24,22,"›",false,()->facing+=hasShiftDown()?1:5);
        int left=x+32,available=split-30-left;
        int reset=cameraBone.isEmpty()?0:19;
        String pauseLabel=pausedAt==0?"Пауза":"Продолжить";
        int pauseWidth=Math.min((available-reset)/2,font.width(pauseLabel)+14);
        button(left,y+h-24,pauseWidth-1,pauseLabel,pausedAt!=0,this::togglePause);
        button(left+pauseWidth,y+h-24,available-pauseWidth-reset-1,pickingCenter?"Отмена":"Центр по кости",pickingCenter || !cameraBone.isEmpty(),()->{pickingFit=false;pickingCenter=!pickingCenter;refresh();});
        if(reset>0){
            var auto=addRenderableWidget(new Control(split-30-reset,y+h-24,reset,"×",false,()->{cameraBone="";pickingCenter=false;refresh();}));
            auto.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Вернуть автоматический центр")));
        }
        if(choice!=null){initChoices(side,sw);return;}
        button(side,y+h-24,sw/2-2,confirm?"Точно удалить?":"Удалить",false,()->{if(confirm)submit("remove");else{confirm=true;refresh();}});
        button(side+sw/2,y+h-24,sw-sw/2,"Сохранить",true,()->{
            if (tab.equals("Торговля")) merchantEditor.save(npc, off);
            else submit("save");
        });
        int top=y+54;
        if (tab.equals("Торговля")) {
            merchantEditor.init(side, top, sw);
            return;
        }
        if(tab.equals("Посадка")){initFitControls(side,top,sw);return;}
        if(tab.equals("Материалы") || tab.equals("Палитра")){initMaterialControls(side,top,sw);return;}
        if(tab.equals("Поза")){
            int cameraWidth=Math.min(85,split-x-12);
            cameraButton=addRenderableWidget(new Control(split-cameraWidth-6,y+31,cameraWidth,
                    topView?"Обычный вид":"Вид сверху",topView,()->{topView=!topView;refresh();}));
            button(side,top,sw/2-1,"Вращение",!translate,()->{translate=false;refresh();});
            button(side+sw/2,top,sw-sw/2,"Сдвиг",translate,()->{translate=true;refresh();});
            var bones=new ArrayList<>(asset().bones.keySet());
            if (!bones.contains(bone))bone=asset().bones.entrySet().stream().filter(e->e.getValue().equalsIgnoreCase("Head"))
                    .map(Map.Entry::getKey).findFirst().orElse(bones.isEmpty()?"":bones.getFirst());
            button(side,top+24,23,"‹",false,()->cycleBone(-1));
            button(end-23,top+24,23,"›",false,()->cycleBone(1));
            for(int i=0;i<3;i++){int a=i;
                button(side+sw/2,top+49+i*20,sw/4-1,"−",false,()->step(a,-1));
                button(side+sw*3/4,top+49+i*20,sw/4,"+",false,()->step(a,1));
            }
            button(side,top+111,sw,translate?"Сбросить сдвиг":"Сбросить вращение",false,()->values().remove(bone));
            if(top+151<y+h-26)button(side,top+132,sw,"Видимость части",false,()->{
                if(!bone.isEmpty()){boolean hidden=new StaffScene(asset(),style,0).hidden.contains(bone);style.putString("@"+bone,hidden?"show":"hide");}
            });
        }else{
            var rows=new ArrayList<Runnable>();var labels=new ArrayList<String>();var active=new ArrayList<Boolean>();
            int nameRow=-1,pauseRow=-1,speedRow=-1,firstPhysicsSlider=-1;
            StaffPhysicsEditor.Chain selectedChain=null;
            if(tab.equals("Физика")){
                var appearance=new StaffScene(shown,style,0);
                var targets=new ArrayList<String>();targets.add("");
                appearance.decorations.keySet().stream().sorted().forEach(targets::add);
                if(!targets.contains(physicsPack))physicsPack="";
                if(targets.size()>1){
                    labels.add("Физика · "+(physicsPack.isEmpty()?"Тело NPC":wearName(physicsPack)));
                    rows.add(()->{physicsPack=targets.get((targets.indexOf(physicsPack)+1)%targets.size());
                        chainRoot="";pendingRoot="";listOffset=0;refresh();});active.add(false);
                }
                var chains=physicsRig().chains();
                if(!chains.containsKey(chainRoot)){
                    var hidden=appearance.decorations.getOrDefault(physicsPack,appearance).hidden;
                    chainRoot=chains.keySet().stream().filter(id->{
                        if(!editablePath(chains.get(id).bones()))return false;
                        for(String p=id;p!=null;p=physicsModel().parents.get(p))if(hidden.contains(p))return false;
                        return true;
                    }).findFirst().orElseGet(()->chains.keySet().stream().filter(id->editablePath(chains.get(id).bones())).findFirst().orElse(""));
                }
                selectedChain=chains.get(chainRoot);
                String clip=style.getString("$clip");
                labels.add("Анимация · "+shown.clipLabels.getOrDefault(clip,clip.isEmpty()?"Выкл":clip));
                rows.add(()->openChoices(Choice.ANIMATION));active.add(false);
                if(selectedChain!=null){
                    labels.add("Цепочка · "+chainLabel(selectedChain));rows.add(()->openChoices(Choice.CHAIN));active.add(true);
                    firstPhysicsSlider=rows.size();
                    for(String label:PHYSICS_LABELS){labels.add(label);rows.add(null);active.add(false);}
                    labels.add(physicsModel().physicsEditor.predefined(chainRoot)?"Вернуть настройки модели":"Удалить цепочку");
                    rows.add(()->{style.remove(physicsPrefix()+chainRoot);refresh();});active.add(false);
                }
                if(chains.size()<32){
                    labels.add("Добавить цепочку");rows.add(()->openChoices(Choice.ROOT));active.add(false);
                }
            }else if(tab.equals("Модель")){
                nameRow=rows.size();labels.add("Имя");active.add(false);rows.add(null);
                labels.add(tracking?"Следить за игроком · вкл":"Следить за игроком · выкл");active.add(tracking);rows.add(()->{tracking=!tracking;refresh();});
                labels.add("Модель · "+(model.isEmpty()?"По умолчанию":modelCaption(model,model)));active.add(false);rows.add(()->openChoices(Choice.MODEL));
                labels.add("Привязки частей");active.add(false);rows.add(()->openChoices(Choice.PART));
            }else{
                var asset=asset();
                var controls=new ArrayList<>(asset.controls.entrySet());
                controls.sort(Comparator.comparing(e->!asset.presets.contains(e.getKey())));
                var appearance=new StaffScene(asset,style,0);
                if(!asset.accessories.isEmpty()){
                    labels.add("Аксессуары");active.add(false);rows.add(()->openChoices(Choice.ACCESSORY));
                }
                boolean presetChosen=asset.presets.stream().anyMatch(key->style.contains(key));
                if(PersonnelClient.attachmentFiles.keySet().stream().anyMatch(name->StaffAttachment.available(job,name)) || wornCount()>0){
                    labels.add("Присоединяемые элементы · "+wornCount());active.add(false);rows.add(()->openChoices(Choice.WEAR));
                    for(String k:style.getAllKeys())if(k.startsWith(StaffAttachment.PREFIX)){
                        String name=style.getString(k);var accessory=PersonnelClient.wearable(name);
                        if(accessory==null || accessory.usedMaterials.isEmpty())continue;
                        labels.add("Материалы · "+name.substring(name.lastIndexOf('/')+1));active.add(false);
                        rows.add(()->{materialPack=name;changeTab("Материалы");});
                    }
                    for(String k:style.getAllKeys())if(k.startsWith(StaffAttachment.PREFIX)){
                        String name=style.getString(k);var accessory=PersonnelClient.wearable(name);
                        if(accessory==null || accessory.wearBranches.isEmpty())continue;
                        labels.add("Посадка · "+name.substring(name.lastIndexOf('/')+1).replaceFirst("^attached_",""));active.add(false);
                        rows.add(()->{fitPack=name;fitSlot=accessory.wearBranches.getFirst().slot();fitMode=0;changeTab("Посадка");});
                    }
                }
                for(var e:controls){
                    var options=new ArrayList<>(e.getValue().getAsJsonObject().keySet());if(options.isEmpty())continue;
                    String key=e.getKey();String val=style.getString(key);if(!options.contains(val))val=options.getFirst();
                    boolean skins=skinGroup(e.getValue().getAsJsonObject());
                    if(asset.presets.contains(key) || skins){
                        labels.add(key+"   ·   "+val);active.add(false);
                        rows.add(()->{costumeGroup=key;openChoices(skins?Choice.SKIN:Choice.COSTUME);});continue;
                    }
                    if(presetChosen && asset.layerParts.containsKey(key)){
                        var switches=List.of("Авто","Вкл","Выкл");
                        if(!style.contains(key)){
                            long visible=asset.layerParts.get(key).stream().filter(id->!appearance.hidden.contains(id)).count();
                            val="Авто · "+(visible==0?"выкл":visible==asset.layerParts.get(key).size()?"вкл":"частично");
                        }
                        labels.add(key+"   ·   "+val);active.add(false);rows.add(()->cycle(key,switches));continue;
                    }
                    labels.add(key+"   ·   "+val);active.add(false); rows.add(()->cycle(key,options));
                }
                if(!asset.usedMaterials.isEmpty()){
                    labels.add("Материалы");active.add(false);rows.add(()->{materialPack="";changeTab("Материалы");});
                }
                for(boolean poses:List.of(true,false)){
                    var choices=new ArrayList<String>();choices.add("");
                    asset.clips.forEach((k,v)->{if((v.length()<=0)==poses)choices.add(k);});
                    if(choices.size()<2)continue;
                    String key=poses?"$pose":"$clip", val=style.getString(key);
                    String title=val.isEmpty()?"Выкл":choices.contains(val)?asset.clipLabels.getOrDefault(val,val):"Недоступна";
                    labels.add((poses?"Поза":"Анимация")+"   ·   "+title);active.add(!val.isEmpty());
                    rows.add(()->openChoices(poses?Choice.POSE:Choice.ANIMATION));
                }
                if(asset.clips.values().stream().anyMatch(clip->clip.length()>0)){
                    speedRow=rows.size();labels.add("Скорость");active.add(false);rows.add(null);
                    String mode=style.getString("$playback");
                    String label=switch(mode){case "once"->"Один раз";case "loop"->"По кругу";case "click"->"По ПКМ";case "interval"->"С паузой";default->"Как в модели";};
                    labels.add("Повтор · "+label);active.add(false);
                    rows.add(()->cycle("$playback",List.of("","once","loop","interval","click")));
                    if(mode.equals("interval")){
                        pauseRow=rows.size();labels.add("Пауза, с");active.add(false);rows.add(null);
                    }
                }
            }
            rowCount=rows.size(); int visible=visibleRows();listOffset=Math.clamp(listOffset,0,Math.max(0,rowCount-visible));
            for(int i=listOffset;i<Math.min(rowCount,listOffset+visible);i++){
                int rowY=top+(i-listOffset)*21;
                if(firstPhysicsSlider>=0 && i>=firstPhysicsSlider && i<firstPhysicsSlider+3){
                    addPhysicsSlider(side,rowY,sw,selectedChain,i-firstPhysicsSlider);continue;
                }
                if(i==nameRow){
                    int caption=font.width("Имя")+9;
                    addRenderableOnly((g,mx,my,pt)->g.drawString(font,"Имя",side+2,rowY+5,TEXT,false));
                    var field=new EditBox(font,side+caption,rowY,sw-caption-22,18,Component.literal("Имя NPC"));
                    field.setMaxLength(CabinetPlate.MAX_LENGTH);
                    field.setHint(Component.literal("Без имени"));
                    field.setValue(draftName);
                    field.setResponder(value->draftName=value);
                    addRenderableWidget(field);
                    var clear=addRenderableWidget(new Control(end-20,rowY,20,"×",false,()->field.setValue("")));
                    clear.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Убрать имя")));
                    continue;
                }
                if(i==speedRow){addSpeedSlider(side,rowY,sw);continue;}
                if(i!=pauseRow){button(side,rowY,sw,labels.get(i),active.get(i),rows.get(i));continue;}
                int half=sw/2;
                addRenderableOnly((graphics,mx,my,pt)->graphics.drawString(font,"Пауза, с",side+5,rowY+5,TEXT,false));
                var field=new net.minecraft.client.gui.components.EditBox(font,side+half,rowY,sw-half,18,Component.literal("Пауза в секундах"));
                field.setMaxLength(4);
                field.setValue(Integer.toString(StaffMotion.pauseSeconds(style)));
                field.setFilter(s->s.isEmpty() || s.matches("[1-9][0-9]{0,3}") && Integer.parseInt(s)<=3600);
                field.setResponder(s->{style.putString("$pause",s);previewStart=previewNow();});
                addRenderableWidget(field);
            }
        }
    }
    @Override public void tick() {
        if(!minecraft.isWindowActive()){layerAlt=false;layerKey=null;}
        if(npc!=null && npc.isRemoved()){onClose();return;}
        if(shown!=asset() || shownClips!=shown.clips.size() || catalog!=PersonnelClient.jobs || attachmentRevision!=PersonnelClient.attachmentRevision){dragging=false;orbiting=false;refresh();}
    }
    static String slotLabel(String slot){
        return switch(slot){
            case "head"->"Голова";case "body"->"Корпус";case "hips"->"Таз";
            case "leftarm"->"Левая рука";case "rightarm"->"Правая рука";
            case "leftleg"->"Левая нога";case "rightleg"->"Правая нога";default->slot;
        };
    }
    private void initFitControls(int left,int top,int width){
        var accessory=PersonnelClient.wearable(fitPack);
        button(left,top,21,"‹",false,()->changeTab("Образ"));
        if(accessory==null || accessory.wearBranches.isEmpty())return;
        var slots=accessory.wearBranches.stream().map(StaffModel.WearBranch::slot).distinct().toList();
        if(!slots.contains(fitSlot))fitSlot=slots.getFirst();
        String label=slotLabel(fitSlot);
        button(left+23,top,width-23,"Крепление · "+label+(slots.size()>1?"  ›":""),false,()->{
            fitSlot=slots.get((slots.indexOf(fitSlot)+1)%slots.size());pickingFit=false;refresh();
        });
        String key=fitKey(),target=style.getString(key+":bone");
        button(left,top+21,width-35,pickingFit?"Щёлкните по модели":"Кость · "+shown.bones.getOrDefault(target,"Авто"),pickingFit,()->{
            pickingFit=!pickingFit;pickingCenter=false;refresh();
        });
        button(left+width-33,top+21,33,"Авто",false,()->{style.remove(key+":bone");pickingFit=false;framedModel=null;refresh();});
        String[] modes={"Сдвиг","Поворот","Масштаб"};
        for(int i=0;i<3;i++){
            int mode=i,l=left+i*width/3;
            button(l,top+42,left+(i+1)*width/3-l-1,modes[i],i==fitMode,()->{fitMode=mode;refresh();});
        }
        for(int i=0;i<(fitMode==2?1:3);i++)fitSlider(left,top+63+i*20,width,key,3*fitMode+i);
        button(left,top+63+(fitMode==2?1:3)*20,width,"Сбросить посадку",false,()->{
            style.remove(key);style.remove(key+":bone");pickingFit=false;framedModel=null;refresh();
        });
    }
    private void fitSlider(int left,int top,int width,String key,int axis){
        int min=StaffWearFit.min(axis),max=StaffWearFit.max(axis);
        var fit=StaffWearFit.read(style,key);
        for(int step:new int[]{-1,1})button(step<0?left:left+width-18,top,18,step<0?"−":"+",false,()->{
            var current=StaffWearFit.read(style,key);
            current.set(axis,current.get(axis)+step);current.store(style,key);framedModel=null;refresh();
        });
        addRenderableWidget(new AbstractSliderButton(left+20,top,width-40,18,Component.empty(),(fit.get(axis)-min)/(double)(max-min)){
            {updateMessage();}
            @Override public void renderWidget(GuiGraphics g,int mx,int my,float partial){
                if(dragging && fitHandles()){
                    value=(StaffWearFit.read(style,key).get(axis)-min)/(double)(max-min);
                    updateMessage();
                }
                super.renderWidget(g,mx,my,partial);
            }
            private int amount(){return min+(int)Math.round(value*(max-min));}
            @Override protected void updateMessage(){
                String text=axis==6?amount()+"%":"XYZ".charAt(axis%3)+" · "+(axis<3?Float.toString(amount()/8f):amount()+"°");
                setMessage(Component.literal(text));
            }
            @Override protected void applyValue(){
                var current=StaffWearFit.read(style,key);current.set(axis,amount());current.store(style,key);framedModel=null;
            }
        });
    }
    private void initMaterialControls(int left,int top,int width){
        var source=materialModel();
        if(source==null || source.usedMaterials.isEmpty()){button(left,top,width,"К образу",false,()->changeTab("Образ"));return;}
        if(!source.usedMaterials.contains(materialIndex))materialIndex=source.usedMaterials.iterator().next();
        var original=source.materials.get(materialIndex);
        var slot=materialPack.isEmpty()?original:new StaffModel.MaterialSlot(StaffAttachment.materialKey(StaffAttachment.key(materialPack),original.key()),original.name(),original.defaults());
        var material=slot.defaults().resolve(style,slot.key());
        if(tab.equals("Палитра")){
            cancelColorSample();
            button(left,top,22,"‹",false,()->changeTab("Материалы"));
            addRenderableOnly((g,mx,my,pt)->g.drawString(font,paletteUpper?"Верх · sRGB":"Низ · sRGB",left+26,top+5,TEXT,false));
            int fieldWidth=Math.min(64,width/3),rgb=paletteUpper?material.top():material.bottom();
            var field=colorField(left+width-fieldWidth,top,fieldWidth,rgb);
            sampleButton=addRenderableWidget(new Control(left,top+22,width,"Пипетка",false,()->{
                if(sampleField!=null){cancelColorSample();return;}
                pickingCenter=false;sampleField=field;
                sampleButton.setMessage(Component.literal("Отменить пипетку"));
            }));
            int diameter=Math.max(8,Math.min(width-33,y+h-30-(top+46)));
            var wheel=new StaffColorWheel(left+(width-diameter-21)/2,top+46,diameter,rgb,
                    color->field.setValue(String.format(Locale.ROOT,"%06X",color)));
            field.setResponder(value->{
                if(value.length()!=6)return;
                int color=Integer.parseInt(value,16);
                wheel.setRgb(color);
                storeColor(slot,paletteUpper,color);
            });
            addRenderableWidget(wheel);
            return;
        }
        button(left,top,22,"‹",false,()->changeTab("Образ"));
        button(left+24,top,width-24,slot.name(),true,()->openChoices(Choice.MATERIAL));
        for(int i=0;i<2;i++){
            boolean upper=i==0;int yy=top+22+i*21;
            int rgb=upper?material.top():material.bottom();
            var field=colorField(left+width/2,yy,width-width/2,rgb);
            field.setResponder(value->{if(value.length()==6)storeColor(slot,upper,Integer.parseInt(value,16));});
            var swatch=new Control(left,yy,width/2-3,upper?"Верх":"Низ",false,()->{
                paletteUpper=upper;changeTab("Палитра");
            });
            swatch.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Открыть цветовой круг")));
            addRenderableWidget(swatch);
            addRenderableOnly((g,mx,my,pt)->{
                var current=slot.defaults().resolve(style,slot.key());
                int right=left+width/2-8;
                g.fill(right-12,yy+3,right,yy+15,EDGE);
                g.fill(right-11,yy+4,right-1,yy+14,0xff000000|(upper?current.top():current.bottom()));
            });
        }
        addRenderableWidget(new AbstractSliderButton(left,top+65,width,18,Component.empty(),material.alpha()/255.0){
            {updateMessage();}
            @Override protected void updateMessage(){setMessage(Component.literal("Непрозрачность · "+Math.round(value*100)+"%"));}
            @Override protected void applyValue(){
                var current=slot.defaults().resolve(style,slot.key());
                new StaffMaterial(current.top(),current.bottom(),(int)Math.round(value*255),current.glow()).store(style,slot.key());
            }
        });
        button(left,top+86,width,"Свечение · "+(material.glow()?"вкл":"выкл"),material.glow(),()->{
            var current=slot.defaults().resolve(style,slot.key());
            new StaffMaterial(current.top(),current.bottom(),current.alpha(),!current.glow()).store(style,slot.key());refresh();
        });
        button(left,top+107,width,"Вернуть материал модели",false,()->{style.remove(slot.key());refresh();});
    }
    private EditBox colorField(int left,int top,int width,int rgb){
        var field=new EditBox(font,left,top,width,17,Component.literal("Цвет sRGB · RRGGBB"));
        field.setMaxLength(6);
        field.setFilter(value->value.matches("[0-9a-fA-F]{0,6}"));
        field.setValue(String.format(Locale.ROOT,"%06X",rgb));
        return addRenderableWidget(field);
    }
    private void storeColor(StaffModel.MaterialSlot slot,boolean upper,int rgb){
        var current=slot.defaults().resolve(style,slot.key());
        new StaffMaterial(upper?rgb:current.top(),upper?current.bottom():rgb,current.alpha(),current.glow()).store(style,slot.key());
    }
    private int visibleRows(){return Math.max(1,(h-86)/21);}
    private void cycle(String key,List<String> choices){
        if(key.equals("$playback"))heldLoopMode=null;
        int idx=choices.indexOf(style.getString(key));
        if(idx<0)idx=0;
        String next=choices.get((idx+1)%choices.size());
        if(next.equals("Авто") && shown.layerParts.containsKey(key))style.remove(key);else style.putString(key,next);
        previewStart=previewNow();refresh();
    }
    private void cycleBone(int delta){var b=new ArrayList<>(asset().bones.keySet());if(!b.isEmpty())bone=b.get(Math.floorMod(b.indexOf(bone)+delta,b.size()));}
    private CompoundTag values(){return translate?offsets:pose;}
    private int[] angles(){int[] a=values().getIntArray(bone);return a.length==3?a:new int[3];}
    private void step(int axis,int sign){
        if(bone.isEmpty())return;
        var a=angles();
        int delta=sign*(hasShiftDown()?1:5);
        if(translate)a[axis]=Math.clamp(a[axis]+sign*(hasShiftDown()?1:4),-256,256);
        else if(picker!=null && bone.equals(picker.selected) && picker.rotationDegrees!=null)
            a=rotateLocal(picker.rotationDegrees,a,axis,delta);
        else a[axis]=wrap(a[axis]+delta);
        values().putIntArray(bone,a);
    }
    // Compose in the displayed bone frame, then encode the result in the existing Z-Y-X pose format.
    static int[] rotateLocal(Vector3f total,int[] offset,int axis,double degrees){
        return rotateLocal(total,offset,axis==0?degrees:0,axis==1?degrees:0,axis==2?degrees:0);
    }
    private static int[] rotateLocal(Vector3f total,int[] offset,double dx,double dy,double dz){
        float rad=(float)(Math.PI/180);
        var orientation=new org.joml.Matrix3f().rotationZYX(total.z*rad,total.y*rad,total.x*rad);
        orientation.rotateXYZ((float)dx*rad,(float)dy*rad,(float)dz*rad);
        double cosY=Math.hypot(orientation.m00(),orientation.m01());
        double x=cosY<1e-6?0:Math.atan2(orientation.m12(),orientation.m22());
        double y=Math.atan2(-orientation.m02(),cosY);
        double z=cosY<1e-6?Math.atan2(-orientation.m10(),orientation.m11()):Math.atan2(orientation.m01(),orientation.m00());
        return new int[]{wrap((int)Math.round(offset[0]+Math.toDegrees(x)-total.x)),
                wrap((int)Math.round(offset[1]+Math.toDegrees(y)-total.y)),
                wrap((int)Math.round(offset[2]+Math.toDegrees(z)-total.z))};
    }
    private static int wrap(int a){return Math.floorMod(a+180,360)-180;}
    <T extends net.minecraft.client.gui.components.AbstractWidget> T tradeWidget(T widget) { return addRenderableWidget(widget); }
    void rebuildTradeWidgets() { refresh(); }
    private void submit(String op){
        var tag=new CompoundTag();tag.putBoolean("off",off);tag.putString("profession",job);tag.putString("model",model);
        if(npc!=null){tag.putInt("id",npc.getId());tag.putInt("facing",facing);tag.putBoolean("tracking",tracking);tag.put("pose",pose);tag.put("style",style);tag.put("offsets",offsets);}
        if(op.equals("save") && !draftName.strip().equals(originalName)){
            tag.putString("label",draftName.strip());
            tag.putString("original",originalName);
            tag.putUUID("npc",npc.getUUID());
        }
        PersonnelClient.request(op,tag);onClose();
    }
    private boolean inPreview(double mx,double my){return mx>=x+5 && mx<split-3 && my>=y+29 && my<y+h-30
            && (cameraButton==null || !cameraButton.isMouseOver(mx,my));}
    @Override public void render(GuiGraphics g,int mx,int my,float pt){
        g.fill(0,0,width,height,CommunityPalette.SCRIM);surface(g,x,y,w,h,EDGE);surface(g,x+1,y+1,w-2,h-2,BG);
        surface(g,x+2,y+2,w-4,23,PANEL);g.fill(x+2,y+5,x+4,y+21,GOLD);
        g.renderItem(Personnel.TERMINAL.get().getDefaultInstance(),x+9,y+5);
        g.drawString(font,title,x+31,y+8,TEXT,false);
        int badge=font.width(job)+14;surface(g,x+w-badge-7,y+5,badge,15,CommunityPalette.RAISED);
        g.drawString(font,job,x+w-badge,y+8,GOLD,false);
        int l=x+5,r=split-3,t=y+29,b=y+h-30;
        g.fill(l,t,r,b,PANEL);g.fill(split,y+26,split+1,y+h-28,EDGE);
        g.enableScissor(l,t,r,b);
        for(int gx=l+12;gx<r;gx+=16)for(int gy=t+12;gy<b;gy+=16)g.fill(gx,gy,gx+1,gy+1,EDGE);
        var asset=asset();
        var previewStyle=style;
        if(previewLoop() && !style.getString("$clip").isEmpty()){
            previewStyle=style.copy();previewStyle.putString("$playback","loop");
        }
        lastFrame=previewNow();
        double seconds=(lastFrame-previewStart)/1e9;
        var scene=new StaffScene(asset,previewStyle,(float)seconds);
        if(scene.hasPhysics() && !tab.equals("Поза")){
            scene.physics=previewPhysics;scene.clock=seconds;
        }
        scene.offsets=offsets;
        if(framedModel!=asset || !framedHidden.equals(scene.hidden) || !framedMounts.equals(scene.mounts) || !framedWear.equals(scene.wornModels)){
            asset.measure(scene,frameMin,frameMax);
            framedModel=asset;framedHidden=Set.copyOf(scene.hidden);framedMounts=Map.copyOf(scene.mounts);framedWear=scene.wornModels;
        }
        var hiddenRows=new LinkedHashMap<String,StaffScene.Worn>();
        if(!hiddenPreviewWear.isEmpty()){
            for(var parts:scene.worn.values())parts.removeIf(part->{
                String slot=hiddenPreviewWear.get(part.pack());
                if(slot==null)return false;
                if(slot.equals(part.slot()))hiddenRows.put(part.pack(),part);
                else hiddenRows.putIfAbsent(part.pack(),part);
                return true;
            });
            scene.worn.values().removeIf(List::isEmpty);
        }
        Vector3f cameraCenter=null;
        if(!cameraBone.isEmpty()){
            // Sample the same posed hierarchy in model space. Only the pivot position enters the camera transform.
            scene.pick=new StaffScene.Picker(0,0,cameraBone,false);
            asset.draw(new com.mojang.blaze3d.vertex.PoseStack(),null,0,pose,0,0,scene);
            cameraCenter=scene.pick.center;
            scene.pick=null;
        }
        boolean poseEditor=tab.equals("Поза") && !pickingCenter;
        picker=new StaffScene.Picker(mx,my,poseEditor?bone:"",poseEditor && translate);
        var selectionScene=tab.equals("Физика") && !pickingCenter?scene.decorations.getOrDefault(physicsPack,scene):scene;
        if(npc!=null && (poseEditor || selectingOnModel()))selectionScene.pick=picker;
        boolean probeWear=!scene.worn.isEmpty() || altLayers() && !hiddenRows.isEmpty();
        boolean showMenu=canPickWear() && altLayers() && !dragging && !orbiting && probeWear;
        boolean held=showMenu && layerMenu.holds(mx,my);
        int probeX=held?layerX:mx,probeY=held?layerY:my;
        wearPick=canPickWear() && inPreview(probeX,probeY) && !dragging && !orbiting && probeWear
                ?new StaffScene.Picker(probeX,probeY,"",false):null;
        if(!showMenu || wearPick==null || probeX!=layerX || probeY!=layerY){layerMenu.close();layerKey=null;}
        if(showMenu && wearPick!=null){
            layerX=probeX;layerY=probeY;
            var row=layerMenu.row(mx,my);
            if(row!=null && !hiddenRows.containsKey(row.pack()) && (mx!=lastMenuX || my!=lastMenuY))layerKey=row.fitKey();
        }
        lastMenuX=mx;lastMenuY=my;
        String selectedWear=tab.equals("Посадка")?fitKey():null;
        if(probeWear && (wearPick!=null || selectedWear!=null)){
            wearOutline.begin(l,t,r,b,probeX,probeY,wearPick!=null,layerKey);
            scene.wearPick=wearPick!=null?wearPick:new StaffScene.Picker(mx,my,"",false);
            scene.wearPick.outline=wearOutline;
        }
        if(fitHandles()){
            String key=fitKey();
            for(var group:scene.worn.entrySet())if(group.getValue().stream().anyMatch(worn->worn.fitKey().equals(key))){
                scene.fitTarget=group.getKey();break;
            }
        }
        modelAccessoryPick=null;
        if(choice==Choice.ACCESSORY && inPreview(mx,my)){
            modelAccessoryPick=new StaffScene.Picker(mx,my,"",false);
            scene.wearPick=modelAccessoryPick;
        }
        if(choice==Choice.ACCESSORY){
            for(var button:resultButtons){
                if(button instanceof Control row && row.accessoryId!=null && row.isMouseOver(mx,my)){
                    accessoryOutline.begin(l,t,r,b,mx,my,false,row.accessoryId);
                    scene.previewAccessory(asset,row.accessoryId,accessoryOutline);
                    break;
                }
            }
        }
        int probePixelX=sampleX,probePixelY=sampleY;
        if(sampleField!=null && sampleX<0 && inPreview(mx,my)){
            var window=minecraft.getWindow();
            double cursorX=minecraft.mouseHandler.xpos()*window.getGuiScaledWidth()/window.getScreenWidth();
            double cursorY=minecraft.mouseHandler.ypos()*window.getGuiScaledHeight()/window.getScreenHeight();
            probePixelX=framebufferX((int)cursorX==mx?cursorX:mx);
            probePixelY=framebufferY((int)cursorY==my?cursorY:my);
        }
        StaffColorSample background=null;
        if(sampleField!=null && probePixelX>=0){
            g.flush();
            background=StaffColorSample.read(probePixelX,probePixelY);
        }else loupe.clear();
        var stack=g.pose();stack.pushPose();stack.translate((l+r)/2f,(t+b)/2f,80);
        float scale=Math.min((r-l-14)/112f,(b-t-22)/120f)*zoom;
        stack.scale(scale,scale,scale);
        if(topView && tab.equals("Поза"))stack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90));
        asset.preview(stack,orbit+(npc==null?0:npc.getYRot()-facing),frameMin,frameMax,cameraCenter);
        Lighting.setupForEntityInInventory();asset.draw(stack,minecraft.renderBuffers().bufferSource(),0xf000f0,pose,0,0,scene);
        minecraft.renderBuffers().bufferSource().endBatch();stack.popPose();Lighting.setupFor3DItems();
        if(modelAccessoryPick!=null){
            String id=modelAccessoryPick.hit;
            while(id!=null && !asset.accessories.containsKey(id))id=scene.mounts.getOrDefault(id,asset.parents.get(id));
            modelAccessoryPick.hit=id==null?"":id;
        }
        if(scene.accessoryPick!=null)accessoryOutline.drawSilhouette(g);
        if(background!=null){
            loupe.capture(probePixelX,probePixelY,background);
            if(sampleX>=0 && loupe.matches(sampleX,sampleY))applySample(loupe.rgb());
            sampleX=-1;
        }
        if(scene.wearPick!=null){
            if(wearPick!=null){
                var layer=wearOutline.layer(layerKey);
                if(layer==null)layerKey=null;
                wearPick.wearHit=layer!=null?layer:wearOutline.at(probeX,probeY);
                if(showMenu){
                    var items=wearOutline.candidates();
                    if(wearPick.wearHit==null && !items.isEmpty())wearPick.wearHit=items.getFirst();
                    layerKey=wearPick.wearHit==null?null:wearPick.wearHit.fitKey();
                    var menuItems=new ArrayList<>(items);
                    for(String pack:hiddenPreviewWear.keySet())if(hiddenRows.containsKey(pack))menuItems.add(hiddenRows.get(pack));
                    layerMenu.layout(menuItems,layerKey,probeX,probeY,width,height,font);
                }
            }
            wearOutline.draw(g,selectedWear,wearPick==null?null:wearPick.wearHit);
        }
        hoverAxis=-1;
        if(poseEditor && scene.pick!=null && picker.center!=null)drawRings(g,mx,my,translate);
        if(scene.fitFrame!=null){
            var fit=StaffWearFit.read(style,fitKey());
            var frame=scene.fitFrame.translate(fit.get(0)/8f,fit.get(1)/8f,fit.get(2)/8f);
            var rotation=new Vector3f(fit.get(3),fit.get(4),fit.get(5));
            if(fitMode==1){
                float rad=(float)Math.PI/180;
                frame.rotateZYX(rotation.z*rad,rotation.y*rad,rotation.x*rad);
            }
            picker.focus(frame,rotation);
            if(fitMode==2)drawScaleHandle(g,mx,my,fit.get(6));
            else drawRings(g,mx,my,fitMode==0);
        }
        previewHit="";
        if(selectingOnModel() && npc!=null)drawSelection(g,selectionScene,mx,my);
        g.disableScissor();
        String caption=tab.equals("Поза")?asset.bones.getOrDefault(bone,"Выберите часть"):"Предпросмотр";
        if(tab.equals("Посадка"))caption=wearName(fitPack);
        var selectedPhysics=selectionScene.rig.chains().get(chainRoot);
        if(tab.equals("Физика") && selectedPhysics!=null)caption=chainLabel(selectedPhysics);
        g.drawString(font,font.plainSubstrByWidth(caption,r-l-14),l+6,t+5,selectedWear==null?MUTED:StaffWearOutline.SELECTED,false);
        if(npc!=null && tab.equals("Поза")){
            int s=split+8,e=x+w-8,sw=e-s;
            g.drawCenteredString(font,font.plainSubstrByWidth(asset.bones.getOrDefault(bone,"—"),sw-51),(s+e)/2,y+83,TEXT);
            int[] a=angles();for(int i=0;i<3;i++)g.drawString(font,"XYZ".charAt(i)+"   "+(translate?Float.toString(a[i]/4f):a[i]+"°"),s+4,y+108+20*i,AXIS[i],false);
        } else if(choice!=null && emptyResults)g.drawString(font,"Ничего не найдено",split+10,y+80,MUTED,false);
        else if(choice==null && npc!=null && tab.equals("Образ") && rowCount==0)g.drawString(font,"Нет вариантов",split+10,y+60,MUTED,false);
        if(npc==null)g.drawString(font,choice==Choice.MODEL?"Модель · "+job:"Профессия",split+9,y+43,MUTED,false);
        if(npc!=null && inPreview(mx,my)){
            String hint=selectingOnModel()?selectionHint():fitHandles()?switch(fitMode){
                case 0->"Потяните стрелку для сдвига";case 1->"Потяните кольцо для поворота";default->"Потяните квадрат для масштаба";
            }:"ЛКМ · поза    ПКМ · обзор    Колесо · масштаб";
            if(sampleField!=null)hint="Пипетка · щёлкните по модели";
            int hintColor=MUTED;
            if(wearPick!=null && wearPick.wearHit!=null && (hoverAxis<0 || layerKey!=null)){
                hint="Подогнать · "+wearName(wearPick.wearHit.pack());
                if(layerKey!=null)hint=wearOutline.position(layerKey)+" · "+wearName(wearPick.wearHit.pack())+" · "+slotLabel(wearPick.wearHit.slot());
                hintColor=wearPick.wearHit.fitKey().equals(selectedWear)?StaffWearOutline.SELECTED:StaffWearOutline.HOVER;
            }
            if(wearPick!=null && layerKey==null && wearOutline.hasOverlap())hint="Alt + колесо · перебрать украшения";
            g.drawString(font,font.plainSubstrByWidth(hint,r-l-8),l+4,b-12,hintColor,false);
        }
        if(npc!=null && !inPreview(mx,my))g.drawString(font,"Корпус "+Math.floorMod(facing,360)+"°",l+5,b-12,MUTED,false);
        if (merchantEditor != null && tab.equals("Торговля")) merchantEditor.render(g, mx, my);
        super.render(g,mx,my,pt);
        layerMenu.draw(g,font,layerKey,selectedWear,hiddenPreviewWear.keySet(),mx,my);
        loupe.draw(g,font,mx,my);
    }
    private boolean selectingOnModel(){
        return pickingCenter || pickingFit || tab.equals("Физика") && (choice==null || choice==Choice.CHAIN || choice==Choice.ROOT || choice==Choice.TIP)
                || choice==Choice.PART || choice==Choice.ANCHOR;
    }
    private String selectionHint(){
        if(pickingCenter)return "Центр камеры · щёлкните по кости";
        if(pickingFit)return "Кость украшения · Alt: суставы";
        if(choice==Choice.TIP)return "Выберите кончик · Alt: суставы";
        if(choice==Choice.PART)return "Выберите предмет · Alt: суставы";
        if(choice==Choice.ANCHOR)return "Выберите крепление · Alt: суставы";
        if(choice==Choice.CHAIN)return "Выберите звено цепочки";
        return "Выберите основание · Alt: суставы";
    }
    private StaffPhysicsEditor.Chain containing(StaffPhysicsEditor.Rig rig,String id){
        for(var chain:rig.chains().values())if(chain.bones().contains(id))return chain;
        return null;
    }
    private void pickOnModel(String id){
        if(id.isEmpty())return;
        if(pickingCenter){cameraBone=id;pickingCenter=false;refresh();return;}
        if(pickingFit){
            if(shown.bones.containsKey(id)){style.putString(fitKey()+":bone",id);pickingFit=false;framedModel=null;refresh();}
            return;
        }
        var rig=physicsRig();
        if(choice==Choice.ANCHOR){
            if(shown.canAttach(mountSource,id,new StaffScene(shown,style,0).mounts))selectKey(id);
        }else if(choice==Choice.PART || choice==Choice.TIP)selectKey(id);
        else{
            var chain=containing(rig,id);
            if(chain!=null && choice!=Choice.ROOT){
                chainRoot=chain.root();closeChoices();
            }else if(chain==null && choice!=Choice.CHAIN && rig.chains().size()<32){
                pendingRoot=id;openChoices(Choice.TIP);
            }
        }
    }
    private void drawSelection(GuiGraphics g,StaffScene scene,int mx,int my){
        boolean inside=inPreview(mx,my);
        String hit=inside?picker.hit:"";
        g.pose().pushPose();g.pose().translate(0,0,240);
        if(inside && (hasAltDown() || hit.isEmpty())){
            float nearest=25,depth=Float.NEGATIVE_INFINITY;
            for(var joint:picker.joints.entrySet()){
                var m=joint.getValue();float jx=m.m30(),jy=m.m31(),dx=jx-mx,dy=jy-my,d=dx*dx+dy*dy;
                if(hasAltDown() && d<32*32)dot(g,jx,jy,1,MUTED);
                if(d<nearest || d==nearest && m.m32()>depth){
                    hit=joint.getKey();nearest=d;depth=m.m32();
                }
            }
        }
        previewHit=hit;
        List<String> path=List.of();
        boolean valid=true;
        if(pickingCenter || pickingFit){if(!hit.isEmpty())path=List.of(hit);}
        else if(choice==Choice.TIP){
            path=physicsModel().physicsEditor.path(pendingRoot,hit);
            valid=editablePath(path) && StaffPhysicsEditor.available(scene.rig.chains().values(),path);
            if(!valid)path=List.of(pendingRoot);
        }else if(choice==Choice.ANCHOR){
            valid=shown.canAttach(mountSource,hit,scene.mounts);
            path=valid?List.of(mountSource,hit):List.of(mountSource);
        }else if(tab.equals("Физика")){
            var hovered=containing(scene.rig,hit);
            valid=choice==Choice.ROOT?hovered==null:choice!=Choice.CHAIN || hovered!=null;
            var chain=choice==Choice.CHAIN && hovered!=null?hovered:scene.rig.chains().get(chainRoot);
            if(choice!=Choice.ROOT && chain!=null)path=chain.bones();
        }
        org.joml.Matrix4f previous=null;
        for(int i=0;i<path.size();i++){
            var m=picker.joints.get(path.get(i));
            if(m!=null){
                if(previous!=null){
                    int x0=Math.round(previous.m30()),y0=Math.round(previous.m31());
                    int dx=Math.round(m.m30())-x0,dy=Math.round(m.m31())-y0;
                    int steps=Math.clamp(Math.max(Math.abs(dx),Math.abs(dy)),0,1024);
                    for(int j=1;j<steps;j++)dot(g,x0+dx*(j/(float)steps),y0+dy*(j/(float)steps),0,GOLD);
                }
                dot(g,m.m30(),m.m31(),2,i==0?0xff83cd9f:i==path.size()-1?0xff8fbafd:GOLD);
            }
            previous=m;
        }
        var hover=picker.joints.get(hit);
        if(hover!=null){
            int color=valid?TEXT:AXIS[0];
            dot(g,hover.m30(),hover.m31(),1,color);
            String name=shown.bones.getOrDefault(hit,"");
            int left=x+9,right=split-7;
            name=font.plainSubstrByWidth(name,Math.max(1,right-left));
            int tx=Math.clamp(mx+7,left,Math.max(left,right-font.width(name)));
            g.drawString(font,name,tx,Math.max(y+42,my-12),color,true);
        }
        g.pose().popPose();
    }
    private static void dot(GuiGraphics g,float x,float y,int radius,int color){
        int px=Math.round(x),py=Math.round(y);
        g.fill(px-radius,py-radius,px+radius+1,py+radius+1,color);
    }
    private static final int SCALE_ARM=22;
    private void drawScaleHandle(GuiGraphics g,int mx,int my,int percent){
        var c=picker.center;
        float arm=dragging && initial!=null?SCALE_ARM*percent/(float)initial[0]:SCALE_ARM;
        int x=Math.round(c.x+arm),y=Math.round(c.y-arm);
        if(Math.abs(mx-x)<=5 && Math.abs(my-y)<=5)hoverAxis=0;
        g.pose().pushPose();g.pose().translate(0,0,240);
        int length=Math.min(1024,Math.round(arm));
        for(int j=0;j<length;j++)dot(g,c.x+j,c.y-j,0,GOLD);
        dot(g,x,y,4,dragging || hoverAxis==0?TEXT:GOLD);dot(g,x,y,2,PANEL);
        g.pose().popPose();
    }
    private void drawRings(GuiGraphics g,int mx,int my,boolean arrows){
        var c=picker.center;double nearest=5;
        g.pose().pushPose();g.pose().translate(0,0,240);
        for(int a=0;a<3;a++){
            if(arrows){
                var dir=picker.axes[a]; if(!dir.isFinite())continue;
                for(int j=1;j<=30;j++){
                    int xx=Math.round(c.x+dir.x*j), yy=Math.round(c.y+dir.y*j);
                    double dist=Math.hypot(mx-xx,my-yy);if(dist<nearest){nearest=dist;hoverAxis=a;}
                    int tip=j>=28?3:1;g.fill(xx-tip,yy-tip,xx+tip,yy+tip,AXIS[a]);
                }
                continue;
            }
            Vector3f u=picker.axes[(a+1)%3],v=picker.axes[(a+2)%3];double radius=19+2*a;
            for(int i=0;i<96;i++){
                double f=2*Math.PI*i/96,cos=Math.cos(f),sin=Math.sin(f);
                int xx=Math.round(c.x+(float)(radius*(u.x*cos+v.x*sin))),yy=Math.round(c.y+(float)(radius*(u.y*cos+v.y*sin)));
                double dist=Math.hypot(mx-xx,my-yy);if(dist<nearest){nearest=dist;hoverAxis=a;hoverPhase=f;}
                g.fill(xx,yy,xx+2,yy+2,dragging&&axis==a?0xffffffff:AXIS[a]);
            }
        }
        g.pose().popPose();
    }
    @Override public boolean mouseClicked(double mx,double my,int btn){
        if(sampleField!=null && btn==0 && inPreview(mx,my)){
            sampleX=framebufferX(mx);sampleY=framebufferY(my);
            if(loupe.matches(sampleX,sampleY))applySample(loupe.rgb());
            return true;
        }
        if(altLayers() && canPickWear() && layerMenu.contains(mx,my)){
            var row=layerMenu.row(mx,my);
            if(btn==0 && row!=null){
                if(layerMenu.eyeAt(mx,my)){
                    if(hiddenPreviewWear.remove(row.pack())==null)hiddenPreviewWear.put(row.pack(),row.slot());
                }else if(!hiddenPreviewWear.containsKey(row.pack()) && wearOutline.layer(row.fitKey())!=null)selectWear(row);
            }
            return true;
        }
        if(inPreview(mx,my)){
            if(btn==1){orbiting=true;return true;}
            if(btn==0 && choice==Choice.ACCESSORY){
                if(modelAccessoryPick!=null && modelAccessoryPick.x==(int)mx && modelAccessoryPick.y==(int)my && !modelAccessoryPick.hit.isEmpty()){
                    selectedAccessory=modelAccessoryPick.hit;
                    String query=searchBox.getValue().strip().toLowerCase(Locale.ROOT);
                    if(!shown.accessories.get(selectedAccessory).toLowerCase(Locale.ROOT).contains(query))searchBox.setValue("");
                    updateResults(selectedAccessory);
                }
                return true;
            }
            if(btn==0 && npc!=null && selectingOnModel()){
                if(picker!=null && Math.abs(picker.x-mx)<=2 && Math.abs(picker.y-my)<=2)pickOnModel(previewHit);
                return true;
            }
            if(btn==0 && canPickWear() && altLayers() && layerKey!=null && layerX==(int)mx && layerY==(int)my){
                var layer=wearOutline.layer(layerKey);
                if(layer!=null){selectWear(layer);return true;}
            }
            var hit=canPickWear() && wearPick!=null && Math.abs(wearPick.x-mx)<=2 && Math.abs(wearPick.y-my)<=2
                    ?wearOutline.at((int)wearPick.x,(int)wearPick.y):null;
            wearUnderHandle=null;
            if(btn==0 && hoverAxis<0 && hit!=null){
                selectWear(hit);return true;
            }
            if(btn==0 && fitHandles()){
                if(picker==null || picker.center==null || hoverAxis<0)return true;
                if(hit!=null && !hit.fitKey().equals(fitKey()))wearUnderHandle=hit;
                axis=hoverAxis;grabPhase=hoverPhase;dragFrame=picker;startX=mx;startY=my;
                var fit=StaffWearFit.read(style,fitKey());
                initial=fitMode==2?new int[]{fit.get(6)}:new int[]{fit.get(3*fitMode),fit.get(3*fitMode+1),fit.get(3*fitMode+2)};
                startAngle=fitMode==1?angle(mx,my):0;dragging=true;return true;
            }
            if(btn==0 && npc!=null && tab.equals("Поза") && picker!=null){
                axis=hoverAxis;grabPhase=hoverPhase;
                if(axis<0){if(picker.hit.isEmpty())return true;bone=picker.hit;picker.focus(bone);}
                dragFrame=picker;startX=mx;startY=my;initial=angles().clone();startAngle=angle(mx,my);dragging=true;return true;
            }
        }
        boolean wasChoosing=choice!=null;
        boolean handled=super.mouseClicked(mx,my,btn);
        if(choice!=null && (!wasChoosing || !children().contains(getFocused())))setFocused(searchBox);
        return handled;
    }
    private double angle(double mx,double my){
        if(dragFrame==null || dragFrame.center==null || axis<0)return 0;
        var u=dragFrame.axes[(axis+1)%3];var v=dragFrame.axes[(axis+2)%3];double det=u.x*v.y-v.x*u.y;
        double dx=mx-dragFrame.center.x,dy=my-dragFrame.center.y;
        return Math.abs(det)<.12?Double.NaN:Math.atan2((dy*u.x-dx*u.y)/det,(dx*v.y-dy*v.x)/det);
    }
    @Override public boolean mouseDragged(double mx,double my,int btn,double dx,double dy){
        if(orbiting){orbit+=dx;return true;}
        if(dragging){
            boolean fitting=fitHandles();
            if(wearUnderHandle!=null){
                if(Math.hypot(mx-startX,my-startY)<2)return true;
                wearUnderHandle=null;
            }
            var a=initial.clone();
            if(fitting && fitMode==2){
                double ratio=1+((mx-startX)-(my-startY))/(2*SCALE_ARM);
                a[0]=Math.clamp((int)Math.round(initial[0]*ratio),StaffWearFit.min(6),StaffWearFit.max(6));
            }else if((fitting?fitMode==0:translate) && dragFrame!=null){
                for(int i=0;i<3;i++)if(axis<0 || axis==i){
                    Vector3f u=dragFrame.units[i];if(u==null)continue;
                    double denominator=axis<0?u.lengthSquared():u.x*u.x+u.y*u.y;
                    int steps=fitting?8:4,limit=fitting?StaffWearFit.max(i):256;
                    if(denominator>.01)a[i]=Math.clamp(initial[i]+(int)Math.round(steps*((mx-startX)*u.x+(my-startY)*u.y)/denominator),-limit,limit);
                }
            }else if(axis<0){
                if(dragFrame.rotationDegrees!=null)a=rotateLocal(dragFrame.rotationDegrees,initial,my-startY,mx-startX,0);
            }
            else{
                double delta=Math.toDegrees(angle(mx,my)-startAngle);
                if(!Double.isFinite(delta)){
                    var u=dragFrame.axes[(axis+1)%3];var v=dragFrame.axes[(axis+2)%3];
                    double tx=v.x*Math.cos(grabPhase)-u.x*Math.sin(grabPhase);
                    double ty=v.y*Math.cos(grabPhase)-u.y*Math.sin(grabPhase);
                    delta=Math.toDegrees(((mx-startX)*tx+(my-startY)*ty)/((19+2*axis)*Math.max(.15,tx*tx+ty*ty)));
                }
                if(dragFrame.rotationDegrees!=null)a=rotateLocal(dragFrame.rotationDegrees,initial,axis,delta);
            }
            if(fitting){
                String key=fitKey();var fit=StaffWearFit.read(style,key);
                for(int i=0;i<a.length;i++)fit.set(3*fitMode+i,a[i]);
                fit.store(style,key);
            }else values().putIntArray(bone,a);
            return true;
        }
        return super.mouseDragged(mx,my,btn,dx,dy);
    }
    @Override public boolean mouseReleased(double mx,double my,int btn){
        if(dragging||orbiting){
            boolean fitted=dragging && fitHandles();
            dragging=false;orbiting=false;axis=-1;
            var click=wearUnderHandle;wearUnderHandle=null;
            if(fitted && click!=null && Math.hypot(mx-startX,my-startY)<2){selectWear(click);return true;}
            if(fitted){framedModel=null;refresh();}
            return true;
        }
        return super.mouseReleased(mx,my,btn);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if((inPreview(mx,my) || layerMenu.holds(mx,my)) && altLayers() && canPickWear()){
            boolean held=layerMenu.holds(mx,my);
            if(dragging || orbiting || dy==0 || wearPick==null || !held && (wearPick.x!=(int)mx || wearPick.y!=(int)my))return true;
            if(!held){layerX=(int)mx;layerY=(int)my;}
            var visible=wearOutline.at(layerX,layerY);
            String current=layerKey!=null?layerKey:visible!=null?visible.fitKey():null;
            int steps=(int)Math.copySign(Math.max(1,Math.round(Math.abs(dy))),-dy);
            var next=wearOutline.step(current,steps);
            layerKey=next==null?null:next.fitKey();
            return true;
        }
        if(inPreview(mx,my)){zoom=Math.clamp(zoom+(float)dy*.12f,.4f,2.5f);return true;}
        if(choice!=null && mx>=split){
            int page=Math.clamp(pageIndex-(int)Math.signum(dy),0,pageCount-1);
            if(page!=pageIndex){pageIndex=page;updateResults();}
            return true;
        }
        if(npc!=null && !tab.equals("Поза") && mx>=split){listOffset-=(int)Math.signum(dy);refresh();return true;}
        return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public boolean keyPressed(int key,int scan,int modifiers){
        if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_ALT || key==org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_ALT)layerAlt=true;
        if(sampleField!=null && key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){cancelColorSample();return true;}
        if(pickingFit && key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){pickingFit=false;refresh();return true;}
        if(pickingCenter && key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){pickingCenter=false;refresh();return true;}
        if(choice!=null && key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){closeChoices();return true;}
        return super.keyPressed(key,scan,modifiers);
    }
    @Override public boolean keyReleased(int key,int scan,int modifiers){
        if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_ALT || key==org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_ALT){
            layerAlt=false;if(!hasAltDown()){layerKey=null;layerMenu.close();}
        }
        return super.keyReleased(key,scan,modifiers);
    }
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
    @Override public boolean isPauseScreen(){return false;}
}
