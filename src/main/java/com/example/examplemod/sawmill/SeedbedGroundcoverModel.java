package com.example.examplemod.sawmill;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/** Each bed owns its half of an edge patch and its quarter of a four-bed rosette. */
@EventBusSubscriber(modid = Sawmill.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class SeedbedGroundcoverModel extends BakedModelWrapper<BakedModel> {
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private static final ModelProperty<Integer> PATCHES = new ModelProperty<>();
    private static final ModelProperty<Integer> LID = new ModelProperty<>();
    private static final ModelResourceLocation ROOF = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(Sawmill.ID, "block/biotech/roof"));
    private final List<List<BakedQuad>> pieces;
    private final BakedQuad[][] lids;
    private final BakedQuad[] trayBottoms;
    private static final ModelResourceLocation TRAY = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(Sawmill.ID, "block/biotech/tray_sheet"));

    private SeedbedGroundcoverModel(BakedModel original, List<List<BakedQuad>> pieces, BakedQuad[] trayBottoms, BakedQuad[][] lids) {
        super(original);
        this.pieces = pieces;
        this.trayBottoms = trayBottoms;
        this.lids = lids;
    }

    private static ModelResourceLocation piece(int i) {
        String side = SIDES[i % 4].getName();
        if (i >= 4) side += "_" + SIDES[(i + 1) % 4].getName();
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(Sawmill.ID,
                "block/biotech/groundcover/" + side));
    }

    @SubscribeEvent public static void register(ModelEvent.RegisterAdditional event) {
        event.register(TRAY);
        event.register(ROOF);
        for (int i = 0; i < 8; i++) event.register(piece(i));
    }

    @SubscribeEvent public static void bake(ModelEvent.ModifyBakingResult event) {
        var pieces = new ArrayList<List<BakedQuad>>(8);
        for (int i = 0; i < 8; i++) {
            pieces.add(List.copyOf(event.getModels().get(piece(i)).getQuads(null, null, RandomSource.create(0),
                    ModelData.EMPTY, null)));
        }
        var casing = ResourceLocation.fromNamespaceAndPath(Sawmill.ID, "sawmill_trestle");
        var bottom = event.getModels().get(TRAY).getQuads(null, Direction.DOWN, RandomSource.create(0), ModelData.EMPTY, null);
        var trayBottoms = bottom.size() == 1 ? bakeVariants(bottom.getFirst()) : new BakedQuad[256];
        var roof = event.getModels().get(ROOF).getQuads(null, null, RandomSource.create(0), ModelData.EMPTY, null);
        var lids = new BakedQuad[2][256];
        for (var face : roof) {
            if (face.getDirection().getAxis() == Direction.Axis.Y)
                lids[face.getDirection() == Direction.UP ? 1 : 0] = bakeVariants(face);
        }
        event.getModels().replaceAll((id, model) -> id.id().equals(casing)
                && (id.variant().contains("down=false") || id.variant().contains("up=false"))
                ? new SeedbedGroundcoverModel(model, pieces, trayBottoms, lids) : model);
    }

    // Both sheets use the same atlas layout and world-space orientation.
    private static BakedQuad[] bakeVariants(BakedQuad sheet) {
        var variants = new BakedQuad[256];
        var sprite = sheet.getSprite();
        int tile = 0;
        for (int mask = 0; mask < variants.length; mask++) {
            int sides = mask & 15;
            int corners = sides & ((sides >> 1) | (sides << 3));
            if (((mask >> 4) & ~corners) != 0) continue;
            int[] vertices = sheet.getVertices().clone();
            int stride = vertices.length / 4;
            for (int v = 0; v < vertices.length; v += stride) {
                float x = Float.intBitsToFloat(vertices[v]);
                float z = Float.intBitsToFloat(vertices[v + 2]);
                // Four pixels of guard on either side of each 64-pixel tile keep the rim clean at distance.
                vertices[v + 4] = Float.floatToRawIntBits(sprite.getU(((tile % 8) + .0625f + .875f * x) / 8f));
                vertices[v + 5] = Float.floatToRawIntBits(sprite.getV(((tile / 8) + .0625f + .875f * (1 - z)) / 8f));
            }
            variants[mask] = new BakedQuad(vertices, sheet.getTintIndex(), sheet.getDirection(), sprite, sheet.isShade(), sheet.hasAmbientOcclusion());
            tile++;
        }
        return variants;
    }

    private static boolean endsAt(BlockAndTintGetter level, BlockPos pos, BlockState casing, Direction end) {
        var state = level.getBlockState(pos);
        return state.is(casing.getBlock()) && !state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(end));
    }

    private static int connections(BlockAndTintGetter level, BlockPos pos, BlockState state, Direction end) {
        int mask = 0;
        for (int i = 0; i < 4; i++) {
            if (endsAt(level, pos.relative(SIDES[i]), state, end)) mask |= 1 << i;
        }
        for (int i = 0; i < 4; i++) {
            int next = (i + 1) % 4;
            int sides = (1 << i) | (1 << next);
            if ((mask & sides) == sides && endsAt(level, pos.relative(SIDES[i]).relative(SIDES[next]), state, end))
                mask |= 1 << (4 + i);
        }
        return mask;
    }

    @Override public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
        var builder = super.getModelData(level, pos, state, data).derive();
        if (!state.getValue(PipeBlock.DOWN))
            builder.with(PATCHES, connections(level, pos, state, Direction.DOWN));
        if (!state.getValue(PipeBlock.UP))
            builder.with(LID, connections(level, pos, state, Direction.UP));
        return builder.build();
    }

    @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType layer) {
        var original = super.getQuads(state, side, random, data, layer);
        Integer mask = data.get(PATCHES);
        if (layer != null && layer != RenderType.cutout()) return original;
        if (side == Direction.DOWN && mask != null && mask != 0 && trayBottoms[mask] != null) {
            var sheet = trayBottoms[mask];
            if (original.size() == 1 && original.getFirst().getSprite() == sheet.getSprite()) return List.of(sheet);
            return original.stream().map(q -> q.getSprite() == sheet.getSprite() ? sheet : q).toList();
        }
        if (side != null) return original;
        Integer lidMask = data.get(LID);
        if ((lidMask == null || lidMask == 0) && (mask == null || mask == 0)) return original;
        var result = new ArrayList<>(original);
        if (lidMask != null && lidMask != 0) {
            result.replaceAll(q -> {
                if (q.getDirection().getAxis() != Direction.Axis.Y) return q;
                var lid = lids[q.getDirection() == Direction.UP ? 1 : 0][lidMask];
                return lid != null && q.getSprite() == lid.getSprite() ? lid : q;
            });
        }
        if (mask == null) return result;
        for (int i = 0; i < pieces.size(); i++) if ((mask & (1 << i)) != 0) result.addAll(pieces.get(i));
        return result;
    }
}
