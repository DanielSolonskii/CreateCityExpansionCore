package com.example.examplemod.personnel;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.properties.EnumProperty;

final class TradeBlockFront {
    // Include the UV region: machine panels often share a single texture atlas across all six faces.
    private record Patch(Direction face, ResourceLocation sprite, int u, int v) {}

    static Direction find(ItemStack stack, BakedModel itemModel) {
        if (!(stack.getItem() instanceof BlockItem item)) return null;
        var state = item.getBlock().defaultBlockState();
        var properties = stack.get(DataComponents.BLOCK_STATE);
        if (properties != null) state = properties.apply(state);
        var property = state.getBlock().getStateDefinition().getProperty("facing");
        if (!(property instanceof EnumProperty<?> facing) || !facing.getValueClass().equals(Direction.class))
            return null;
        @SuppressWarnings("unchecked")
        var directions = (EnumProperty<Direction>) facing;
        Direction best = directions.getPossibleValues().contains(Direction.NORTH) ? Direction.NORTH : state.getValue(directions);
        var itemFaces = patches(itemModel, null);
        if (itemFaces.isEmpty()) return itemModel.isGui3d() ? best : null;
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        int bestScore = 0;
        for (var direction : directions.getPossibleValues()) {
            var oriented = state.setValue(directions, direction);
            var blockModel = dispatcher.getBlockModel(oriented);
            if (blockModel == itemModel) return direction;
            var faces = patches(blockModel, oriented);
            faces.retainAll(itemFaces);
            int score = faces.size();
            if (score > bestScore || score == bestScore && direction == Direction.NORTH) {
                best = direction;
                bestScore = score;
            }
        }
        return bestScore > 0 || itemModel.isGui3d() ? best : null;
    }

    private static Set<Patch> patches(BakedModel model, net.minecraft.world.level.block.state.BlockState state) {
        var patches = new HashSet<Patch>();
        var random = RandomSource.create(42);
        for (var side : Direction.values()) {
            random.setSeed(42);
            for (var quad : model.getQuads(state, side, random)) patches.add(patch(quad));
        }
        random.setSeed(42);
        for (var quad : model.getQuads(state, null, random)) patches.add(patch(quad));
        return patches;
    }

    private static Patch patch(BakedQuad quad) {
        var vertices = quad.getVertices();
        int stride = vertices.length / 4;
        float u = 0, v = 0;
        for (int i = 0; i < 4; i++) {
            u += Float.intBitsToFloat(vertices[i * stride + 4]);
            v += Float.intBitsToFloat(vertices[i * stride + 5]);
        }
        return new Patch(quad.getDirection(), quad.getSprite().contents().name(),
                Math.round(u * 16384), Math.round(v * 16384));
    }
}
