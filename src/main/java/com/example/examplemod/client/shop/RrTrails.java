package com.example.examplemod.client.shop;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.shop.RrProduct;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

final class RrTrails {
    private static final int[] SPECTRUM = {0xff5d68,0xffad48,0xffee72,0x71ed92,0x68dfff,0x7487ff,0xd584ff};
    private static final DustParticleOptions[] RAINBOW = new DustParticleOptions[SPECTRUM.length];
    private static final DustParticleOptions BLUE = dust(0x56efff), PURPLE = dust(0xde73ff);
    static {
        for (int i=0; i<SPECTRUM.length; i++) RAINBOW[i] = dust(SPECTRUM[i]);
    }

    private static DustParticleOptions dust(int rgb) {
        return new DustParticleOptions(new Vector3f((rgb>>16)/255f, (rgb>>8 & 255)/255f, (rgb & 255)/255f), .85f);
    }

    static void step(AbstractClientPlayer player, RrProduct trail, double dx, double dz) {
        int tick = player.tickCount;
        double x = player.getX() - dx*.3, y = player.getY(), z = player.getZ() - dz*.3;
        var level = player.level();
        if (trail == RrProduct.HELIX) {
            double sway = .26*Math.cos(tick*.48), rise = .18*Math.sin(tick*.48);
            level.addParticle(BLUE, x-sway*dz,y+.30+rise,z+sway*dx,0,0,0);
            level.addParticle(PURPLE, x+sway*dz,y+.30-rise,z-sway*dx,0,0,0);
            return;
        }
        if (trail == RrProduct.RAINBOW) {
            // Interleave the stripes to keep the particle budget below four per tick on average.
            double wave = .06*Math.sin(tick*.35);
            for (int i=tick&1; i<RAINBOW.length; i+=2) {
                level.addParticle(RAINBOW[i],x,y+.14+wave+(RAINBOW.length-1-i)*.055,z,0,0,0);
            }
            return;
        }
        if (tick%4 != 0) return;
        double side = tick%8 == 0 ? .13 : -.13;
        ParticleOptions particle = switch (trail) {
            case SPARKS -> ParticleTypes.SMALL_FLAME;
            case FROST -> ParticleTypes.SNOWFLAKE;
            case BLOSSOM -> ParticleTypes.CHERRY_LEAVES;
            case STEAM -> ParticleTypes.POOF;
            default -> null;
        };
        if (particle == null) return;
        double height = trail == RrProduct.BLOSSOM ? .65 : .12;
        level.addParticle(particle, x-side*dz, y+height, z+side*dx, 0, trail==RrProduct.STEAM ? .065 : .025, 0);
    }

    /** A moving sample in the shop is local to the panel, including when the player stands still. */
    static void preview(GuiGraphics g, RrProduct trail, int cx, int cy, int width, int height) {
        float t = CommunityFx.reduced ? 0 : (Util.getMillis()%60000)/50f;
        int span = width-34;
        int count = trail==RrProduct.HELIX || trail==RrProduct.RAINBOW ? 30 : 15;
        for (int i=0; i<count; i++) {
            float phase = (i+t*.38f)%count/count;
            int x = cx+Math.round((.5f-phase)*span);
            int y = cy+Math.round((.5f-phase)*height*.32f);
            int size = 1+Math.round((1-phase)*width/48f);
            float wave = Mth.sin(phase*14+t*.12f);
            if (trail == RrProduct.HELIX) {
                int offset = Math.round(wave*height*.14f);
                dot(g,x,y+offset,size,0x56efff);
                dot(g,x,y-offset,size,0xde73ff);
            } else if (trail == RrProduct.RAINBOW) {
                for (int stripe=0; stripe<SPECTRUM.length; stripe++) {
                    int offset = (stripe-3)*Math.max(2,width/54);
                    dot(g,x,y+offset+Math.round(wave*height*.075f),size,SPECTRUM[stripe]);
                }
            } else {
                int offset = Math.round(Mth.sin(i*17.3f+t*.07f)*height*.12f);
                int rgb = switch (trail) {
                    case BLOSSOM -> i%2==0 ? 0xff89ad : 0xffd0dc;
                    case STEAM -> i%2==0 ? 0x92a2b6 : 0xdbe4ea;
                    case SPARKS -> i%2==0 ? 0xffb13b : 0xffe98e;
                    default -> i%2==0 ? 0x9ceaff : 0xd7faff;
                };
                if (trail == RrProduct.STEAM) size = 3+Math.round(phase*width/17f);
                dot(g,x,y+offset,size,rgb);
                if (trail==RrProduct.BLOSSOM) dot(g,x+size/2,y+offset-size/2,size,0xffbad4);
                if (trail==RrProduct.FROST || trail==RrProduct.SPARKS) {
                    g.hLine(x-size,x+size,y+offset,0xff000000|rgb);
                    g.vLine(x,y+offset-size-1,y+offset+size+1,0xff000000|rgb);
                }
            }
        }
    }

    private static void dot(GuiGraphics g,int x,int y,int size,int rgb) {
        int u = x-size/2, v = y-size/2;
        g.fill(u-1,v-1,u+size+1,v+size+1,0x35000000|rgb);
        g.fill(u,v,u+size,v+size,0xff000000|rgb);
    }
}
