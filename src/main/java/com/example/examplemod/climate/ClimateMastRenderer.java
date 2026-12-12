package com.example.examplemod.climate;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.multiblock.BlueprintCatalog.Plan;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightningRodBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

@EventBusSubscriber(modid=CreateCityExpansionCore.MODID, value=Dist.CLIENT, bus=EventBusSubscriber.Bus.MOD)
public final class ClimateMastRenderer implements BlockEntityRenderer<ClimateMachine> {
    private record Face(Vec3 start, Vec3 across) {}
    private record Arc(Vec3 start, Vec3 end) {}
    private record Layout(Plan plan, List<Face> faces, List<Arc> arcs) {}
    private static final Layout[] tiers = new Layout[3];

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ClimateStation.MACHINE.get(), context -> new ClimateMastRenderer());
    }

    private static Layout layout(Plan plan) {
        var lights = new HashSet<BlockPos>();
        for (var part : plan.parts()) {
            if (part.block() == Blocks.SEA_LANTERN) lights.add(part.position().subtract(plan.anchor()));
        }
        var faces = new ArrayList<Face>();
        for (var p : lights) {
            // Only contiguous bands have adjoining lamps. Ignore the isolated tower and foundation lights.
            if (Direction.Plane.HORIZONTAL.stream().noneMatch(d -> lights.contains(p.relative(d)))) continue;
            for (var d : Direction.Plane.HORIZONTAL) {
                if (lights.contains(p.relative(d))) continue;
                Vec3 normal = Vec3.atLowerCornerOf(d.getNormal());
                Vec3 across = Vec3.atLowerCornerOf(d.getCounterClockWise().getNormal());
                Vec3 center = Vec3.atBottomCenterOf(p).add(normal.scale(.504));
                faces.add(new Face(center.subtract(across.scale(.5)), across));
            }
        }
        var arcs = new ArrayList<Arc>();
        double lowestBand = faces.stream().mapToDouble(f -> f.start.y).min().orElse(0);
        for (var part : plan.parts()) {
            var p = part.position().subtract(plan.anchor());
            if (p.getY() >= lowestBand || part.block() != Blocks.LIGHTNING_ROD
                    || part.state().getValue(LightningRodBlock.FACING) != Direction.UP) continue;
            Vec3 tip = Vec3.atBottomCenterOf(p).add(0, .98, 0);
            Vec3 nearest = null;
            for (var face : faces) {
                Vec3 emitter = face.start.add(face.across.scale(.5)).add(0,.35,0);
                if (nearest == null || tip.distanceToSqr(emitter) < tip.distanceToSqr(nearest)) nearest = emitter;
            }
            if (nearest != null) arcs.add(new Arc(nearest, tip));
        }
        return new Layout(plan, faces, arcs);
    }

    private static Layout stationLayout(ClimateMachine machine) {
        var tier = Structure.CLIMATE.tierFromLevel(machine.telemetry().tier());
        var plan = ClimateStation.plan(tier);
        var layout = tiers[tier.ordinal()];
        if (layout == null || layout.plan != plan) tiers[tier.ordinal()] = layout = layout(plan);

        return layout;
    }

    private record Burst(int phase, int first, int channels, long seed) {}

    private static long effectTick(ClimateMachine machine) {
        return machine.getLevel().getGameTime() + Math.floorMod(machine.getBlockPos().asLong(), 937);
    }

    private static Burst burst(ClimateMachine machine, Layout layout, long tick) {
        int interval = 64 - 6 * machine.intensity();
        var random = RandomSource.create(tick / interval * 341873128712L + machine.getBlockPos().asLong());
        int phase = (int)(tick % interval) - random.nextInt(interval / 5);
        return new Burst(phase, random.nextInt(layout.arcs.size()),
                Math.min(layout.plan.tier().level(), layout.arcs.size()), random.nextLong());
    }

    static BlockPos dischargeStartingAt(ClimateMachine machine) {
        var layout = stationLayout(machine);
        if (layout.arcs.isEmpty()) return null;
        var burst = burst(machine, layout, effectTick(machine));
        int phase = burst.phase;
        if (phase < 0 || phase % 2 != 0 || phase / 2 >= burst.channels) return null;
        var arc = layout.arcs.get((burst.first + phase / 2) % layout.arcs.size());
        return layout.plan.worldPosition(BlockPos.containing(arc.end).offset(layout.plan.anchor()),
                machine.getBlockPos(), machine.facing());
    }

    @Override public AABB getRenderBoundingBox(ClimateMachine machine) {
        return new AABB(machine.getBlockPos()).inflate(11,0,11).expandTowards(0,21,0);
    }

    @Override public void render(ClimateMachine machine, float partial, PoseStack pose, MultiBufferSource buffers,
                                 int light, int overlay) {
        var state = machine.telemetry();
        if (!state.assembled() || !"RUNNING".equals(state.state()) || machine.getLevel() == null) return;
        ClimateInstruments.render(machine, partial, pose, buffers, light);
        var layout = stationLayout(machine);
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180 - machine.facing().toYRot()), .5f, 0, .5f);
        var matrix = pose.last().pose();
        var out = buffers.getBuffer(RenderType.lightning());
        long tick = effectTick(machine);
        int intensity = machine.intensity();
        int pulsePeriod = 72 - 7 * intensity;
        double pulse = .5 - .5 * Math.cos((tick % pulsePeriod + partial) * 2 * Math.PI / pulsePeriod);
        int alpha = (int)(22 + 166 * pulse);
        for (var f : layout.faces) {
            Vec3 left = f.start, right = left.add(f.across);
            vertex(out,matrix,left,70,220,255,alpha);
            vertex(out,matrix,right,70,220,255,alpha);
            vertex(out,matrix,right.add(0,1,0),70,220,255,alpha);
            vertex(out,matrix,left.add(0,1,0),70,220,255,alpha);
        }
        if (!layout.arcs.isEmpty()) {
            var burst = burst(machine, layout, tick);
            var random = RandomSource.create(burst.seed);
            for (int i = 0; i < burst.channels; i++) {
                double age = burst.phase + partial - i * 2;
                if (age < 0 || age >= 6) continue;
                Arc arc = layout.arcs.get((burst.first + i) % layout.arcs.size());
                float fade = (float)Math.min(1, (6 - age) / 2);
                random.setSeed(burst.seed + 31L * i + (int)age / 2);
                drawArc(out, matrix, arc, random, fade);
                if (layout.plan.tier().level() == 3) {
                    random.setSeed(burst.seed + i);
                    drawSparks(out, matrix, arc.end, random, age, fade);
                }
            }
        }
        pose.popPose();
    }

    private static void drawSparks(VertexConsumer out, Matrix4f matrix, Vec3 tip, RandomSource random,
                                   double age, float fade) {
        for (int i = 0; i < 5; i++) {
            double angle = (i + random.nextDouble()) * 2 * Math.PI / 5;
            Vec3 velocity = new Vec3(.20 * Math.cos(angle), .12 + .12 * random.nextDouble(), .20 * Math.sin(angle));
            Vec3 end = tip.add(velocity.scale(age + 1)).add(0, -.024 * age * age, 0);
            Vec3 side = new Vec3(-Math.sin(angle), 0, Math.cos(angle)).scale(.035);
            ribbon(out, matrix, end.subtract(velocity), end, side, 180, 235, 255, (int)(235 * fade));
        }
    }

    private static void drawArc(VertexConsumer out, Matrix4f matrix, Arc arc, RandomSource random, float fade) {
        Vec3 from = arc.start;
        for (int i=1; i<=9; i++) {
            Vec3 to = arc.start.lerp(arc.end, i/9d);
            if (i<9) to = to.add((random.nextDouble()-.5)*.8, (random.nextDouble()-.5)*.5, (random.nextDouble()-.5)*.8);
            Vec3 side = to.subtract(from).cross(new Vec3(0,1,0)).normalize();
            Vec3 other = to.subtract(from).cross(side).normalize();
            for (Vec3 axis : List.of(side,other)) {
                ribbon(out,matrix,from,to,axis.scale(.10),55,155,255,(int)(90*fade));
                ribbon(out,matrix,from,to,axis.scale(.034),205,250,255,(int)(245*fade));
            }
            from = to;
        }
    }

    private static void ribbon(VertexConsumer out, Matrix4f matrix, Vec3 from, Vec3 to, Vec3 width,
                               int r,int g,int b,int a) {
        vertex(out,matrix,from.subtract(width),r,g,b,a);
        vertex(out,matrix,to.subtract(width),r,g,b,a);
        vertex(out,matrix,to.add(width),r,g,b,a);
        vertex(out,matrix,from.add(width),r,g,b,a);
        vertex(out,matrix,from.add(width),r,g,b,a);
        vertex(out,matrix,to.add(width),r,g,b,a);
        vertex(out,matrix,to.subtract(width),r,g,b,a);
        vertex(out,matrix,from.subtract(width),r,g,b,a);
    }

    private static void vertex(VertexConsumer out, Matrix4f matrix, Vec3 p, int r,int g,int b,int a) {
        out.addVertex(matrix,(float)p.x,(float)p.y,(float)p.z).setColor(r,g,b,a);
    }
}
