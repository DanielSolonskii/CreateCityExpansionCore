package com.example.examplemod.city;

import com.example.examplemod.network.WarSignal;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;

final class WarZoneCheck {
    private static int checks;
    private static void test(boolean ok,String name) {
        if (!ok) throw new AssertionError(name);
        checks++;
    }

    /** Test exactly the server search and step/headroom rules against deterministic collision data. */
    private static final class Ground implements WarZone.Terrain {
        boolean sealed, cliff, ceiling, stairs;
        private int y(int x) { return 73+(cliff && x>=17?3:stairs?Math.clamp(x-16,0,4):0); }
        @Override public boolean floor(BlockPos p) {
            var x=p.getX(); var z=p.getZ();
            return p.getY()<=y(x) || sealed && Math.max(Math.abs(x-10),Math.abs(z-10))==2 && p.getY()<78;
        }
        @Override public boolean clear(BlockPos p) { return !floor(p); }
        @Override public boolean outside(BlockPos p) { return !ceiling; }
    }

    static void run() {
        var world=Level.OVERWORLD.location();
        var plot=new CityPlot(world,0,0);
        var origin=new BlockPos(25,74,25);
        var other=new BlockPos(10,74,10);
        var g=new Ground();
        test(WarZone.inside(plot,origin,other),"same fighting floor");
        test(!WarZone.inside(plot,origin,origin.below(100)),"underground excluded");
        test(!WarZone.inside(plot,origin,origin.above(7)),"tower excluded");
        test(!WarZone.inside(plot,origin,new BlockPos(50,74,25)),"different cell");
        test(WarZone.route(g,plot,origin,null),"approach to open border");
        test(WarZone.route(g,plot,other,origin),"reachable reinforcement");
        g.sealed=true;
        test(!WarZone.route(g,plot,other,origin),"no defence from locked room at same height");
        test(!WarZone.route(g,plot,other,null),"attack from a sealed private room blocked");
        g.sealed=false;
        g.ceiling=true;
        test(!WarZone.route(g,plot,other,null),"cave has no unroofed approach");
        g.ceiling=false;
        g.cliff=true;
        test(!WarZone.route(g,plot,other,origin.above(3)),"jumping up cliff not assumed");
        g.cliff=false;
        g.stairs=true;
        test(WarZone.route(g,plot,other,origin.above(4)),"walkable hillside");
        var gate=new BlockPos(-1,74,22);
        test(WarZone.inside(plot,gate,new BlockPos(-5,73,28)),"wall staging area");
        test(!WarZone.inside(plot,gate,new BlockPos(-5,73,31)),"cannot hide behind the next block of a wall");
        var packet=new WarSignal(UUID.randomUUID(),WarView.Phase.PAUSED,false,"Медь","Лёд",
                plot,gate,"Медногорск",2,3,179,117,"rally",3,1,"RALLY");
        var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            for (var message:java.util.List.of(packet,WarSignal.end("VICTORY"))) {
                WarSignal.CODEC.encode(buffer,message);
                test(message.equals(WarSignal.CODEC.decode(buffer)) && !buffer.isReadable(),"war HUD round trip");
            }
        } finally { buffer.release(); }
        System.out.println("PASS: "+checks+" war zone geometry, accessibility and HUD signal assertions");
    }

    /** Build temporary approaches above the local test structure, without touching existing blocks. */
    static void server(GameTestHelper h) {
        var world=h.getLevel();
        var dim=world.dimension().location();
        var plot=CityPlot.at(dim,h.absolutePos(BlockPos.ZERO));
        var start=new BlockPos(plot.minX(),world.getMaxBuildHeight()-18,plot.centerZ());
        var temporary=new java.util.ArrayList<BlockPos>();
        java.util.function.BiConsumer<BlockPos,net.minecraft.world.level.block.Block> place=(pos,block)->{
            h.assertTrue(world.isEmptyBlock(pos),"temporary battlefield must start empty");
            h.assertTrue(world.setBlock(pos,block.defaultBlockState(),18),"could not place battlefield fixture");
            temporary.add(pos);
        };
        var actor=UUID.randomUUID();
        java.util.function.Function<BlockPos,WarBook.Position> unit=feet->
                new WarBook.Position(actor,CityPlot.at(dim,feet),feet,world,true,false,true);
        var anchor=start.east(3);
        var room=start.east(9);
        var zone=new WarZone();
        try {
            for (int x=-6;x<=12;x++) for (int z=-6;z<=6;z++) {
                var pos=start.offset(x,-1,z);
                place.accept(pos,z==-5 && x==5?Blocks.WATER:Blocks.STONE);
            }
            h.assertTrue(zone.reachable(unit.apply(room),plot,anchor,room,10),"walkable surface should count");
            h.assertTrue(WarZone.feet(unit.apply(start.offset(5,-1,-5))).equals(start.offset(5,0,-5)),
                    "swimming uses the waterline");
            for (int i=1;i<=5;i++) place.accept(start.offset(i,i-1,4),Blocks.STONE);
            var hill=start.offset(5,5,4);
            h.assertTrue(zone.reachable(unit.apply(hill),plot,anchor,hill,10),"walkable hillside should count");
            for (int dx=-2;dx<=2;dx++) for (int dz=-2;dz<=2;dz++) if (Math.max(Math.abs(dx),Math.abs(dz))==2)
                for (int y=0;y<3;y++) place.accept(room.offset(dx,y,dz),Blocks.STONE);
            h.assertTrue(!zone.reachable(unit.apply(room),plot,anchor,room,1500),
                    "newly sealed room should invalidate cached access");
            for (int dy=0;dy<3;dy++) place.accept(start.above(dy),Blocks.STONE);
            var gate=start.west();
            var soldier=unit.apply(gate);
            h.assertTrue(plot.equals(WarZone.wall(soldier,Direction.EAST))
                            && zone.reachable(soldier,plot,gate,gate,2000),
                    "an accessible exterior wall siege should be possible without opening the room");
        } finally {
            for (var pos:temporary.reversed()) world.setBlock(pos,Blocks.AIR.defaultBlockState(),18);
        }
    }
}
