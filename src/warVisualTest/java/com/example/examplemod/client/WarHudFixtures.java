package com.example.examplemod.client;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.WarView.Phase;
import com.example.examplemod.network.WarSignal;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;

public final class WarHudFixtures {
    private WarHudFixtures() {}
    private record View(BlockPos feet,float yaw,float pitch,int xSign,int zSign) {}
    private static View original,view;
    private static int retries;

    /** Choose open real terrain, looking diagonally at the nearest grid corner from inside the plot. */
    private static View clearing(Level world,BlockPos start) {
        int best=Integer.MIN_VALUE;
        View result=null;
        for (int dx=-74;dx<=74;dx++) for (int dz=-74;dz<=74;dz++) {
            int x=start.getX()+dx,z=start.getZ()+dz;
            int u=Math.floorMod(x,50),v=Math.floorMod(z,50);
            int ax=Math.min(u,49-u),az=Math.min(v,49-v);
            if (ax<4 || ax>9 || az<4 || az>9 || !world.hasChunkAt(start.offset(dx,0,dz))) continue;
            int y=world.getHeight(Heightmap.Types.MOTION_BLOCKING,x,z);
            var feet=new BlockPos(x,y,z);
            var soil=world.getBlockState(feet.below());
            if (!soil.is(Blocks.GRASS_BLOCK) && !soil.is(Blocks.DIRT) && !soil.is(Blocks.STONE)
                    && !soil.is(Blocks.SAND) && !soil.is(Blocks.PODZOL)) continue;
            if (!world.isEmptyBlock(feet.above())) continue;
            int sx=u<25?-1:1,sz=v<25?-1:1;
            int score=60-(Math.abs(dx)+Math.abs(dz))/4;
            for (int a=-2;a<=16;a+=2) for (int b=-2;b<=16;b+=2) {
                var ahead=feet.offset(a*sx,0,b*sz);
                if (!world.hasChunkAt(ahead)) {score-=6;continue;}
                int height=world.getHeight(Heightmap.Types.MOTION_BLOCKING,ahead.getX(),ahead.getZ());
                if (height>y+1) score-=a+b<=12?12:2;
                else if (height==y) score+=a+b<=14?4:1;
                else if (height<y) score++;
            }
            if (score>best) {
                best=score;
                result=new View(feet,(float)Math.toDegrees(Math.atan2(-sx,sz)),10f,sx,sz);
            }
        }
        if (result==null) throw new AssertionError("No accessible open corner in local HUD world");
        return result;
    }

    private static void face(View pose) {
        var client=Minecraft.getInstance();
        var server=client.getSingleplayerServer();
        var test=System.getProperty("ccec.qa.war");
        if (server==null || test==null || !server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize()
                .equals(java.nio.file.Path.of(test,"saves","WarQA").toAbsolutePath().normalize()))
            throw new AssertionError("Expected disposable WarQA world");
        var id=client.player.getUUID();
        server.execute(()->{
            var player=server.getPlayerList().getPlayer(id);
            if (player!=null) player.connection.teleport(pose.feet().getX()+.5,pose.feet().getY(),
                    pose.feet().getZ()+.5,pose.yaw(),pose.pitch());
        });
    }

    public static boolean position() {
        var mc=Minecraft.getInstance();
        if (view==null) {
            original=new View(mc.player.blockPosition(),mc.player.getYRot(),mc.player.getXRot(),1,1);
            view=clearing(mc.level,original.feet());
            retries=0;
            face(view);
            return false;
        }
        if (++retries>160 && !mc.player.blockPosition().closerThan(view.feet(),2))
            throw new AssertionError("WarQA player did not reach clearing "+view.feet());
        // Moving the local camera can invalidate several meshes even in loaded chunks.
        return retries>=85 && mc.player.blockPosition().closerThan(view.feet(),2);
    }

    public static void restore() {
        if (original!=null) face(original);
        original=view=null;
    }
    /** Isolated client capture fixture. Uses the identical presentation and no gameplay/network calls. */
    public static void preview(String id) {
        var player=Minecraft.getInstance().player;
        if (player==null) return;
        WarHud.clear();
        boolean remote=id.endsWith("remote"), far=id.endsWith("outside") || id.endsWith("brief");
        String mode=switch(id) {
            case "hud-combat","hud-joining","hud-link","hud-alone" -> id.substring(4);
            default -> "";
        };
        boolean pause=mode.equals("link") || id.endsWith("paused") || id.endsWith("rally");
        boolean defence=id.endsWith("disputed") || id.endsWith("brief") || id.equals("hud-scout");
        var dim=remote?Level.NETHER.location():player.level().dimension().location();
        var pos=remote?new net.minecraft.core.BlockPos(4375,68,-1125):player.blockPosition().offset(far?170:0,0,far?96:0);
        if(id.equals("hud-link") || id.equals("hud-alone"))pos=pos.offset(42,0,-36);
        var plot=CityPlot.at(dim,pos);
        if (id.endsWith("siege") && view!=null) {
            int edge=view.xSign()>0?plot.maxX():plot.minX();
            pos=new BlockPos(edge,pos.getY(),pos.getZ()+view.zSign()*3);
            plot=plot.offset(view.xSign(),0);
        }
        if(id.equals("hud-lock") || id.equals("hud-go") || id.equals("hud-height")){
            boolean locked=id.equals("hud-lock"),blocked=id.equals("hud-height");
            WarHud.accept(new WarSignal(UUID.randomUUID(),Phase.ATTACK,true,"Медная республика","Северный союз",
                    plot,blocked?pos.above(11):pos,"Медногорск",1,locked?1:0,167,locked?12:0,
                    locked?"combat":blocked?"blocked":"last",-1,0,"",com.example.examplemod.city.WarIntel.NONE,
                    new com.example.examplemod.city.WarStatus(blocked?"blocked":"last",0,!blocked,0,locked?12:0,true,
                            blocked?5:0,locked?148:0,false,false)));
            return;
        }
        WarHud.accept(new WarSignal(UUID.randomUUID(),pause?Phase.PAUSED:Phase.ATTACK,!defence,
                "Медная республика","Северный союз",plot,pos,"Медногорск",
                far && defence?0:1,defence?3:0,defence?172:167,id.endsWith("rally")?114:mode.equals("joining")?7:mode.equals("combat")?16:mode.equals("link")?18:0,
                !mode.isEmpty()?mode:id.endsWith("afk")?"idle":pause?id.endsWith("rally")?"rally":"waiting":remote?"remote":far?defence?"rescue":"elsewhere":defence?"defend":"last",
                id.endsWith("brief")?3:-1,1,"",id.equals("hud-scout")?
                new com.example.examplemod.city.WarIntel(2,2,6,1,6,2,7,3):com.example.examplemod.city.WarIntel.NONE));
    }
}
