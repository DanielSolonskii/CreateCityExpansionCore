package com.example.examplemod.client;

import com.simibubi.create.foundation.model.BakedQuadHelper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class YuushyaQuad {
    private YuushyaQuad() {}

    // Interpolate within the baked face's actual UV rectangle. Rounding a half-sprite
    // span to a whole sprite samples the neighbouring connected-texture variant.
    public static int[] crop(int[] src, AABB box, Vec3 move) {
        var out = src.clone();
        var origin = BakedQuadHelper.getXYZ(src, 0);
        var a = BakedQuadHelper.getXYZ(src, 1).subtract(origin);
        var b = BakedQuadHelper.getXYZ(src, 3).subtract(origin);
        double aa = a.lengthSqr(), bb = b.lengthSqr(), ab = a.dot(b);
        double det = aa * bb - ab * ab;
        float u = BakedQuadHelper.getU(src, 0), v = BakedQuadHelper.getV(src, 0);
        for (int i = 0; i < 4; i++) {
            var p = BakedQuadHelper.getXYZ(src, i);
            var q = new Vec3(Math.clamp(p.x, box.minX, box.maxX), Math.clamp(p.y, box.minY, box.maxY),
                    Math.clamp(p.z, box.minZ, box.maxZ));
            BakedQuadHelper.setXYZ(out, i, q.add(move));
            if (det < 1e-12 || p.equals(q)) continue;
            var offset = q.subtract(origin);
            double x = Math.clamp((offset.dot(a)*bb - offset.dot(b)*ab) / det, 0, 1);
            double y = Math.clamp((offset.dot(b)*aa - offset.dot(a)*ab) / det, 0, 1);
            BakedQuadHelper.setU(out, i, (float)(u + x*(BakedQuadHelper.getU(src,1)-u) + y*(BakedQuadHelper.getU(src,3)-u)));
            BakedQuadHelper.setV(out, i, (float)(v + x*(BakedQuadHelper.getV(src,1)-v) + y*(BakedQuadHelper.getV(src,3)-v)));
        }
        return out;
    }
}
