package com.example.examplemod.client.render;

import com.example.examplemod.machine.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Draws only the inset face of an actual placed block; never substitutes the structure's geometry. */
public final class MachineDisplayRenderer<T extends BlockEntity> implements BlockEntityRenderer<T> {
    private static final ResourceLocation SYMBOLS = ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "textures/block/machine_symbols.png");
    public MachineDisplayRenderer(BlockEntityRendererProvider.Context context) {}

    @Override public void render(T entity, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (!(entity instanceof MachineDisplaySource display)) return;
        var t = display.telemetry();
        var role = display.displayRole();
        if (role != MachineDisplaySource.Role.CONTROLLER && !t.assembled()) return;
        Direction facing = entity.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        pose.pushPose();
        pose.translate(.5,.5,.5);
        pose.mulPose(Axis.YP.rotationDegrees(switch (facing) { case EAST -> 90; case SOUTH -> 0; case WEST -> 270; default -> 180; }));
        pose.translate(0,0,.501);
        pose.scale(1/128F, -1/128F, 1/128F);
        var bound=entity instanceof MachineDisplayBlockEntity screen?screen.boundController():null;
        var panel=panels.computeIfAbsent(entity,ignored->new Panel());
        Object stock=null;
        int population=0;
        boolean input=false;
        if(bound instanceof com.example.examplemod.livestock.FishFarm farm){
            population=farm.population();
            input=farm.inputScreen(entity.getBlockPos());
            stock=farm.herdName();
        }else if(bound instanceof com.example.examplemod.agro.Lab lab){
            stock=lab.supplies();
            input=lab.waterLeft();
        }else if(bound instanceof com.example.examplemod.sawmill.MillMachine dome){
            input=dome.greenhouse(entity.getBlockPos())!=null;
        }
        var language=net.minecraft.locale.Language.getInstance();
        var type=bound==null?null:bound.getType();
        if(panel.role!=role || panel.type!=type || panel.language!=language || panel.input!=input
                || panel.population!=population || !java.util.Objects.equals(stock,panel.stock) || !t.equals(panel.data)){
            panel.commands.clear();
            compose(entity,t,role,bound,new PoseStack(),panel.commands);
            panel.role=role;
            panel.type=type;
            panel.language=language;
            panel.data=t;
            panel.input=input;
            panel.population=population;
            panel.stock=stock;
        }
        for(var command:panel.commands)command.draw(pose.last(),buffers,panel.scratch);
        pose.popPose();
    }

    private interface Command {
        void draw(PoseStack.Pose base,MultiBufferSource out,org.joml.Matrix4f scratch);
    }

    // Renderer lifetime follows resource reloads. Commands never retain an entity or its level.
    private final java.util.Map<T,Panel> panels=new java.util.WeakHashMap<>();
    private static final class Panel {
        final java.util.List<Command> commands=new java.util.ArrayList<>();
        final org.joml.Matrix4f scratch=new org.joml.Matrix4f();
        MachineTelemetry data;
        MachineDisplaySource.Role role;
        Object type,language,stock;
        int population;
        boolean input;
    }

    private void compose(T entity,MachineTelemetry t,MachineDisplaySource.Role role,BlockEntity bound,
                         PoseStack pose,java.util.List<Command> buffers){
        if (role == MachineDisplaySource.Role.CONTROLLER) {
            if (t.product() != null && BuiltInRegistries.ITEM.containsKey(t.product())) {
                var stack = new ItemStack(BuiltInRegistries.ITEM.get(t.product()));
                var model = Minecraft.getInstance().getItemRenderer().getModel(stack, entity.getLevel(), null, 0);
                var sprite = model.getParticleIcon();
                quad(pose, buffers, InventoryMenu.BLOCK_ATLAS, -37, -24, 30, 30, 0xffffffff,
                        sprite.getU0(), sprite.getV0(), sprite.getU1(), sprite.getV1());
            } else text(pose, buffers, "?", -24,-12,0xffb8c6ad);
            int icon = switch (t.status()) {
                case INCOMPLETE -> 0; case NO_POWER -> 2; case READY -> 3;
                case WARNING -> 1; case UNSAFE, NO_DEPOSIT -> 4;
            };
            icon(pose,buffers,icon,8,-24,32);
            text(pose,buffers,"T"+t.tier(),-40,23,0xff9fb397);
            String state = MachineDisplaySource.stateLabel(t).getString();
            text(pose,buffers,Minecraft.getInstance().font.plainSubstrByWidth(state,68),-21,23,0xff9fb397);
        } else if (entity instanceof MachineDisplayBlockEntity panel
                && bound instanceof com.example.examplemod.sawmill.MillMachine dome
                && dome.greenhouse(entity.getBlockPos())!=null) {
            var font=Minecraft.getInstance().font;
            var prod=t.production();
            String name="—";
            if(t.product()!=null && BuiltInRegistries.ITEM.containsKey(t.product())){
                var item=BuiltInRegistries.ITEM.get(t.product());
                name=item.getDescription().getString();
                var sprite=Minecraft.getInstance().getItemRenderer().getModel(new ItemStack(item),entity.getLevel(),null,0).getParticleIcon();
                quad(pose,buffers,InventoryMenu.BLOCK_ATLAS,-9,-31,18,18,0xffffffff,
                        sprite.getU0(),sprite.getV0(),sprite.getU1(),sprite.getV1());
            }
            fit(pose,buffers,name,-42,84,0xffffda97);
            text(pose,buffers,"<",-37,-25,0xff94efbd);
            text(pose,buffers,">",31,-25,0xff94efbd);
            fit(pose,buffers,(int)prod.perMinute()+"/min   "+prod.stored()+"/"+prod.capacity(),-10,84,0xffbbe3ec);
            bar(pose,buffers,-40,1,prod.progress());
            fit(pose,buffers,t.message(),14,84,0xffefcf89);
            fit(pose,buffers,t.state().equals("PAUSED")?"[ > ]":"[ II ]",30,80,0xff94efbd);
        } else if (entity instanceof com.example.examplemod.machine.MachineDisplayBlockEntity screen
                && bound instanceof com.example.examplemod.livestock.FishFarm fishery) {
            boolean input=fishery.inputScreen(entity.getBlockPos());
            var prod=t.production();
            var title=Component.translatable(input?"fishery.feed":"fishery.output").getString();
            text(pose,buffers,title,-40,-38,0xffffd48c);
            String name=t.product()==null?"—":net.minecraft.core.registries.BuiltInRegistries.ITEM.get(t.product()).getDescription().getString();
            if(!fishery.herdName().isEmpty())name=Component.translatable(input?fishery.herdName():"poultry.products").getString();
            if(fishery.isPoultry())name=Component.translatable(input?"entity.minecraft.chicken":"poultry.products").getString();
            var font=Minecraft.getInstance().font;
            text(pose,buffers,font.plainSubstrByWidth(name,80),-40,-21,0xff9ddfea);
            text(pose,buffers,input?fishery.population()+" / "+fishery.populationLimit():String.format(java.util.Locale.ROOT,"%.1f / min",prod.perMinute()),-40,-6,0xffebefdc);
            bar(pose,buffers,-40,10,input?(double)fishery.population()/fishery.populationLimit():prod.progress());
            text(pose,buffers,font.plainSubstrByWidth(t.message(),80),-40,25,0xffaed69d);
        } else if (entity instanceof com.example.examplemod.machine.MachineDisplayBlockEntity screen
                && bound instanceof com.example.examplemod.agro.Lab lab) {
            var stock=lab.supplies();
            text(pose,buffers,Component.translatable("agrolab.input").getString(),-40,-40,0xffffd48c);
            supply(pose,buffers,"stone",stock.limestone(),1,-23);
            supply(pose,buffers,"compost",stock.compost(),1,-9);
            supply(pose,buffers,"water",stock.water()/1000,1,5);
            bar(pose,buffers,-40,18,t.production().progress());
            var left=Component.translatable(lab.waterLeft() ? "agrolab.water_left" : "agrolab.left").getString();
            var right=Component.translatable(lab.waterLeft() ? "agrolab.product_right" : "agrolab.right").getString();
            var font=Minecraft.getInstance().font;
            float scale=Math.min(1f,72f/(font.width(left)+font.width(right)));
            pose.pushPose();
            pose.translate(0,33,0);
            pose.scale(scale,scale,1);
            text(pose,buffers,left,-40/scale,0,lab.waterLeft()?0xff7bceff:0xffb8e879);
            text(pose,buffers,right,40/scale-font.width(right),0,lab.waterLeft()?0xffb8e879:0xff7bceff);
            pose.popPose();
        } else if (com.example.examplemod.defense.DefenseMachine.PRODUCT.equals(t.product())) {
            int minutes=t.production().stored();
            int tint=com.example.examplemod.defense.WardLights.color(t);
            fit(pose,buffers,MachineDisplaySource.stateLabel(t).getString(),-36,80,tint);
            text(pose,buffers,"T"+t.tier(),-40,-18,0xffeeeece);
            String floor="Y ≥ "+com.example.examplemod.defense.DefenseBattery.floor(t.tier());
            text(pose,buffers,floor,40-Minecraft.getInstance().font.width(floor),-18,0xffb8c6ad);
            pose.pushPose();
            pose.scale(1.6f,1.6f,1);
            fit(pose,buffers,String.format(java.util.Locale.ROOT,"%02d:%02d",minutes/60,minutes%60),0,49,tint);
            pose.popPose();
            for(int i=0;i<16;i++){
                int color=i*360<minutes?tint:0xff35413b;
                rect(pose,buffers,-40+5*i,24,4,7,color,80,0,1,1);
            }
        } else if (role == MachineDisplaySource.Role.ENERGY) {
            icon(pose,buffers,t.status()==MachineTelemetry.Status.UNSAFE ? 4 : 1,-40,-39,24);
            text(pose,buffers,"T"+t.tier(),22,-32,0xffb8c6ad);
            int color = t.status()==MachineTelemetry.Status.READY ? 0xff79b95a
                    : t.status()==MachineTelemetry.Status.UNSAFE ? 0xffd14f3b : 0xffd1a24f;
            double voltageFraction = t.power().minVoltage() <= 0 ? 0
                    : t.power().voltage() / t.power().minVoltage();
            bar(pose,buffers,-40,0,voltageFraction);
            text(pose,buffers,Math.round(voltageFraction*100)+"%",-12,21,color);
        } else {
            if (com.example.examplemod.crystal.CrystalMineral.isProduct(t.product())) {
                int seconds = (int) Math.ceil(t.production().cycleSeconds() * (1 - t.production().progress()));
                text(pose,buffers,String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60),-40,-38,0xffdab4ff);
                bar(pose,buffers,-40,-23,t.production().progress());
                text(pose,buffers,Minecraft.getInstance().font.plainSubstrByWidth(t.message(),82),-40,-6,0xffe7d8f5);
            } else if (t.production().continuous()) {
                text(pose,buffers,Component.translatable("gui.createcityexpansioncore.machine.logs_per_minute",
                        Math.round(t.production().perMinute())).getString(),-40,-32,0xffb8c6ad);
            } else {
                text(pose,buffers,Component.translatable("gui.createcityexpansioncore.machine.cycle_short").getString(),-40,-39,0xffb8c6ad);
                bar(pose,buffers,-40,-25,t.production().progress());
            }
            if (!com.example.examplemod.crystal.CrystalMineral.isProduct(t.product()))
                text(pose,buffers,Component.translatable("gui.createcityexpansioncore.machine.output_short").getString(),-40,0,0xffb8c6ad);
            bar(pose,buffers,-40,14,t.production().fullness());
        }
    }
    private static void supply(PoseStack pose, java.util.List<Command> buffers, String key, int count, int required, int y) {
        String number=Integer.toString(count);
        text(pose,buffers,Component.translatable("agrolab."+key).getString(),-40,y,0xffd1ddc6);
        text(pose,buffers,number,40-Minecraft.getInstance().font.width(number),y,count>=required?0xff85ed91:0xffff846c);
    }

    private static void fit(PoseStack pose,java.util.List<Command> buffers,String value,int y,int width,int color){
        int pixels=Minecraft.getInstance().font.width(value);
        float scale=Math.min(1f,(float)width/Math.max(1,pixels));
        pose.pushPose();
        pose.translate(0,y,0);
        pose.scale(scale,scale,1);
        text(pose,buffers,value,-pixels*.5f,0,color);
        pose.popPose();
    }
    private static void text(PoseStack pose, java.util.List<Command> buffers, String text, float x, float y, int color) {
        var local=new org.joml.Matrix4f(pose.last().pose()).translate(0,0,.02f);
        buffers.add((base,out,scratch)->Minecraft.getInstance().font.drawInBatch(text,x,y,color,false,
                scratch.set(base.pose()).mul(local),out,net.minecraft.client.gui.Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT));
    }
    private static void bar(PoseStack pose, java.util.List<Command> buffers, float x, float y, double fraction) {
        rect(pose,buffers,x,y,80,10,0xff171b18,80,0,1,1);
        pose.pushPose(); pose.translate(0,0,.01);
        int filled = (int)Math.round(20 * Math.clamp(fraction,0,1));
        for (int segment = 0; segment < 20; segment++) {
            int color = segment < filled ? 0xff14d524 : 0xffef2820;
            rect(pose,buffers,x+1+segment*4,y+1,2,8,color,80,0,1,1);
        }
        pose.popPose();
    }
    private static void icon(PoseStack pose, java.util.List<Command> buffers, int index, float x, float y, float size) {
        rect(pose,buffers,x,y,size,size,0xffffffff,index*16,0,16,16);
    }
    private static void rect(PoseStack pose, java.util.List<Command> buffers, float x, float y, float w, float h,
                             int color, float u, float v, float uw, float vh) {
        quad(pose, buffers, SYMBOLS, x, y, w, h, color, u / 128, v / 16, (u + uw) / 128, (v + vh) / 16);
    }

    private static void quad(PoseStack pose, java.util.List<Command> buffers, ResourceLocation texture,
                             float x, float y, float w, float h, int color, float u0, float v0, float u1, float v1) {
        var local=pose.last().pose();
        // Rectangles use only local translation and axis-aligned scale.
        float left=local.m00()*x+local.m30(), top=local.m11()*y+local.m31(), z=local.m32();
        float right=left+local.m00()*w, bottom=top+local.m11()*h;
        var layer=RenderType.entityTranslucent(texture);
        buffers.add((p,out,scratch)->{
            var consumer=out.getBuffer(layer);
            consumer.addVertex(p,left,top,z).setColor(color).setUv(u0,v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(p,0,0,1);
            consumer.addVertex(p,left,bottom,z).setColor(color).setUv(u0,v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(p,0,0,1);
            consumer.addVertex(p,right,bottom,z).setColor(color).setUv(u1,v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(p,0,0,1);
            consumer.addVertex(p,right,top,z).setColor(color).setUv(u1,v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(p,0,0,1);
        });
    }
}
