package com.example.examplemod.client.screen;

import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarView.Battle;
import com.example.examplemod.client.map.WarFrontOverlay;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.PoliticalAtlas.tr;

/** Advice is based on the server's chosen side and target, never on a map click. */
final class BattleGuide {
    private BattleGuide() {}

    static String hint(WarFrontOverlay front,Battle b) {
        if (b==null || front.view()==null) return "intro";
        var own=front.view().own();
        if (!b.involves(own)) return "watch";
        if (b.target()!=null && !front.view().dimension().equals(b.target().dimension())) return "remote";
        return switch (b.phase()) {
            case PREPARE -> "prepare";
            case PAUSED -> "pause";
            case READY -> front.candidates(b).isEmpty()?"elsewhere":"ready";
            case ATTACK -> {
                boolean attacker=b.turn().equals(own);
                if (b.defenders()>0) yield attacker?"contest":"block";
                yield attacker?"hold":"defend";
            }
            default -> "intro";
        };
    }

    static void draw(GuiGraphics g,Font f,WarFrontOverlay front,Battle b,int x,int y,int w,int h) {
        if (h<14) return;
        String hint=hint(front,b);
        boolean watcher=hint.equals("watch") || b==null && front.view()!=null && front.view().own()==null;
        boolean defence=hint.equals("block") || hint.equals("defend");
        boolean small=h<110 || w<158;
        int n=small?3:h>=195?5:3;
        int head=small?0:17;
        if (!small) {
            g.drawString(f,WorldMapChrome.fit(f,tr(watcher?"help.observe":"help.title"),w),x,y+1,ACCENT,false);
            g.fill(x,y+13,x+w,y+14,EDGE);
        }
        int row=Math.max(1,Math.min(49,(h-head)/n));
        for (int i=0;i<n;i++) {
            int top=y+head+i*row;
            String key=switch(i) {
                case 0 -> watcher?"watch":"enter";
                case 1 -> watcher?"timer":defence?"stop":"hold";
                case 2 -> watcher?"blocked":defence?"drive":"contest";
                case 3 -> "reset";
                default -> "title_rights";
            };
            boolean active=i==0 && (b==null || b.phase()!=WarView.Phase.ATTACK)
                    || b!=null && b.phase()==WarView.Phase.ATTACK && i==(b.defenders()>0?2:1);
            if (row<11) continue;
            int textX=x+(small?13:21);
            Component text=tr("help."+key+(small?".short":""));
            int width=x+w-textX-2;
            if (active) WorldMapChrome.rounded(g,x,top,w,row-2,3,INSET);
            int pad=row>=26?4:1;
            g.drawString(f,Integer.toString(i+1),x+(small?2:6),top+pad,active?ACCENT:MUTED,false);
            int maxLines=Math.max(1,(row-pad-2)/f.lineHeight);
            var lines=f.split(text,width);
            if (lines.size()>maxLines) {
                var shortLabel=tr("help."+key+".short");
                lines=f.split(shortLabel,width);
            }
            for (int j=0;j<Math.min(lines.size(),maxLines);j++)
                g.drawString(f,lines.get(j),textX,top+pad+j*f.lineHeight,active?0xffffedc5:TEXT,false);
        }
        int left=h-head-n*row;
        if (left>=22) {
            int bottom=y+h-left;
            g.fill(x,bottom,x+w,bottom+1,EDGE);
            var lines=f.split(tr("help.map"),w);
            for (int i=0;i<lines.size() && 6+(i+1)*f.lineHeight<=left;i++)
                g.drawString(f,lines.get(i),x,bottom+6+i*f.lineHeight,MUTED,false);
        }
    }

    static void speaker(GuiGraphics g,int x,int y,boolean enabled) {
        int ink=enabled?ACCENT:MUTED;
        g.fill(x-6,y-2,x-3,y+3,ink);
        for (int i=0;i<4;i++) g.fill(x-3+i,y-i-2,x-2+i,y+i+3,ink);
        if (enabled) {
            g.fill(x+2,y-2,x+3,y+3,ink);
            g.fill(x+4,y-4,x+5,y-2,ink);
            g.fill(x+5,y-2,x+6,y+3,ink);
            g.fill(x+4,y+3,x+5,y+5,ink);
        } else for (int i=-2;i<=2;i++) {
            g.fill(x+4+i,y+i,x+5+i,y+i+1,ink);
            g.fill(x+4+i,y-i,x+5+i,y-i+1,ink);
        }
    }
}
