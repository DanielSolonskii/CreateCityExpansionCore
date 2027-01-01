package com.example.examplemod.client.hud;

import com.example.examplemod.client.screen.CommunityPalette;
import com.example.examplemod.client.screen.NewYearHeader;
import com.example.examplemod.hud.TabCityLabel;
import com.example.examplemod.mixin.BossHealthOverlayAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import java.util.*;

/** A quiet tab roster, with city colour confined to the city column. */
public final class QuietPlayerTab {
    private static final int TEXT=CommunityPalette.TEXT, MUTED=CommunityPalette.MUTED;
    private static final int COPPER=CommunityPalette.ACCENT, LINE=CommunityPalette.EDGE;
    private QuietPlayerTab() {}

    public static List<PlayerInfo> sorted(List<PlayerInfo> source) {
        var mc=Minecraft.getInstance();
        var own=mc.player==null||mc.getConnection()==null?null:mc.getConnection().getPlayerInfo(mc.player.getUUID());
        var city=own==null?null:TabCityLabel.read(own.getTabListDisplayName());
        var players=new ArrayList<>(source);
        players.sort(Comparator.comparingInt((PlayerInfo info)->{
            var other=TabCityLabel.read(info.getTabListDisplayName());
            return city!=null&&other!=null&&city.id().equals(other.id())?0:1;
        }).thenComparing(info->playerName(info),String.CASE_INSENSITIVE_ORDER)
                .thenComparing(info->info.getProfile().getId()));
        return players;
    }

    private static String playerName(PlayerInfo info) {
        return com.example.examplemod.client.screen.ClientPlayerNames.online(info);
    }

    public static Component hints() {
        var result=Component.empty();
        for(var key:Minecraft.getInstance().options.keyMappings) {
            String label=switch(key.getName()) {
                case "key.createcityexpansioncore.open_world_map" -> "gui.createcityexpansioncore.tab.map";
                case "key.createcityexpansioncore.logistics" -> "gui.createcityexpansioncore.tab.logistics";
                default -> null;
            };
            if(label==null||key.isUnbound())continue;
            if(!result.getString().isEmpty())result.append(" · ");
            result.append(Component.translatable(label)).append(" [").append(key.getTranslatedKeyMessage()).append("]");
        }
        return result.withStyle(style->style.withColor(MUTED & 0xFFFFFF));
    }

    public static void render(GuiGraphics g,List<PlayerInfo> players,Component header) {
        var mc=Minecraft.getInstance();var font=mc.font;
        int nameWidth=76,cityWidth=76;
        for(var info:players) {
            nameWidth=Math.max(nameWidth,Math.min(120,font.width(playerName(info))));
            var city=TabCityLabel.read(info.getTabListDisplayName());
            if(city!=null)cityWidth=Math.max(cityWidth,Math.min(120,font.width(city.name())));
        }
        int cellWidth=16+nameWidth+18+cityWidth+26;
        int bosses=((BossHealthOverlayAccessor)mc.gui.getBossOverlay()).ccec$events().size();
        var layout=QuietTabLayout.calculate(g.guiWidth(),g.guiHeight(),players.size(),cellWidth,bosses);
        g.pose().pushPose();
        try {
            g.pose().translate(layout.x(),layout.y(),0);g.pose().scale(layout.scale(),layout.scale(),1);
            int w=layout.width(),h=layout.height();
            g.fill(0,0,w,h,0xF1000000 | (CommunityPalette.INSET & 0xFFFFFF));
            NewYearHeader.draw(g,1,1,w-2);
            g.renderOutline(0,0,w,h,LINE);
            int titleX=1+NewYearHeader.TITLE_X;
            g.drawString(font,"RE:CREATED",titleX,13,NewYearHeader.GOLD,false);
            String[] headerLines=header.getString().split("\n",2);
            String stats=headerLines.length>1?headerLines[1]:"";
            // Header and footer never enlarge the player columns.
            stats=fit(font,stats,w-12-titleX-font.width("RE:CREATED")-14);
            int statsX=w-12-font.width(stats);
            if(!stats.isEmpty())g.fill(statsX-9,14,statsX-5,18,0xFF75D7AE);
            g.drawString(font,stats,statsX,13,TEXT,false);
            for(int col=0;col<layout.columns();col++){
                int left=12+col*cellWidth;
                if(col>0)g.fill(left-7,35,left-6,h-30,LINE);
                g.drawString(font,Component.translatable("gui.createcityexpansioncore.tab.player"),left,37,MUTED,false);
                g.drawString(font,Component.translatable("gui.createcityexpansioncore.tab.city_header"),left+34+nameWidth,37,MUTED,false);
            }
            g.fill(12,48,w-12,49,LINE);
            var self=mc.player==null?null:mc.player.getUUID();
            for(int i=0;i<players.size();i++) {
                var info=players.get(i);int column=i/layout.rows(),row=i%layout.rows();
                int x=12+column*cellWidth,y=55+row*15;
                boolean mine=info.getProfile().getId().equals(self);
                if(mine || row%2==1)g.fill(x-4,y-3,x+cellWidth-2,y+11,mine?CommunityPalette.SELECTED:CommunityPalette.SURFACE);
                if(mine)g.fill(x-5,y-3,x-3,y+11,COPPER);
                PlayerFaceRenderer.draw(g,info.getSkin(),x,y-1,10);
                var name=Component.literal(fit(font,playerName(info),nameWidth));
                boolean spectator=info.getGameMode()==GameType.SPECTATOR;
                name.withStyle(style->style.withItalic(spectator));
                g.drawString(font,name,x+16,y,mine?COPPER:spectator?MUTED:TEXT,false);
                var city=TabCityLabel.read(info.getTabListDisplayName());
                int cityX=x+34+nameWidth;
                if(city!=null){
                    g.fill(cityX-9,y+1,cityX-4,y+7,0xFF000000|city.rgb());
                    g.drawString(font,fit(font,city.name(),cityWidth),cityX,y,TEXT,false);
                }else g.drawString(font,"—",cityX,y,MUTED,false);
                ping(g,x+cellWidth-16,y,info.getLatency());
            }
            g.fill(12,h-25,w-12,h-24,LINE);
            g.drawString(font,fit(font,hints().getString(),w-24),12,h-16,MUTED,false);
        } finally { g.pose().popPose(); }
    }

    private static String fit(Font font,String text,int width) {
        if(font.width(text)<=width)return text;
        return font.plainSubstrByWidth(text,Math.max(0,width-font.width("…")))+"…";
    }

    private static void ping(GuiGraphics g,int x,int y,int latency) {
        int bars=latency<0?0:latency<150?4:latency<300?3:latency<600?2:1;
        int colour=latency<0?MUTED:latency>=600?0xFFE88572:latency>=300?COPPER:0xFF75D7AE;
        for(int i=0;i<4;i++)g.fill(x+i*3,y+7-i*2,x+i*3+2,y+9,i<bars?colour:LINE);
    }
}
