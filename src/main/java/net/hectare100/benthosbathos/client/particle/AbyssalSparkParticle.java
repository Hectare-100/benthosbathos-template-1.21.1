package net.hectare100.benthosbathos.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;

public class AbyssalSparkParticle extends TextureSheetParticle {

    private final SpriteSet sprites;
    private final float initialQuadSize;
    private final float flickerPhase;

    protected AbyssalSparkParticle(ClientLevel level, double x, double y, double z,
                                   double xd, double yd, double zd, SpriteSet sprites) {
        super(level, x, y, z, xd, yd, zd);
        this.sprites = sprites;
        this.xd = xd;
        this.yd = yd;
        this.zd = zd;
        this.friction = 0.91F;
        this.gravity = 0.08F;
        this.lifetime = 22 + this.random.nextInt(16);
        this.initialQuadSize = 0.38F + this.random.nextFloat() * 0.34F;
        this.quadSize = this.initialQuadSize;
        this.flickerPhase = this.random.nextFloat() * Mth.TWO_PI;

        // 純白〜淡い青白の強烈なスパーク発光色
        float tint = this.random.nextFloat();
        if (tint < 0.65F) {
            this.rCol = 0.94F + this.random.nextFloat() * 0.06F;
            this.gCol = 0.97F + this.random.nextFloat() * 0.03F;
            this.bCol = 1.00F;
        } else {
            this.rCol = 0.72F + this.random.nextFloat() * 0.14F;
            this.gCol = 0.92F + this.random.nextFloat() * 0.08F;
            this.bCol = 1.00F;
        }
        this.alpha = 1.0F;

        this.setSpriteFromAge(sprites);
    }

    @Override
    public void tick() {
        super.tick();
        this.setSpriteFromAge(this.sprites);

        float progress = (float) this.age / (float) Math.max(1, this.lifetime);
        // 高速明滅（スパークの火花らしいチラつき）
        float flicker = 0.72F + 0.28F * Mth.sin(this.age * 1.85F + this.flickerPhase);
        float fade = Mth.clamp(1.0F - (float) Math.pow(progress, 1.55), 0.0F, 1.0F);

        this.alpha = Mth.clamp(fade * flicker, 0.0F, 1.0F);
        this.quadSize = this.initialQuadSize * (1.0F - progress * 0.55F) * (0.85F + 0.15F * flicker);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    @Override
    protected int getLightColor(float partialTick) {
        return LightTexture.FULL_BRIGHT;
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z,
                                       double xd, double yd, double zd) {
            return new AbyssalSparkParticle(level, x, y, z, xd, yd, zd, this.sprites);
        }
    }
}