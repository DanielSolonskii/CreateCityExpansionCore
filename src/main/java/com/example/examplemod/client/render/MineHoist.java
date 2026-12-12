package com.example.examplemod.client.render;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.mine.MineControllerBlockEntity;
import com.example.examplemod.multiblock.MineMultiblock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import java.util.Map;

/** The two casings and their chains share a single stroke. No server blocks are moved. */
final class MineHoist {
    private static final ResourceLocation SHOE = ResourceLocation.parse("create:andesite_casing");
    private static final ResourceLocation DRUM = ResourceLocation.parse("create:brass_casing");
    private static final ResourceLocation CHAIN = ResourceLocation.withDefaultNamespace("chain");
    private final BlockPos[] shoes = new BlockPos[2];
    private final BlockState[] parts = new BlockState[6];
    private double phase, previous, speed;
    private static final int PERIOD = 80;

    static boolean movingModel(ResourceLocation id) {
        return SHOE.equals(id) || CHAIN.equals(id);
    }

    boolean update(ClientLevel level, MineControllerBlockEntity controller, boolean running,
                   Map<BlockPos,BlockState> hidden) {
        var facing = controller.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        var origin = MineMultiblock.getOrigin(controller.getBlockPos(), facing);
        // Edited blueprints can omit or replace the hoist. Only animate a complete pair.
        for (int i=0; i<2; i++) {
            var pos = MineMultiblock.getWorldPosition(origin, facing, 3+i, 7, 3);
            if (!level.hasChunkAt(pos) || !level.getBlockState(pos.below()).is(CreateCityExpansionCore.MINE_FRAME.get())
                    || !DRUM.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos.above(3)).getBlock()))) return false;
            shoes[i] = pos;
            for (int j=0; j<3; j++) {
                var state = level.getBlockState(pos.above(j));
                if (j==0 ? !SHOE.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()))
                        : !state.is(Blocks.CHAIN) || state.getValue(BlockStateProperties.AXIS)!=Direction.Axis.Y) return false;
                parts[i*3+j] = state;
            }
        }
        for (int i=0; i<6; i++) hidden.put(shoes[i/3].above(i%3),parts[i]);
        speed = Math.clamp(speed + (running ? .125 : -.125), 0, 1);
        previous = phase % PERIOD;
        phase = previous + speed;
        return true;
    }

    double lift(float partial) {
        double t = (previous + (phase-previous)*partial) * (2*Math.PI/PERIOD);
        return .72 * (1-Math.cos(t));
    }

    void render(Minecraft mc, ClientLevel level, RenderLevelStageEvent event, float partial, MultiBufferSource buffers) {
        var pose = event.getPoseStack();
        var camera = event.getCamera().getPosition();
        var dispatcher = mc.getBlockRenderer();
        double lift = lift(partial);
        for (int i=0; i<2; i++) {
            var pos = shoes[i];
            if (!level.hasChunkAt(pos) || !event.getFrustum().isVisible(new AABB(pos).expandTowards(0,3,0))) continue;
            pose.pushPose();
            pose.translate(pos.getX()-camera.x,pos.getY()-camera.y,pos.getZ()-camera.z);
            int light = LevelRenderer.getLightColor(level,pos.above());
            // The stationary casing used to occlude the painted upper face of the frame.
            if (lift>0) {
                var base = pos.below();
                var state = level.getBlockState(base);
                var model = dispatcher.getBlockModel(state);
                var data = model.getModelData(level,base,state,ModelData.EMPTY);
                var vertices = buffers.getBuffer(RenderType.solid());
                pose.pushPose();
                pose.translate(0,-1,0);
                for (var quad : model.getQuads(state,Direction.UP,RandomSource.create(42),data,RenderType.solid())) {
                    int color = quad.isTinted() ? mc.getBlockColors().getColor(state,level,base,quad.getTintIndex()) : -1;
                    vertices.putBulkData(pose.last(),quad,((color>>16)&255)/255f,((color>>8)&255)/255f,
                            (color&255)/255f,1,light,OverlayTexture.NO_OVERLAY);
                }
                pose.popPose();
            }
            pose.translate(0,lift,0);
            for (int j=0; j<3; j++) {
                // A whole link section disappears inside the solid drum, never above it.
                if (j+lift>=3) break;
                var state = parts[i*3+j];
                var type = j==0 ? RenderType.solid() : RenderType.cutout();
                dispatcher.getModelRenderer().renderModel(pose.last(),buffers.getBuffer(type),state,
                        dispatcher.getBlockModel(state),1,1,1,light,OverlayTexture.NO_OVERLAY,ModelData.EMPTY,type);
                pose.translate(0,1,0);
            }
            pose.popPose();
        }
    }
}
