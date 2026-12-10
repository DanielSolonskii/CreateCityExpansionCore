package com.example.examplemod.crystal;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

@EventBusSubscriber(modid = Crystallizer.ID, value = Dist.CLIENT)
public final class CrystalGlint extends TextureSheetParticle {
    @SubscribeEvent
    public static void register(RegisterParticleProvidersEvent event) {
        for (var m : CrystalMineral.ALL) {
            event.registerSpriteSet(m.spark.get(), sprites -> (type, level, x, y, z, dx, dy, dz) ->
                    new CrystalGlint(level, x, y, z, dx, dy, dz, sprites, m.color));
        }
    }

    private CrystalGlint(ClientLevel level, double x, double y, double z, double dx, double dy, double dz,
                         SpriteSet sprites, int color) {
        super(level, x, y, z);
        xd = dx;
        yd = dy;
        zd = dz;
        lifetime = 10 + random.nextInt(6);
        quadSize = .065f + random.nextFloat() * .035f;
        setColor(.35f + (color >> 16) / 255f * .65f, .35f + (color >> 8 & 255) / 255f * .65f,
                .35f + (color & 255) / 255f * .65f);
        pickSprite(sprites);
    }

    @Override public float getQuadSize(float partial) {
        return quadSize * (float)Math.sin(Math.PI * (age + partial) / lifetime);
    }
    @Override public int getLightColor(float partial) { return LightTexture.FULL_BRIGHT; }
    @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }
}
