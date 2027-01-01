package com.example.examplemod.client;

import com.example.examplemod.city.KnockdownRules.Action;
import com.example.examplemod.client.hud.KnockdownLayout;
import com.example.examplemod.client.screen.ClientPlayerNames;
import com.example.examplemod.network.KnockdownNetwork.Input;
import com.example.examplemod.network.KnockdownNetwork.View;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class KnockdownClient {
    private KnockdownClient() {}
    private static final int RED = 0xffff6266, MINT = 0xff70e5bb, WHITE = 0xfffff5e9, MUTED = 0xffc7c4c6;
    private static final Map<Integer,View> views = new HashMap<>();
    private static final List<Marker> markers = new ArrayList<>();
    private static Input last = new Input(0,Action.STOP);
    private static long nextBeat;
    private record Marker(int id, float x, float y, int metres, String name) {}

    @EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class Keys {
        private static final KeyMapping HELP = key("key.createcityexpansioncore.knockdown.help",GLFW.GLFW_KEY_H);
        private static final KeyMapping GIVE_UP = key("key.createcityexpansioncore.knockdown.give_up",GLFW.GLFW_KEY_R);
        private static KeyMapping key(String text, int code) {
            return new KeyMapping(text, KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM,code,
                    "key.categories.createcityexpansioncore");
        }
        @SubscribeEvent public static void register(RegisterKeyMappingsEvent event) {
            event.register(HELP);
            event.register(GIVE_UP);
        }
    }

    private static View self(Minecraft mc) {
        return mc.player == null ? null : views.get(mc.player.getId());
    }
    public static boolean wounded(Minecraft mc) {
        return self(mc) != null;
    }
    private static View aimed(Minecraft mc) {
        if (mc.hitResult instanceof EntityHitResult hit && mc.player != null
                && mc.player.distanceToSqr(hit.getEntity()) <= 9) return views.get(hit.getEntity().getId());
        return null;
    }
    public static void accept(View v) {
        var mc = Minecraft.getInstance();
        if (v.remaining() > 0) views.put(v.target(),v);
        else views.remove(v.target());
        if (mc.player != null && mc.player.getId() == v.target()) {
            mc.player.setForcedPose(v.remaining() > 0 ? Pose.SWIMMING : null);
            if (v.remaining() > 0 && mc.screen instanceof AbstractContainerScreen<?>) mc.player.closeContainer();
        }
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        views.clear();
        markers.clear();
        last = new Input(0,Action.STOP);
        nextBeat = 0;
    }
    @SubscribeEvent public static void screen(ScreenEvent.Opening event) {
        if (self(Minecraft.getInstance()) != null && event.getNewScreen() instanceof AbstractContainerScreen<?>)
            event.setCanceled(true);
    }
    @SubscribeEvent public static void move(MovementInputUpdateEvent event) {
        if (self(Minecraft.getInstance()) == null) return;
        event.getInput().jumping = false;
        event.getInput().shiftKeyDown = false;
        event.getEntity().setSprinting(false);
    }
    // Some weapons listen to the mouse before vanilla dispatches interaction keys.
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void mouse(InputEvent.MouseButton.Pre event) {
        var mc = Minecraft.getInstance();
        if (mc.screen == null && event.getAction() == GLFW.GLFW_PRESS
                && (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT || event.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT)
                && self(mc) != null) event.setCanceled(true);
    }

    @SubscribeEvent public static void interact(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();
        if (self(mc) != null || event.isUseItem() && aimed(mc) != null) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        var me = self(mc);
        var target = aimed(mc);
        Input intent = new Input(0,Action.STOP);
        while (Keys.HELP.consumeClick()) {
            if (me != null && mc.screen == null) PacketDistributor.sendToServer(new Input(me.target(),Action.HELP));
        }
        while (Keys.GIVE_UP.consumeClick()) { /* held input only */ }
        if (me != null && Util.getMillis() >= nextBeat && !mc.isPaused()) {
            mc.player.playSound(SoundEvents.WARDEN_HEARTBEAT,0.42f,0.9f);
            nextBeat = Util.getMillis() + 470 + me.remaining() / 2;
        }
        if (mc.screen == null && mc.isWindowActive()) {
            if (me != null && Keys.GIVE_UP.isDown()) intent = new Input(me.target(),Action.GIVE_UP);
            else if (me == null && target != null && mc.options.keyUse.isDown())
                intent = new Input(target.target(),target.ally() ? Action.REVIVE : Action.FINISH);
        }
        if (!intent.equals(last) || intent.action() != Action.STOP && mc.player.tickCount % 2 == 0)
            PacketDistributor.sendToServer(intent);
        last = intent;
    }

    // Project with the actual frame matrices so zoom and third-person cameras stay aligned.
    @SubscribeEvent public static void project(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        markers.clear();
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (var v : views.values()) {
            if (!v.ally() || v.target() == mc.player.getId()) continue;
            var player = mc.level.getEntity(v.target());
            if (player == null) continue;
            var pos = player.getPosition(partial).subtract(event.getCamera().getPosition());
            var clip = new Vector4f((float)pos.x,(float)pos.y + 1.35f,(float)pos.z,1)
                    .mul(event.getModelViewMatrix()).mul(event.getProjectionMatrix());
            if (clip.w <= 0 || Math.abs(clip.x) > clip.w || Math.abs(clip.y) > clip.w) continue;
            markers.add(new Marker(v.target(),(1 + clip.x / clip.w)/2,(1 - clip.y / clip.w)/2,
                    Math.round(mc.player.distanceTo(player)),ClientPlayerNames.display(player.getUUID(),null)));
        }
    }

    private static void plate(GuiGraphics g, int x, int y, int w, int h, int color) {
        int l = x-w/2;
        g.fill(l+2,y+2,l+w+2,y+h+2,0x62000000);
        g.fillGradient(l,y,l+w,y+h,0xf022222b,0xf010121a);
        g.fill(l,y,l+2,y+h,color);
        g.fill(l+2,y,l+w,y+1,0x44ffffff);
        g.fill(l+2,y+h-1,l+w,y+h,0x22ffffff);
    }
    private static void bar(GuiGraphics g,int x,int y,int width,float ratio,int color) {
        int left = x-width/2;
        g.fill(left,y,left+width,y+4,0xff48383f);
        g.fill(left,y,left+Math.round(width*Math.clamp(ratio,0f,1f)),y+4,color);
        for (int i=1;i<10;i++) g.fill(left+i*width/10,y,left+i*width/10+1,y+4,0x990c1018);
    }
    private static void cross(GuiGraphics g, int x,int y,int color) {
        g.fill(x-2,y-6,x+2,y+6,color);
        g.fill(x-6,y-2,x+6,y+2,color);
    }
    private static String clock(int ticks) {
        int seconds = (ticks+19)/20;
        return seconds == 60 ? "01:00" : "00:" + (seconds < 10 ? "0" : "") + seconds;
    }
    private static Component tr(String key, Object... args) {
        return Component.translatable("gui.createcityexpansioncore.knockdown." + key, args);
    }

    private static void centered(GuiGraphics g, Font font, Component text, int x, int y, int width, int color) {
        // Mouse buttons and remapped keys may have much longer names than H and R.
        float scale = Math.min(1f, width / (float) Math.max(1, font.width(text)));
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawCenteredString(font, text, 0, 0, color);
        g.pose().popPose();
    }

    private static void action(GuiGraphics g, Font font, View v, int x, int y) {
        boolean rescue = v.action() == Action.REVIVE || v.action() == Action.STOP && v.ally();
        int color = rescue ? MINT : RED;
        boolean idle = v.action() == Action.STOP;
        Component label = switch (v.action()) {
            case GIVE_UP -> tr("giving_up");
            case REVIVE -> tr("reviving");
            case FINISH -> tr("finishing");
            default -> tr(rescue ? "revive" : "finish", Minecraft.getInstance().options.keyUse.getTranslatedKeyMessage());
        };
        if (!idle) label = tr("progress", label, (v.action().duration - v.elapsed() + 19)/20);
        int width = Math.min(g.guiWidth() - 8, Math.max(164, font.width(label) + 22));
        plate(g,x,y,width,idle ? 22 : 30,color);
        centered(g,font,label,x,y+7,width-12,WHITE);
        if (!idle) bar(g,x,y+20,140,(float)v.elapsed()/v.action().duration,color);
    }

    @SubscribeEvent public static void draw(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || views.isEmpty()) return;
        var g = event.getGuiGraphics();
        var font = mc.font;
        int w = g.guiWidth(), h = g.guiHeight(), x = w/2;
        for (var m : markers) {
            var v = views.get(m.id);
            if (v == null || !v.ally()) continue;
            String name = font.plainSubstrByWidth(m.name,78);
            int width = Math.max(100,font.width(name)+32);
            int mx = Math.clamp(Math.round(m.x*w),width/2+2,w-width/2-2);
            int my = Math.clamp(Math.round(m.y*h)-30,3,h-34);
            plate(g,mx,my,width,28,v.calling() ? WHITE : RED);
            cross(g,mx-width/2+13,my+13,RED);
            g.drawString(font,name,mx-width/2+25,my+4,WHITE);
            g.drawString(font,tr("distance",clock(v.remaining()),m.metres),mx-width/2+25,my+16,RED);
        }
        var me = self(mc);
        if (me == null) {
            var v = aimed(mc);
            if (v != null) action(g,font,v,x,h/2+17);
            return;
        }
        double pulse = (1 + Math.cos(Util.getMillis()*0.008))/2;
        int edge = (int)(90 + pulse*45 + (1200-me.remaining())*0.04) << 24 | 0x680917;
        g.fillGradient(0,0,w,h/4,edge,0x00680917);
        g.fillGradient(0,h*3/4,w,h,0x00680917,edge);
        int y = KnockdownLayout.at(w,h).top();
        plate(g,x,y,KnockdownLayout.WIDTH,KnockdownLayout.HEIGHT,RED);
        cross(g,x-99,y+15,RED);
        g.drawString(font,tr("title"),x-85,y+11,WHITE);
        g.pose().pushPose();
        g.pose().translate(x+48,y+8,0);
        g.pose().scale(1.6f,1.6f,1);
        g.drawString(font,clock(me.remaining()),0,0,RED);
        g.pose().popPose();
        bar(g,x,y+28,204,me.remaining()/1200f,RED);
        centered(g,font,tr(me.calling() ? "called" : "wait"),x,y+39,210,WHITE);
        var keys = tr("keys", Keys.HELP.getTranslatedKeyMessage(), Keys.GIVE_UP.getTranslatedKeyMessage(),
                (Action.GIVE_UP.duration + 19) / 20);
        centered(g,font,keys,x,y+53,210,MUTED);
        if (me.action() != Action.STOP) action(g,font,me,x,h/2+12);
    }
}
