package com.example.examplemod.city;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * One accessible fighting floor per objective. A shared path matters even if two players
 * have identical Y: a closed iron door, roof or wall may still separate them. The search
 * never opens doors, loads chunks, changes permissions or requires any client input.
 */
final class WarZone {
    static final int HEIGHT=6, GATE_RADIUS=8;
    private static final Direction[] STEPS={Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST};
    private final Map<Route,Check> cache=new HashMap<>();
    private record Route(CityPlot plot,BlockPos from,BlockPos to) {}
    private record Check(long expires,boolean pass) {}
    private record Step(BlockPos pos,int distance,int priority) {}

    interface Terrain {
        boolean clear(BlockPos pos);
        boolean floor(BlockPos pos);
        boolean outside(BlockPos pos);
    }

    /** Check actual collision faces. Water surface is walkable for the purpose of swimming. */
    private record Ground(ServerLevel level) implements Terrain {
        private boolean available(BlockPos pos) {
            return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                    && level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)!=null;
        }
        public boolean clear(BlockPos pos) {
            if (!available(pos)) return false;
            var state=level.getBlockState(pos);
            return state.getFluidState().isEmpty() && !state.is(Blocks.POWDER_SNOW)
                    && !state.is(Blocks.FIRE) && !state.is(Blocks.SOUL_FIRE)
                    && state.getCollisionShape(level,pos).isEmpty();
        }
        public boolean floor(BlockPos pos) {
            if (!available(pos)) return false;
            var state=level.getBlockState(pos);
            if (state.getFluidState().is(FluidTags.WATER)) return true;
            if (state.is(Blocks.MAGMA_BLOCK) || state.isAir()) return false;
            if (state.isFaceSturdy(level,pos,Direction.UP)) return true;
            // Paved paths, lower slabs and stairs are common on industrial city approaches.
            var shape=state.getCollisionShape(level,pos);
            return !shape.isEmpty() && shape.max(Direction.Axis.Y)<=1.0
                    && shape.min(Direction.Axis.X)<=.15 && shape.max(Direction.Axis.X)>=.85
                    && shape.min(Direction.Axis.Z)<=.15 && shape.max(Direction.Axis.Z)>=.85;
        }
        public boolean outside(BlockPos pos) {
            if (level.dimensionType().hasCeiling())
                return pos.getY()<level.getMinBuildHeight()+level.dimensionType().logicalHeight()-1
                        && clear(pos.above(2)) && clear(pos.above(3));
            return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,pos.getX(),pos.getZ())<=pos.getY();
        }
    }

    /** A jump, an exposed half slab and the waterline still refer to the same floor. */
    static BlockPos feet(WarBook.Position p) {
        if (p.world()==null) return p.feet();
        var ground=new Ground(p.world());
        for (int dy:new int[]{0,1,-1,-2}) {
            var q=p.feet().above(dy);
            if (ground.floor(q.below()) && ground.clear(q) && ground.clear(q.above())) return q;
        }
        return null;
    }

    static boolean inside(CityPlot plot,BlockPos anchor,BlockPos feet) {
        if (anchor==null || feet==null || Math.abs((long)feet.getY()-anchor.getY())>HEIGHT) return false;
        if (plot.contains(anchor.getX(),anchor.getZ())) return plot.contains(feet.getX(),feet.getZ());
        // Wall siege. A 17×17 bridgehead immediately outside a physically closed plot.
        return Math.abs(feet.getX()-anchor.getX())<=GATE_RADIUS && Math.abs(feet.getZ()-anchor.getZ())<=GATE_RADIUS;
    }

    /** Crouching directly against a wall starts an exterior siege. Never trigger while passing by. */
    static CityPlot wall(WarBook.Position p,Direction side) {
        if (p.world()==null) return null;
        var q=p.feet().relative(side);
        if (p.plot().contains(q.getX(),q.getZ())) return null;
        var ground=new Ground(p.world());
        if (!ground.available(q) || !ground.available(q.above()) || ground.clear(q.above())
                && (ground.clear(q) || ground.floor(q) && ground.clear(q.above(2)))) return null;
        return CityPlot.at(p.plot().dimension(),q);
    }

    boolean reachable(WarBook.Position p,CityPlot plot,BlockPos anchor,BlockPos feet,long now) {
        if (!plot.dimension().equals(p.plot().dimension()) || !inside(plot,anchor,feet)) return false;
        if (p.world()==null) return true; // Non-world simulations supply an already validated position.
        var ground=new Ground(p.world());
        return cached(ground,plot,anchor,null,now) && (anchor.equals(feet) || cached(ground,plot,feet,anchor,now));
    }

    private boolean cached(Terrain ground,CityPlot plot,BlockPos from,BlockPos to,long now) {
        var key=new Route(plot,from,to);
        Check prior=cache.get(key);
        if (prior!=null && prior.expires()>now) return prior.pass();
        if (cache.size()>256) cache.clear();
        boolean ok=route(ground,plot,from,to);
        cache.put(key,new Check(now+1000,ok));
        return ok;
    }

    private static int distance(CityPlot plot,BlockPos p,BlockPos to) {
        if (to!=null) return Math.abs(p.getX()-to.getX())+Math.abs(p.getZ()-to.getZ());
        return Math.max(0,3+Math.min(Math.min(p.getX()-plot.minX(),plot.maxX()-p.getX()),
                Math.min(p.getZ()-plot.minZ(),plot.maxZ()-p.getZ())));
    }

    /** Bounded path to an exposed approach or to the same rally point, with one-block steps only.
     * Do not assume a traversable floor across cliffs or a roof that can only be reached by flight. */
    static boolean route(Terrain ground,CityPlot plot,BlockPos from,BlockPos to) {
        if (!ground.floor(from.below()) || !ground.clear(from) || !ground.clear(from.above())) return false;
        var pending=new PriorityQueue<>(Comparator.comparingInt(Step::priority)
                .thenComparing(Comparator.comparingInt(Step::distance).reversed()));
        var seen=new HashSet<BlockPos>();
        pending.add(new Step(from,0,0));
        seen.add(from);
        int height=to==null?from.getY():to.getY();
        // The approach can climb a hillside. Only combatants on the marked floor receive credit.
        int relief=to==null?HEIGHT*3:HEIGHT;
        for (int visited=0;!pending.isEmpty() && visited<320;visited++) {
            var step=pending.remove();
            var pos=step.pos();
            if (to==null ? distance(plot,pos,null)==0 && ground.outside(pos) : pos.equals(to)) return true;
            for (var dir:STEPS) {
                var q=pos.relative(dir);
                if (seen.contains(q)) continue;
                if (ground.floor(q)) {
                    if (!ground.clear(pos.above(2))) continue;
                    q=q.above();
                } else if (!ground.floor(q.below())) {
                    if (!ground.clear(q.above())) continue;
                    q=q.below();
                }
                if (Math.abs(q.getY()-height)>relief || !seen.add(q)) continue;
                if (!ground.floor(q.below()) || !ground.clear(q) || !ground.clear(q.above())) continue;
                int next=step.distance()+1;
                pending.add(new Step(q,next,next+distance(plot,q,to)));
            }
        }
        return false;
    }
}
